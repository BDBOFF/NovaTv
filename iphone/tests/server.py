#!/usr/bin/env python3
"""Banc d'essai : faux serveur Xtream Codes + fausse base Firebase. Aucun vrai service n'est contacté."""
import base64, hashlib, json, os, re, struct, sys, threading, time, zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote

ROOT = os.path.dirname(os.path.abspath(__file__))
MEDIA = os.path.join(ROOT, "media")
PORT = 8899
HOST = f"http://127.0.0.1:{PORT}"
now = int(time.time())
MOVIES = ["Dune : Deuxième partie", "Interstellar", "Inception", "Gladiator", "Avatar", "Le Prestige", "Matrix",
          "Intouchables", "Amélie", "Alien", "Titanic", "Joker"]
SHOWS = ["Breaking Bad", "Lupin", "The Last of Us", "Dark", "Stranger Things", "Dix pour cent"]
CHANNELS = ["TF1", "France 2", "M6", "Arte", "Canal+ Sport", "beIN Sports 1", "Eurosport 1", "RMC Sport 1"]


def sync_id(user, pw):
    return hashlib.sha256(f"samoth|xtream|{user}|{pw}".encode()).hexdigest()


# Ce que la « TV » a déjà envoyé : un film à moitié vu et un favori
DB = {"sync": {sync_id("demo", "demo"): {
    "h": {"movie_102": {"accountId": "", "kind": "movie", "id": 102, "title": "Interstellar", "subtitle": "2014",
                        "image": f"{HOST}/img/102.png", "seriesId": 0, "ext": "mkv", "position": 20000,
                        "duration": 60000, "updatedAt": now * 1000}},
    "f": {"movie_104": {"accountId": "", "kind": "movie", "id": 104, "title": "Gladiator",
                        "image": f"{HOST}/img/104.png", "addedAt": now * 1000, "year": "2000"}}}}}
LOG = open(os.path.join(ROOT, "requests.log"), "a", buffering=1)


