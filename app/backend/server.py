"""Servidor local do painel SaintDeni. Use init antes de serve."""
import argparse
import base64
import hmac
import html
import json
import os
from pathlib import Path
import secrets
import sqlite3
import time
from urllib.parse import parse_qs, urlencode, urlsplit
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
KEYS = DATA / "acesso.json"


def panel(rows):
    cards = []
    esc = lambda value: html.escape(str(value))
    for device, updated, payload in rows:
        route = json.loads(payload)
        stops = route["stops"]
        done = sum(s["status"] in ("done", "partial") for s in stops)
        cash = sum(s["cash"] for s in stops)
        loc = route.get("location")
        gps = "Sem posição registrada"
        if loc:
            gps = (f'<a href="https://www.google.com/maps?q={loc["lat"]},{loc["lon"]}" target="_blank" rel="noreferrer">'
                   f'Ver posição no mapa</a> · GPS {stamp(loc["time"]/1000)}')
        if route["state"] != "done":
            target = "/acompanhar?" + urlencode({"motorista": device, "rota": route["id"]})
            gps += f' · <a href="{esc(target)}">Acompanhar ao vivo</a>'
        labels = dict(done="Entregue", partial="Parcial", pending="Pendente", failed="Não entregue", closed="Fechado", later="Voltar depois")
        lines = []
        for s in stops:
            lines.append(f'<tr><td>{esc(s["name"])}</td><td>{labels[s["status"]]}</td><td>{esc(s["missing"])}</td><td>{money(s["cash"])}</td>'
                         f'<td>{s["boxesLeft"]} / {s["boxesBack"]}</td><td>{s["tray25"]} / {s["tray30"]}</td><td>{ {-1:"—",0:"Não",1:"Sim"}[s["night"]] }</td></tr>')
        state = "Finalizada" if route["state"] == "done" else "Em andamento"
        cards.append(f'<section><h2>{esc(route["name"])}</h2><p>{esc(device)} · {state} · Recebido em {stamp(updated)}</p>'
                     f'<p><b>{done} de {len(stops)} entregas</b> · {money(cash)} em dinheiro</p><p>{gps}</p>'
                     '<div><table><tr><th>Cliente</th><th>Situação</th><th>Faltas</th><th>Dinheiro</th><th>Caixas deixadas / recolhidas</th>'
                     '<th>Telas deixadas 25 / 30</th><th>Recolheu à noite?</th></tr>'+''.join(lines)+'</table></div></section>')
    return ('<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
            '<meta http-equiv="refresh" content="20"><title>Operação · SaintDeni</title><style>body{font:16px system-ui;background:#f4f7f6;color:#173932;max-width:1150px;margin:auto;padding:24px}section{background:white;padding:20px;margin:18px 0;border-radius:12px}h2{margin:0}div{overflow:auto}table{border-collapse:collapse;width:100%}td,th{text-align:left;padding:10px;border-bottom:1px solid #ddd}a{color:#146c60}</style>'
            '<h1>Operação de entregas</h1>'+(''.join(cards) or '<p>Aguardando a primeira rota do aplicativo.</p>')+'</html>').encode()


def stamp(seconds):
    return time.strftime("%d/%m %H:%M", time.localtime(seconds))


def money(cents):
    return f"R$ {cents//100},{cents%100:02d}"


def valid(r):
    def integer(v):
        return type(v) is int and 0 <= v <= 2**63-1
    if not isinstance(r, dict) or not integer(r.get("id")) or not isinstance(r.get("name"), str) or r.get("state") not in ("planned","active","interrupted","done"):
        return False
    loc = r.get("location")
    if loc is not None:
        if not isinstance(loc, dict) or not integer(loc.get("time")) or loc["time"] > 32503680000000:
            return False
        for key, limit in (("lat",90),("lon",180)):
            if type(loc.get(key)) not in (int,float) or not -limit <= loc[key] <= limit:
                return False
    return isinstance(r.get("stops"),list) and all(isinstance(s,dict)
        and all(isinstance(s.get(k),str) for k in ("name","missing"))
        and s.get("status") in ("pending","done","partial","failed","closed","later")
        and type(s.get("night")) is int and s["night"] in (-1,0,1)
        and all(integer(s.get(k)) for k in ("cash","boxesLeft","boxesBack","tray25","tray30")) for s in r["stops"])


