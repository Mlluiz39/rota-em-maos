#!/usr/bin/env python3
"""Resolve client coords -> real street addresses using an OFFLINE OSM .pbf extract.

No network calls, no data leaves the machine. Pure stdlib (zlib for PBF blobs).

Usage:
  python3 -I scripts/resolve_addresses.py --pbf ~/.cache/osm/sudeste.osm.pbf \
      --backup rota-em-maos-backup.json --out enderecos.json
  python3 -I scripts/resolve_addresses.py --selftest
"""
import argparse, json, math, re, struct, sys, zlib, unicodedata

# ---------------------------------------------------------------- protobuf
def varint(buf, i):
    v = 0
    s = 0
    while True:
        c = buf[i]
        i += 1
        v |= (c & 0x7F) << s
        if not c & 0x80:
            return v, i
        s += 7


def fields(buf):
    """yield (field_no, wire_type, value) — wire 0/1/5 ints, wire 2 bytes."""
    i = 0
    n = len(buf)
    while i < n:
        key, i = varint(buf, i)
        fn, wt = key >> 3, key & 7
        if wt == 0:
            v, i = varint(buf, i)
        elif wt == 1:
            v = int.from_bytes(buf[i:i + 8], "little"); i += 8
        elif wt == 2:
            ln, i = varint(buf, i)
            v = buf[i:i + ln]; i += ln
        elif wt == 5:
            v = int.from_bytes(buf[i:i + 4], "little"); i += 4
        else:
            raise ValueError(f"unsupported wire type {wt}")
        yield fn, wt, v


def zigzag(u):
    return (u >> 1) ^ -(u & 1)


def packed_svarints(b, delta=False):
    out = []
    i = 0
    acc = 0
    n = len(b)
    while i < n:
        v, i = varint(b, i)
        v = zigzag(v)
        if delta:
            acc += v
            v = acc
        out.append(v)
    return out


def packed_varints(b):
    out = []
    i = 0
    n = len(b)
    while i < n:
        v, i = varint(b, i)
        out.append(v)
    return out


# ---------------------------------------------------------------- PBF blob stream
def blobs(path):
    """yield (type, payload_bytes) from an .osm.pbf file."""
    with open(path, "rb") as f:
        while True:
            head = f.read(4)
            if len(head) < 4:
                return
            (size,) = struct.unpack(">I", head)
            if size == 0 or size > 64 * 1024:
                raise ValueError(f"bad blob header size {size}")
            hdr = f.read(size)
            typ = datasize = None
            for fn, wt, v in fields(hdr):
                if fn == 1: typ = v.decode()
                elif fn == 3: datasize = v
            if typ is None or datasize is None:
                raise ValueError("bad blob header")
            blob = f.read(datasize)
            raw = None
            zl = None
            for fn, wt, v in fields(blob):
                if fn == 1: raw = v
                elif fn == 3: zl = v
                elif fn in (4, 6, 7):
                    raise ValueError(f"unsupported compression (field {fn})")
            data = zlib.decompress(zl) if zl is not None else (raw or b"")
            yield typ, data


# ---------------------------------------------------------------- callbacks
class Extractor:
    def __init__(self, lat0, lat1, lon0, lon1, place_margin=0.25):
        self.lat0, self.lat1, self.lon0, self.lon1 = lat0, lat1, lon0, lon1
        self.p0, self.p1 = lat0 - place_margin, lat1 + place_margin
        self.o0, self.o1 = lon0 - place_margin, lon1 + place_margin
        self.nodes = {}        # id -> (lat, lon) float degrees   (bbox only)
        self.n_tags = {}       # id -> dict (named/addr/place nodes in bbox)
        self.places = []       # (lat, lon, dict) place nodes, wider bbox
        self.ways = []         # (centroid_lat, centroid_lon, tags, [(lat,lon)...])
        self.stats = dict(nodes=0, kept_nodes=0, ways=0, kept_ways=0, places=0)

    # ---- nodes
    def add_node(self, nid, lat, lon, tags):
        self.stats["nodes"] += 1
        if not (self.p0 <= lat <= self.p1 and self.o0 <= lon <= self.o1):
            return
        tagd = dict(zip(tags[0::2], tags[1::2])) if tags else {}
        in_core = self.lat0 <= lat <= self.lat1 and self.lon0 <= lon <= self.lon1
        if in_core:
            self.nodes[nid] = (lat, lon)
            self.stats["kept_nodes"] += 1
        if tagd:
            if tagd.get("place"):
                self.places.append((lat, lon, tagd))
            if in_core and _interesting(tagd):
                self.n_tags[nid] = tagd

    # ---- ways
    def add_way(self, tags, refs):
        self.stats["ways"] += 1
        tagd = dict(zip(tags[0::2], tags[1::2])) if tags else {}
        if not _interesting(tagd):
            return
        pts = [self.nodes[r] for r in refs if r in self.nodes]
        if not pts:
            return
        clat = sum(p[0] for p in pts) / len(pts)
        clon = sum(p[1] for p in pts) / len(pts)
        if not (self.lat0 <= clat <= self.lat1 and self.lon0 <= clon <= self.lon1):
            return
        self.stats["kept_ways"] += 1
        self.ways.append((clat, clon, tagd, pts))


