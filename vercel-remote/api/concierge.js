import {
  DEFAULT_MODEL,
  buildPlanRequest,
  buildRankLiveRequest,
  callGemini,
  sanitizeLiveRank,
  sanitizePlan,
} from '../lib/concierge-core.js';

function setCors(res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type, X-Concierge-Token');
  res.setHeader('Cache-Control', 'no-store');
}

export default async function handler(req, res) {
  setCors(res);
  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }
  if (req.method !== 'POST') {
    res.status(405).json({ error: 'Use POST for /api/concierge' });
    return;
  }

  // Optional shared access token if the user wants to lock down their Vercel endpoint.
  const requiredToken = (process.env.CONCIERGE_ACCESS_TOKEN || '').trim();
  if (requiredToken) {
    const provided = String(req.headers['x-concierge-token'] || '').trim();
    if (provided !== requiredToken) {
      res.status(401).json({ error: 'Access token did not match.' });
      return;
    }
  }

  let body = req.body;
  if (typeof body === 'string') {
    try {
      body = JSON.parse(body);
    } catch {
      res.status(400).json({ error: 'Request body must be valid JSON.' });
      return;
    }
  }
  if (!body || typeof body !== 'object') {
    res.status(400).json({ error: 'Missing JSON request body.' });
    return;
  }

  const action = String(body.action || 'plan');
  const query = String(body.query || '').trim();
  if (!query) {
    res.status(400).json({ error: 'Tell me what you feel like watching first.' });
    return;
  }

  const apiKey = (process.env.GEMINI_API_KEY || '').trim();
  const model = (process.env.GEMINI_MODEL || DEFAULT_MODEL).trim();

  try {
    if (action === 'rankLive') {
      const channels = Array.isArray(body.channels) ? body.channels : [];
      if (channels.length === 0) {
        res.status(200).json({ summary: 'No live TV programmes were sent to rank.', picks: [] });
        return;
      }
      const payload = buildRankLiveRequest({
        query,
        channels,
        nowIso: body.nowIso || new Date().toISOString(),
      });
      const raw = await callGemini(payload, { apiKey, model });
      res.status(200).json(sanitizeLiveRank(raw, channels));
      return;
    }

    const payload = buildPlanRequest({
      query,
      history: Array.isArray(body.history) ? body.history : [],
      nowIso: body.nowIso || new Date().toISOString(),
      timeZone: String(body.timeZone || 'Europe/London'),
    });
    const raw = await callGemini(payload, { apiKey, model });
    res.status(200).json(sanitizePlan(raw));
  } catch (err) {
    const status = err?.statusCode || 500;
    const message = status === 503
      ? 'AI is not set up on Vercel yet — add your GEMINI_API_KEY in Vercel project settings.'
      : (err?.message || 'The AI concierge hit a snag. Try again in a moment.');
    res.status(status).json({ error: message });
  }
}
