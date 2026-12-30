const http = require('http');
const fs = require('fs');
const path = require('path');

const ROOT = __dirname;
const ASSETS = path.join(ROOT, 'app', 'src', 'main', 'assets');
const PORT = Number(process.env.PORT || 8765);

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.woff2': 'font/woff2',
  '.otf': 'font/otf',
  '.glb': 'model/gltf-binary',
  '.hdr': 'application/octet-stream',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml'
};

function sendFile(res, filePath) {
  fs.stat(filePath, (err, stat) => {
    if (err || !stat.isFile()) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Not found');
      return;
    }
    const ext = path.extname(filePath).toLowerCase();
    res.writeHead(200, {
      'Content-Type': MIME[ext] || 'application/octet-stream',
      'Content-Length': stat.size,
      'Cache-Control': 'no-store'
    });
    fs.createReadStream(filePath).pipe(res);
  });
}

const server = http.createServer((req, res) => {
  const cleanUrl = decodeURIComponent((req.url || '/').split('?')[0]);
  if (cleanUrl === '/' || cleanUrl === '/debug') {
    return sendFile(res, path.join(ROOT, 'P7-Debug.html'));
  }
  if (cleanUrl.startsWith('/app/')) {
    const rel = cleanUrl.slice('/app/'.length);
    const assetsRoot = path.resolve(ASSETS);
    const full = path.resolve(assetsRoot, rel);
    if (full !== assetsRoot && !full.startsWith(assetsRoot + path.sep)) {
      res.writeHead(403);
      res.end('Forbidden');
      return;
    }
    return sendFile(res, full);
  }
  res.writeHead(404);
  res.end('Not found');
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`P7 SHOW 调试台已启动: http://127.0.0.1:${PORT}/`);
  console.log('按 Ctrl+C 关闭服务。');
});
