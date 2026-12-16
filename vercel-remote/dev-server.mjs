/**
 * Local dev server for testing the Vercel AI Phone Remote on your computer.
 * Reads .env.local (if present) for GEMINI_API_KEY and serves public/ + api/*.
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import conciergeHandler from './api/concierge.js';
import healthHandler from './api/health.js';
import top10Handler from './api/top10.js';
import tmdbHandler from './api/tmdb.js';
import tmdbDetailHandler from './api/tmdb-detail.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.join(__dirname, 'public');
const PORT = Number(process.env.PORT || 3000);

// Load .env.local if present
const envFile = path.join(__dirname, '.env.local');
if (fs.existsSync(envFile)) {
  for (const line of fs.readFileSync(envFile, 'utf8').split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#') || !trimmed.includes('=')) continue;
    const eq = trimmed.indexOf('=');
    const k = trimmed.slice(0, eq).trim();
    const v = trimmed.slice(eq + 1).trim().replace(/^["']|["']$/g, '');
    if (!process.env[k]) process.env[k] = v;
  }
}

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
};

function wrapRes(res) {
  res.status = (code) => { res.statusCode = code; return res; };
  res.json = (obj) => {
    res.setHeader('Content-Type', 'application/json; charset=utf-8');
    res.end(JSON.stringify(obj));
  };
  return res;
}

const server = http.createServer((req, res) => {
  const urlPath = (req.url || '/').split('?')[0];

  if (urlPath === '/api/health') {
    healthHandler(req, wrapRes(res));
    return;
  }

  if (urlPath === '/api/top10') {
    top10Handler(req, wrapRes(res));
    return;
  }

  if (urlPath === '/api/tmdb') {
    tmdbHandler(req, wrapRes(res));
    return;
  }

  if (urlPath === '/api/tmdb-detail') {
    const qs = new URL(req.url || '/', 'http://localhost').searchParams;
    req.query = Object.fromEntries(qs.entries());
    tmdbDetailHandler(req, wrapRes(res));
    return;
  }

  if (urlPath === '/api/concierge') {
    let raw = '';
    req.on('data', (chunk) => { raw += chunk; });
    req.on('end', () => {
      req.body = raw;
      conciergeHandler(req, wrapRes(res));
    });
    return;
  }

  const rel = urlPath === '/' ? 'index.html' : urlPath.replace(/^\/+/, '');
  const full = path.resolve(PUBLIC_DIR, rel);
  if (!full.startsWith(PUBLIC_DIR) || !fs.existsSync(full) || fs.statSync(full).isDirectory()) {
    res.statusCode = 404;
    res.end('Not found');
    return;
  }
  const ext = path.extname(full);
  res.setHeader('Content-Type', MIME[ext] || 'application/octet-stream');
  fs.createReadStream(full).pipe(res);
});

server.listen(PORT, () => {
  console.log(`Cinema Wall AI Remote running at http://localhost:${PORT}`);
  console.log(`GEMINI_API_KEY: ${process.env.GEMINI_API_KEY ? 'configured' : 'NOT SET (create .env.local to test AI)'}`);
});
