import json, os
from http.server import BaseHTTPRequestHandler, HTTPServer

TOKEN = os.environ["BRIDGE_TOKEN"]
queue = []

class H(BaseHTTPRequestHandler):
    def _auth(self):
        return self.headers.get("Authorization") == f"Bearer {TOKEN}"
    def _send(self, obj):
        body = json.dumps(obj).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        if not self._auth():
            self.send_response(401); self.end_headers(); return
        cmd = queue.pop(0) if queue else ""
        self._send({"cmd": cmd})
    def do_POST(self):
        if not self._auth():
            self.send_response(401); self.end_headers(); return
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        queue.append(data.get("line", ""))
        self._send({"ok": True})
    def log_message(self, *a):
        pass

HTTPServer(("0.0.0.0", int(os.environ.get("PORT", "8080"))), H).serve_forever()
