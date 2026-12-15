import { DEFAULT_MODEL } from '../lib/concierge-core.js';

function setCors(res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type, X-Concierge-Token');
  res.setHeader('Cache-Control', 'no-store');
}

export default function handler(req, res) {
  setCors(res);
  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }
  res.status(200).json({
    ok: true,
    service: 'CinemaWall AI Concierge',
    aiConfigured: Boolean(process.env.GEMINI_API_KEY),
    tmdbConfigured: Boolean(process.env.TMDB_API_KEY || process.env.TMDB_READ_ACCESS_TOKEN),
    model: process.env.GEMINI_MODEL || DEFAULT_MODEL,
  });
}