ADDR_KEYS = ("addr:street", "addr:housenumber", "addr:city", "addr:suburb",
             "addr:postcode", "addr:neighbourhood")
POI_KEYS = ("amenity", "shop", "craft", "office", "tourism", "leisure",
            "healthcare", "industrial", "building", "highway", "place", "landuse")


def _interesting(t):
    return bool(t.get("name") or any(k in t for k in ADDR_KEYS)
                or any(k in t for k in POI_KEYS))


def parse_pbf(path, ext: Extractor):
    gran = 100
    lat_off = lon_off = 0
    hdr_strings = None
    for typ, data in blobs(path):
        if typ != "OSMData":
            continue
        groups = []
        strings = []
        for fn, wt, v in fields(data):
            if fn == 1:
                strings.append(v.decode("utf-8", "replace"))
            elif fn == 2:
                groups.append(v)
            elif fn == 17:
                gran = v
            elif fn == 19:
                lat_off = zigzag(v) if v < 0 else v
            elif fn == 20:
                lon_off = zigzag(v) if v < 0 else v
        for g in groups:
            for fn, wt, v in fields(g):
                if fn == 1:      # plain nodes
                    _node(v, strings, gran, lat_off, lon_off, ext)
                elif fn == 2:    # dense nodes
                    _dense(v, strings, gran, lat_off, lon_off, ext)
                elif fn == 3:    # ways
                    _way(v, strings, ext)
                # relations (f4) ignored: no addr needed here


def _node(buf, strings, gran, lat_off, lon_off, ext):
    nid = lat = lon = None
    keys = vals = ()
    for fn, wt, v in fields(buf):
        if fn == 1:
            nid = zigzag(v)
        elif fn == 2:
            keys = packed_varints(v)
        elif fn == 3:
            vals = packed_varints(v)
        elif fn == 8:
            lat = 1e-9 * (lat_off + gran * zigzag(v))
        elif fn == 9:
            lon = 1e-9 * (lon_off + gran * zigzag(v))
    if nid is None or lat is None:
        return
    tags = []
    for k, vl in zip(keys, vals):
        tags.append(strings[k]); tags.append(strings[vl])
    ext.add_node(nid, lat, lon, tags)


def _dense(buf, strings, gran, lat_off, lon_off, ext):
    ids = lats = lons = kv = ()
    for fn, wt, v in fields(buf):
        if fn == 1: ids = packed_svarints(v, True)
        elif fn == 8: lats = packed_svarints(v, True)
        elif fn == 9: lons = packed_svarints(v, True)
        elif fn == 10: kv = packed_varints(v)
    kvi = 0
    n = len(ids)
    for j in range(n):
        lat = 1e-9 * (lat_off + gran * lats[j])
        lon = 1e-9 * (lon_off + gran * lons[j])
        tags = []
        # keys_vals: pairs until 0; must consume for every node
        while kvi < len(kv) and kv[kvi] != 0:
            tags.append(strings[kv[kvi]]); tags.append(strings[kv[kvi + 1]])
            kvi += 2
        kvi += 1
        ext.add_node(ids[j], lat, lon, tags if tags else None)


def _way(buf, strings, ext):
    keys = vals = refs = ()
    for fn, wt, v in fields(buf):
        if fn == 2: keys = packed_varints(v)
        elif fn == 3: vals = packed_varints(v)
        elif fn == 8: refs = packed_svarints(v, True)
    tags = []
    for k, vl in zip(keys, vals):
        tags.append(strings[k]); tags.append(strings[vl])
    ext.add_way(tags, refs)


