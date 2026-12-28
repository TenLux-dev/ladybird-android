# -*- coding: utf-8 -*-
"""Tiny server for engine-radio PoC: serves ./aac on 127.0.0.1:8140 and POST /log -> engine-log.txt (truncated at start)."""
import json, os, time
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'aac')
LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'engine-log.txt')

class H(SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=ROOT, **kw)
    def log_message(self, fmt, *args):
        pass
    def do_POST(self):
        if self.path.startswith('/log'):
            n = int(self.headers.get('Content-Length', '0'))
            body = self.rfile.read(n).decode('utf-8', 'replace')
            try:
                o = json.loads(body)
            except Exception:
                o = {'raw': body[:200]}
            o['_rx'] = time.strftime('%H:%M:%S') + ('.%03d' % (int(time.time() * 1000) % 1000))
            o['_mono'] = round(time.monotonic(), 2)
            with open(LOG, 'a', encoding='utf-8') as f:
                f.write(json.dumps(o, ensure_ascii=False) + '\n')
            self.send_response(204)
            self.end_headers()
            return
        self.send_error(404)

if __name__ == '__main__':
    open(LOG, 'w', encoding='utf-8').close()
    print('engine server on 127.0.0.1:8140 root=', ROOT)
    ThreadingHTTPServer(('127.0.0.1', 8140), H).serve_forever()