class Handler(BaseHTTPRequestHandler):
    def reply(self, status, data=b"", kind="text/plain; charset=utf-8"):
        self.send_response(status)
        if status == 401 and self.command == "GET":
            self.send_header("WWW-Authenticate",'Basic realm="SaintDeni"')
        self.send_header("Content-Type",kind)
        self.send_header("Cache-Control","no-store")
        self.send_header("X-Content-Type-Options","nosniff")
        self.send_header("Content-Length",str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path=urlsplit(self.path)
        if path.path not in ("/", "/acompanhar", "/api/posicao"):
            return self.reply(404)
        keys=json.loads(KEYS.read_text())
        expected="Basic "+base64.b64encode(("gestor:"+keys["gestor"]).encode()).decode()
        if not hmac.compare_digest(self.headers.get("Authorization","").encode(),expected.encode()):
            return self.reply(401)
        with sqlite3.connect(DATA/"rotas.db") as db:
            if path.path != "/":
                params=parse_qs(path.query)
                device=params.get("motorista",[""])[0]
                route_id=params.get("rota",[""])[0]
                row=db.execute("SELECT updated,payload FROM routes WHERE device=? AND id=?",(device,route_id)).fetchone()
                if row is None:
                    return self.reply(404)
                if path.path == "/acompanhar":
                    return self.reply(200,(ROOT/"acompanhar.html").read_bytes(),"text/html; charset=utf-8")
                route=json.loads(row[1])
                now=int(time.time())
                result=dict(motorista=device,rota=route["name"],state=route["state"],location=route.get("location"),received=row[0],now=now)
                return self.reply(200,json.dumps(result).encode(),"application/json")
            rows=db.execute("SELECT device,updated,payload FROM routes ORDER BY updated DESC").fetchall()
        self.reply(200,panel(rows),"text/html; charset=utf-8")

    def do_POST(self):
        if self.path not in ("/api/rota", "/api/conexao"):
            return self.reply(404)
        auth=self.headers.get("Authorization","").encode()
        devices=json.loads(KEYS.read_text())["aparelhos"]
        device=next((name for name,key in devices.items() if hmac.compare_digest(auth,("Bearer "+key).encode())),None)
        if not device:
            return self.reply(401)
        if self.path == "/api/conexao":
            return self.reply(204)
        try:
            length=int(self.headers.get("Content-Length","0"))
            if not 0<length<=2_000_000:
                return self.reply(413)
            data=json.loads(self.rfile.read(length))
            if not valid(data):
                return self.reply(400)
        except (ValueError, TypeError, RecursionError):
            return self.reply(400)
        with sqlite3.connect(DATA/"rotas.db") as db:
            db.execute("BEGIN IMMEDIATE")
            old=db.execute("SELECT payload FROM routes WHERE device=? AND id=?",(device,data["id"])).fetchone()
            previous=json.loads(old[0]).get("location") if old else None
            if previous and previous["time"]>(data.get("location") or {}).get("time",0):
                data["location"]=previous
            db.execute("INSERT OR REPLACE INTO routes VALUES(?,?,?,?)",(device,data["id"],int(time.time()),json.dumps(data,allow_nan=False)))
        self.reply(204)


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("action",choices=["init","serve","add-device"])
    parser.add_argument("--name",default="Motorista 1")
    parser.add_argument("--port",type=int,default=8765)
    args=parser.parse_args()
    os.umask(0o077)
    DATA.mkdir(exist_ok=True)
    if args.action=="init":
        with KEYS.open("x") as f:
            json.dump({"gestor":secrets.token_urlsafe(24),"aparelhos":{args.name:secrets.token_urlsafe(32)}},f,indent=2)
        print("Credenciais em",KEYS)
    elif args.action=="add-device":
        keys=json.loads(KEYS.read_text())
        if args.name in keys["aparelhos"]:
            parser.error("Nome de aparelho já cadastrado")
        keys["aparelhos"][args.name]=secrets.token_urlsafe(32)
        tmp=KEYS.with_suffix(".tmp")
        tmp.write_text(json.dumps(keys,indent=2))
        tmp.replace(KEYS)
    else:
        if not KEYS.exists():
            parser.error("Execute init primeiro")
        with sqlite3.connect(DATA/"rotas.db") as db:
            db.execute("CREATE TABLE IF NOT EXISTS routes(device TEXT,id INTEGER,updated INTEGER,payload TEXT,PRIMARY KEY(device,id))")
        ThreadingHTTPServer(("127.0.0.1",args.port),Handler).serve_forever()