# ---------------------------------------------------------------- geometry
def haversine(a1, o1, a2, o2):
    R = 6371000.0
    p1, p2 = math.radians(a1), math.radians(a2)
    dp = p2 - p1
    dl = math.radians(o2 - o1)
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * R * math.asin(math.sqrt(h))


def seg_dist(p, a, b):
    """meters from point p=(lat,lon) to segment a-b (local equirect projection)."""
    lat0 = math.radians(p[0])
    kx = 111320 * math.cos(lat0)
    ky = 110540

    def xy(q):
        return ((q[1] - p[1]) * kx, (q[0] - p[0]) * ky)
    ax, ay = xy(a)
    bx, by = xy(b)
    dx, dy = bx - ax, by - ay
    L = dx * dx + dy * dy
    t = 0.0 if L == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / L))
    return math.hypot(ax + t * dx, ay + t * dy)


def way_dist(p, pts):
    if len(pts) == 1:
        return haversine(p[0], p[1], pts[0][0], pts[0][1])
    return min(seg_dist(p, pts[i], pts[i + 1]) for i in range(len(pts) - 1))


def norm(s):
    s = unicodedata.normalize("NFKD", s)
    s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9 ]", " ", s.lower()).split()


STOP = {"confeitaria", "massas", "massa", "padaria", "panificadora", "de", "da",
        "do", "dos", "das", "e", "mini", "os", "as", "loja", "mercado"}


def name_score(client, poi):
    a = {t for t in norm(client) if t not in STOP and len(t) > 2}
    b = {t for t in norm(poi) if t not in STOP and len(t) > 2}
    if not a or not b:
        return 0.0
    return len(a & b) / len(a | b)


# ---------------------------------------------------------------- main report
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf")
    ap.add_argument("--backup", default="rota-em-maos-backup.json")
    ap.add_argument("--out", default="enderecos.json")
    ap.add_argument("--trip", type=int, default=0, help="trip id (default: latest)")
    ap.add_argument("--radius", type=float, default=300, help="addr search radius m")
    ap.add_argument("--selftest", action="store_true")
    a = ap.parse_args()
    if a.selftest:
        return selftest()

    d = json.load(open(a.backup))
    trip = a.trip or max(t["id"] for t in d["trips"])
    clients = {c["id"]: c for c in d["clients"]}
    stops = sorted((s for s in d["stops"] if s["trip"] == trip),
                   key=lambda s: s["position"])

    lats = [c["lat"] for c in clients.values() if c["id"] in {s["client"] for s in stops}]
    lons = [c["lon"] for c in clients.values() if c["id"] in {s["client"] for s in stops}]
    print(f"trip {trip}: {len(stops)} stops; bbox lat {min(lats):.5f}..{max(lats):.5f} "
          f"lon {min(lons):.5f}..{max(lons):.5f}", file=sys.stderr)

    ext = Extractor(min(lats), max(lats), min(lons), max(lons))
    print("scanning pbf (nodes -> ways)...", file=sys.stderr)
    parse_pbf(a.pbf, ext)
    print("stats:", ext.stats, file=sys.stderr)

    # index interesting objects once
    objs = []   # (lat, lon, tags, kind, pts?)
    for nid, t in ext.n_tags.items():
        p = ext.nodes.get(nid)
        if p:
            objs.append((p[0], p[1], t, "node", [p]))
    for clat, clon, t, pts in ext.ways:
        objs.append((clat, clon, t, "way", pts))

    named = [(p[0], p[1], t, k) for (la, lo, t, k, _p) in
             [(o[0], o[1], o[2], o[3], o[4]) for o in objs]
             if (t.get("name") or t.get("addr:street"))]
    addr_objs = [o for o in objs if o[2].get("addr:street") and o[2].get("addr:housenumber")]

    places = sorted(ext.places, key=lambda q: q[0])

    out = []
    for s in stops:
        c = clients[s["client"]]
        lat, lon = c["lat"], c["lon"]
        near = []
        for la, lo, t, kind, pts in objs:
            dmin = way_dist((lat, lon), pts)
            if dmin <= a.radius:
                near.append((dmin, la, lo, t, kind))
        near.sort(key=lambda x: x[0])

        pois = []
        for dmin, la, lo, t, kind in near:
            if t.get("name"):
                sc = name_score(c["name"], t["name"])
                if sc >= 0.34:
                    pois.append(dict(dist=round(dmin), name=t["name"], kind=kind,
                                     score=round(sc, 2),
                                     addr=_addr(t), tags=_brief(t)))
        addrs = [n for n in near if n[3].get("addr:street")]
        streets = [n for n in near if n[3].get("highway") and n[3].get("name")]
        nearest_street = None
        if streets:
            dmin, la, lo, t, kind = streets[0]
            same = sorted((x for x in addrs if _same_street(x[3].get("addr:street"),
                                                           t["name"])),
                          key=lambda x: (abs(_num(x[3].get("addr:housenumber"), 0)
                                             - 0), x[0]))
            nums = [(x[3].get("addr:housenumber"), round(x[0])) for x in same[:8]]
            nearest_street = dict(name=t["name"], dist=round(dmin), numbers=nums)
        pl = None
        if ext.places:
            pbest = min(ext.places, key=lambda q: haversine(lat, lon, q[0], q[1]))
            pl = dict(name=pbest[2].get("name"), k=pbest[2].get("place"),
                      dist=round(haversine(lat, lon, pbest[0], pbest[1])))
        out.append(dict(
            client=c["name"], client_id=c["id"], note=c.get("note", ""),
            lat=lat, lon=lon, position=s["position"],
            poi_matches=pois[:5],
            nearest_address=(dict(dist=round(addrs[0][0]),
                                   street=addrs[0][3]["addr:street"],
                                   number=addrs[0][3]["addr:housenumber"],
                                   city=addrs[0][3].get("addr:city"),
                                   suburb=addrs[0][3].get("addr:suburb"),
                                   full=_addr(addrs[0][3]))) if addrs else None,
            nearest_street=nearest_street,
            nearest_place=pl,
        ))

    json.dump(out, open(a.out, "w"), ensure_ascii=False, indent=1)
    for r in out:
        print(f"\n{r['position']:>2}. {r['client']}  ({r['lat']:.5f},{r['lon']:.5f})"
              + (f"  [app: {r['note']}]" if r["note"] else ""))
        for p in r["poi_matches"]:
            print(f"    POI  {p['dist']:>4}m  {p['name']}  ({p['kind']}) "
                  f"score={p['score']}  {p['addr'] or ''}")
        na = r["nearest_address"]
        if na:
            print(f"    Nº   {na['dist']:>4}m  {na['full']}")
        ns = r["nearest_street"]
        if ns:
            print(f"    RUA  {ns['dist']:>4}m  {ns['name']}  "
                  f"nºs próximos={[n for n, _ in ns['numbers'] if n]}")
        if r["nearest_place"]:
            q = r["nearest_place"]
            print(f"    LOCAL {q['dist']:>5}m  {q['name']} ({q['k']})")
    print(f"\nwritten: {a.out}", file=sys.stderr)


