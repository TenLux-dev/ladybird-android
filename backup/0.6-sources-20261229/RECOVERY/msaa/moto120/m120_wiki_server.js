// Moto120 wiki-copy static server on 127.0.0.1:8137 (Windows; adb reverse tcp:8137).
const http = require('http');
const fs = require('fs');
const path = require('path');
const ROOT = 'E:/Workspace/_work/release-032/release-058/wiki-copy';
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'application/javascript', '.css': 'text/css', '.png': 'image/png', '.jpg': 'image/jpeg', '.json': 'application/json', '.svg': 'image/svg+xml', '.woff2': 'font/woff2', '.woff': 'font/woff' };
const server = http.createServer((req, res) => {
  try {
    const u = new URL(req.url, 'http://127.0.0.1:8137');
    let rel = decodeURIComponent(u.pathname).replace(/^\/+/, '');
    if (rel.endsWith('/')) rel += 'index.html';
    const file = path.join(ROOT, rel);
    if (!file.startsWith(path.normalize(ROOT))) { res.writeHead(403); res.end(); return; }
    if (!fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); res.end('not found'); return; }
    const data = fs.readFileSync(file);
    res.writeHead(200, { 'Content-Type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream', 'Cache-Control': 'no-store' });
    res.end(data);
  } catch (e) { res.writeHead(500); res.end('err'); }
});
server.listen(8137, '127.0.0.1', () => console.log('m120 wiki server on 8137 ->', ROOT));
