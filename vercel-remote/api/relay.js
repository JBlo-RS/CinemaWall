// Passes a phone-remote message on to ntfy.sh from Vercel's address.
//
// ntfy.sh allows each internet connection 250 messages per 12 hours, and a
// home's Firesticks and phone (on Wi-Fi) all share one. The phone page sends
// through here first, and the TV switches to it when ntfy.sh says "too many",
// so the remote keeps working. Only Cinema Wall topics, only small messages.

const TOPIC = /^cinemawall-[a-z0-9]{16}(-reply|-status)?$/;
const MAX_BYTES = 16384; // ntfy.sh turns anything over 4 KB into an attachment, as before

async function readBody(req) {
  if (typeof req.body === 'string') return req.body;
  if (Buffer.isBuffer(req.body)) return req.body.toString('utf8');
  if (req.body && typeof req.body === 'object') return JSON.stringify(req.body);
  const chunks = [];
  for await (const c of req) chunks.push(c);
  return Buffer.concat(chunks).toString('utf8');
}

export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
  res.setHeader('Cache-Control', 'no-store');
  if (req.method === 'OPTIONS') { res.status(204).end(); return; }
  if (req.method !== 'POST') { res.status(405).json({ error: 'POST only' }); return; }

  const topic = String((req.query && req.query.topic) || '');
  if (!TOPIC.test(topic)) { res.status(400).json({ error: 'Not a Cinema Wall topic' }); return; }

  let body;
  try { body = await readBody(req); } catch (e) { res.status(400).json({ error: 'Unreadable body' }); return; }
  if (!body || Buffer.byteLength(body, 'utf8') > MAX_BYTES) {
    res.status(413).json({ error: 'Empty or too large' });
    return;
  }

  try {
    const r = await fetch('https://ntfy.sh/' + topic, {
      method: 'POST',
      headers: { 'Content-Type': 'text/plain; charset=utf-8' },
      body,
    });
    res.status(r.ok ? 200 : r.status).json({ ok: r.ok, status: r.status });
  } catch (e) {
    res.status(502).json({ error: 'Relay unreachable' });
  }
}