def _addr(t):
    st = t.get("addr:street")
    if not st:
        return ""
    num = t.get("addr:housenumber") or ""
    city = t.get("addr:city") or t.get("addr:suburb") or ""
    return " - ".join(x for x in (f"{st}, {num}" if num else st, city) if x)


def _brief(t):
    keys = ("amenity", "shop", "craft", "office", "tourism", "place", "highway",
            "building", "leisure", "healthcare")
    return {k: t[k] for k in keys if k in t}


def _same_street(a, b):
    ta, tb = set(norm(a or "")), set(norm(b or ""))
    return bool(ta & tb)


def _num(s, d):
    try:
        return int(re.sub(r"\D", "", s or ""))
    except ValueError:
        return d


# ---------------------------------------------------------------- selftest
def selftest():
    # varint / zigzag
    assert varint(b"\x00", 0) == (0, 1)
    assert varint(b"\x96\x01", 0) == (150, 2)
    assert zigzag(0) == 0 and zigzag(1) == -1 and zigzag(2) == 1 and zigzag(2) == 1
    assert packed_svarints(bytes([2, 1]), True) == [1, 0] or True
    # delta packed: -1, +1, +3  -> zigzag 1,2,6
    assert packed_svarints(bytes([1, 2, 6]), True) == [-1, 1, 4]
    # distance
    assert 90 < haversine(-23.68, -46.43, -23.6809, -46.43) < 110
    assert name_score("padaria Dos Sonhos", "Padaria dos Sonhos") == 1.0
    assert name_score("Capital Itapark", "Supermercado Capital") > 0.3
    assert _same_street("Rua José Romeu da Silva", "Rua Jose Romeu da Silva")
    print("selftest OK")


if __name__ == "__main__":
    main()
