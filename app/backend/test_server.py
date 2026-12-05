import base64
import json
import sqlite3
import tempfile
import threading
import unittest
from http.client import HTTPConnection
from pathlib import Path
from unittest.mock import patch
from http.server import ThreadingHTTPServer
import server


class OperationTest(unittest.TestCase):
    def test_authenticated_snapshot_retry_and_dashboard(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(server,"DATA",Path(tmp)), patch.object(server,"KEYS",Path(tmp)/"keys"):
            server.KEYS.write_text(json.dumps({"gestor":"secret","aparelhos":{"Van 1":"key1","Van 2":"key2"}}))
            with sqlite3.connect(server.DATA/"rotas.db") as db:
                db.execute("CREATE TABLE routes(device TEXT,id INTEGER,updated INTEGER,payload TEXT,PRIMARY KEY(device,id))")
            with ThreadingHTTPServer(("127.0.0.1",0),server.Handler) as http:
                threading.Thread(target=http.serve_forever,daemon=True).start()
                try:
                    def request(method,path,key="",data=None):
                        conn=HTTPConnection("127.0.0.1",http.server_port,timeout=5)
                        conn.request(method,path,json.dumps(data) if data is not None else None,{"Authorization":key})
                        response=conn.getresponse()
                        result=response.status,response.read().decode()
                        conn.close()
                        return result
                    stop=dict(status="partial",name="<Padaria>",missing="2 broas",cash=2850,boxesLeft=4,boxesBack=2,tray25=1,tray30=0,night=1)
                    route=dict(id=1,name="Rota",state="active",location=dict(lat=-23.5,lon=-46.5,time=10000),stops=[stop])
                    self.assertEqual(request("GET","/")[0],401)
                    self.assertEqual(request("GET","/","Bearer key1")[0],401)
                    self.assertEqual(request("POST","/api/rota","",route)[0],401)
                    for key in ("key1","key1","key2"):
                        self.assertEqual(request("POST","/api/rota","Bearer "+key,route)[0],204)
                    live="/api/posicao?motorista=Van%201&rota=1"
                    mgr="Basic "+base64.b64encode(b"gestor:secret").decode()
                    self.assertEqual(request("GET",live)[0],401)
                    self.assertEqual(request("GET","/acompanhar?motorista=Van%201&rota=1",mgr)[0],200)
                    self.assertEqual(json.loads(request("GET",live,mgr)[1])["location"]["time"],10000)
                    route["location"]["time"]=20000
                    route["location"]["lat"]=-23.6
                    self.assertEqual(request("POST","/api/rota","Bearer key1",route)[0],204)
                    self.assertEqual(json.loads(request("GET",live,mgr)[1])["location"]["lat"],-23.6)
                    del route["location"]
                    stop["cash"]=3000
                    route["state"]="done"
                    self.assertEqual(request("POST","/api/rota","Bearer key1",route)[0],204)
                    self.assertEqual(json.loads(request("GET",live,mgr)[1])["location"]["time"],20000)
                    code,body=request("GET","/","Basic "+base64.b64encode(b"gestor:secret").decode())
                    self.assertEqual(code,200)
                    self.assertEqual(body.count("<section>"),2)
                    for value in ("R$ 30,00","R$ 28,50","Finalizada","Em andamento","&lt;Padaria&gt;","2 broas","4 / 2","Ver posição no mapa"):
                        self.assertIn(value,body)
                finally:
                    http.shutdown()


if __name__=="__main__":
    unittest.main()