def png(seed, w=200, h=300):
    r, g, b = [(seed * k) % 160 + 40 for k in (37, 71, 113)]
    raw = b"".join(b"\0" + bytes((min(255, r + y // 4), g, b)) * w for y in range(h))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")


def b64(s): return base64.b64encode(s.encode()).decode()


def epg(cid):
    t = now - now % 3600 - 3600
    return {"epg_listings": [{"title": b64(["Journal", "Match du soir", "Film", "Documentaire"][(i + cid) % 4]),
                              "description": b64("Programme de test, accents : é à ç."), "start_timestamp": str(t + i * 3600),
                              "stop_timestamp": str(t + (i + 1) * 3600)} for i in range(12)]}


def api(q):
    a = q.get("action")
    if q.get("password") != "demo":
        return {"user_info": {"auth": 0}}
    if a is None:
        return {"user_info": {"auth": 1, "status": "Active", "exp_date": str(now + 86400 * 200), "max_connections": "2",
                              "active_cons": 0, "is_trial": "0"}, "server_info": {"timezone": "Europe/Paris"}}
    cats = {"get_live_categories": ["FR| Généraliste", "FR| Sport"], "get_vod_categories": ["Action", "Drame"],
            "get_series_categories": ["Séries FR", "Séries US"]}
    if a in cats:
        return [{"category_id": str(i + 1), "category_name": n} for i, n in enumerate(cats[a])]
    if a == "get_live_streams":
        return [{"num": i + 1, "stream_id": 1 + i, "name": f"FR| {n} FHD", "stream_icon": f"{HOST}/img/{i}.png",
                 "category_id": "2" if i > 3 else "1", "tv_archive": 1, "tv_archive_duration": "3"} for i, n in enumerate(CHANNELS)]
    if a == "get_vod_streams":
        extra = int(os.environ.get("EXTRA", "0"))
        big = [{"stream_id": 10000 + i, "name": f"FR - Film numéro {i} (20{i % 26:02d}) MULTI 4K", "added": "1500000000",
                "category_id": "1", "container_extension": "mkv", "stream_icon": f"{HOST}/img/{i}.png"} for i in range(extra)]
        return [{"stream_id": 101 + i, "name": f"FR - {n} (20{10 + i}) FHD", "stream_icon": f"{HOST}/img/{101 + i}.png",
                 "rating": "7.6", "added": str(now - i * 1000), "category_id": str(i % 2 + 1), "container_extension": "mkv"}
                for i, n in enumerate(MOVIES)] + big
    if a == "get_series":
        return [{"series_id": 501 + i, "name": n, "cover": f"{HOST}/img/{501 + i}.png", "plot": "Résumé de la série.",
                 "genre": "Drame", "rating": 8.1, "last_modified": str(now - i), "category_id": str(i % 2 + 1)} for i, n in enumerate(SHOWS)]
    if a == "get_vod_info":
        return {"info": {"plot": "Résumé du film fourni par le serveur.", "genre": "Aventure", "duration_secs": 60}}
    if a == "get_series_info":
        s = int(q["series_id"])
        return {"info": {"plot": "Résumé de la série.", "genre": "Drame"}, "episodes": {str(k): [
            {"id": str(s * 100 + k * 10 + e), "episode_num": e, "season": k, "title": f"Épisode {e}", "container_extension": "mkv",
             "info": {"duration_secs": 60}} for e in range(1, 5)] for k in (1, 2)}}
    if a in ("get_short_epg", "get_simple_data_table"):
        return epg(int(q["stream_id"]))
    return []


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def send(self, body, ctype="application/json", code=200):
        self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self.wfile.write(body)

    def node(self):
        return [unquote(p) for p in urlparse(self.path).path.removesuffix(".json").strip("/").split("/")]

    def do_PATCH(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        LOG.write(f"{time.time():.2f} PATCH " + json.dumps(body, ensure_ascii=False) + "\n")
        base = DB
        for p in self.node(): base = base.setdefault(p, {})
        for path, v in body.items():
            *head, last = path.split("/"); n = base
            for p in head: n = n.setdefault(p, {})
            if v is None: n.pop(last, None)
            else: n[last] = v
        self.send(json.dumps(body).encode())

    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        LOG.write(f"{time.time():.2f} GET {u.path} {q.get('action', '')} UA={self.headers.get('User-Agent')} R={self.headers.get('Range')}\n")
        if u.path == "/player_api.php": return self.send(json.dumps(api(q), ensure_ascii=False).encode())
        if u.path.startswith("/sync/"):
            n = DB
            for p in self.node(): n = (n or {}).get(p)
            return self.send(json.dumps(n).encode())
        if m := re.match(r"/img/(\d+)\.png", u.path): return self.send(png(int(m[1])), "image/png")
        if u.path.startswith("/live/"): return self.live()
        if u.path.startswith(("/movie/", "/series/")): return self.file(os.path.join(MEDIA, "film.mkv"))
        self.send(b"", code=404)
    do_HEAD = do_GET

    def file(self, path):
        size = os.path.getsize(path); a, b, code = 0, size - 1, 200
        if m := re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or ""):
            a = int(m[1]); b = int(m[2]) if m[2] else b; code = 206
        self.send_response(code); self.send_header("Accept-Ranges", "bytes"); self.send_header("Content-Type", "video/x-matroska")
        self.send_header("Content-Length", str(b - a + 1))
        if code == 206: self.send_header("Content-Range", f"bytes {a}-{b}/{size}")
        self.end_headers()
        with open(path, "rb") as f:
            f.seek(a); left = b - a + 1
            try:
                while left > 0 and (d := f.read(min(65536, left))): self.wfile.write(d); left -= len(d)
            except OSError: self.close_connection = True

    def live(self):
        self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.send_header("Connection", "close"); self.end_headers()
        self.close_connection = True
        data = open(os.path.join(MEDIA, "live.ts"), "rb").read(); step = max(1, len(data) // 600)
        try:
            self.wfile.write(data[: step * 60])
            for i in range(step * 60, len(data), step): self.wfile.write(data[i:i + step]); time.sleep(0.1)
        except OSError: pass


ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
