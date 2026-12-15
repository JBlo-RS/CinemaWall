/**
 * Core AI Concierge logic shared between the Vercel API routes and tests.
 * Zero external dependencies so deployments stay fast and rock-solid.
 */

export const DEFAULT_MODEL = 'gemini-3.5-flash-lite';

const FOREIGN_TAG_RE = /\b(FR|DE|ES|IT|PT|NL|PL|TR|AR|RU|IN|HI|RO|GR|AL|BG|CZ|HU|SE|NO|DK|FI|BR|MX|LATAM|FRENCH|GERMAN|SPANISH|ITALIAN|ARABIC|TURKISH|HINDI|PORTUGUESE|RUSSIAN|POLISH|DUTCH|SWEDISH)\b/i;
const CAM_TAG_RE = /\b(CAM|HDCAM|TS|HDTS|TELESYNC|TC|WORKPRINT|SCREENER)\b/i;

/** Extracts a clean quality badge from a channel or VOD title. */
export function detectQuality(text) {
  const s = String(text || '').toUpperCase();
  if (/\b(4K|UHD|2160P?)\b/.test(s)) return '4K';
  if (/\b(HEVC|H\.?265|X265)\b/.test(s)) return 'HEVC';
  if (/\b(FHD|1080[PI]?)\b/.test(s)) return 'FHD';
  if (/\b(HD|720P?)\b/.test(s)) return 'HD';
  if (/\bSD\b/.test(s)) return 'SD';
  return '';
}

/** Strips noisy IPTV prefixes/years/quality tags so titles compare cleanly. */
export function normalizeTitle(raw) {
  let s = String(raw || '').toLowerCase();
  // Remove leading country/provider prefix like "UK - ", "EN | ", "4K - "
  s = s.replace(/^\s*(?:uk|us|en|eng|4k|uhd|fhd|hd|hevc|top|vip|vod|nflx|amz|dsnp)\s*[:|\-–—/]\s*/i, '');
  // Remove bracketed tags like [4K], (2023), [EN], [MULTI-SUB]
  s = s.replace(/\[[^\]]*\]/g, ' ');
  s = s.replace(/\((?:19\d\d|20\d\d|4k|uhd|fhd|hd|sd|hevc|cam|ts|en|uk|us)\)/gi, ' ');
  // Strip quality suffixes first so trailing bare years are caught too
  s = s.replace(/\b(4k|uhd|fhd|hd|sd|hevc|h\.?265|x265|1080p|720p|2160p|multi|sub|dub|extended|unrated|directors cut)\b/gi, ' ');
  // Remove trailing bare year
  s = s.trim().replace(/\b(?:19|20)\d\d\s*$/, '');
  // Keep letters and digits only
  s = s.replace(/[^a-z0-9]+/g, ' ').trim();
  return s;
}

/** Scores how well a library item matches an AI-recommended title. */
export function scoreCandidate(item, wantTitle, wantYear, allowForeign = false) {
  const title = String(item.title || '');
  const sub = String(item.sub || item.group || '');
  const combined = `${title} ${sub}`;

  const normItem = normalizeTitle(title);
  const normWant = normalizeTitle(wantTitle);
  if (!normItem || !normWant) return -1;

  let score = 0;
  if (normItem === normWant) {
    score += 100;
  } else if (normItem.startsWith(normWant + ' ') || normItem.endsWith(' ' + normWant)) {
    score += 75;
  } else if (normItem.includes(normWant)) {
    score += 55;
  } else {
    // Token overlap fallback for slight punctuation/subtitle variations
    const wantTokens = normWant.split(' ').filter((w) => w.length > 1);
    const itemTokens = new Set(normItem.split(' '));
    const hits = wantTokens.filter((w) => itemTokens.has(w)).length;
    if (wantTokens.length === 0 || hits / wantTokens.length < 0.75) return -1;
    score += Math.round((hits / wantTokens.length) * 50);
  }

  // Prefer matching release year if provided
  if (wantYear && combined.includes(String(wantYear))) {
    score += 20;
  }

  // Quality bonus
  const q = detectQuality(combined);
  if (q === '4K') score += 16;
  else if (q === 'HEVC') score += 14;
  else if (q === 'FHD') score += 12;
  else if (q === 'HD') score += 8;
  else if (q === 'SD') score -= 4;

  // Prefer UK / English groups
  if (/\b(UK|EN|ENG|ENGLISH)\b/i.test(combined)) score += 6;

  // Penalize camrips and foreign dubs unless requested
  if (CAM_TAG_RE.test(combined)) score -= 40;
  if (!allowForeign && FOREIGN_TAG_RE.test(combined) && !/\b(UK|EN|ENG|ENGLISH)\b/i.test(combined)) {
    score -= 45;
  }

  return score;
}

/** Picks the best matching item from a list of library search results. */
export function pickBestMatch(items, wantTitle, wantYear, allowForeign = false) {
  let best = null;
  let bestScore = -1;
  for (const item of items || []) {
    const s = scoreCandidate(item, wantTitle, wantYear, allowForeign);
    if (s > bestScore) {
      bestScore = s;
      best = item;
    }
  }
  return bestScore >= 40 ? best : null;
}

/** Builds the Gemini prompt + JSON schema for planning a user's watch request. */
export function buildPlanRequest({ query, history = [], nowIso = '', timeZone = 'Europe/London' }) {
  const cleanQuery = String(query || '').trim().slice(0, 400);
  const recentHistory = Array.isArray(history)
    ? history.slice(-6).map((h) => `${h.role === 'assistant' ? 'Concierge' : 'User'}: ${String(h.text || '').slice(0, 240)}`).join('\n')
    : '';

  const systemInstruction = [
    'You are CinemaWall AI Concierge — a sharp, friendly British TV & film curator for a home Fire TV IPTV launcher.',
    'Turn the viewer’s request into a concrete search plan that the TV can match against its live TV guide and local VOD film/series library.',
    'Rules:',
    '- Always respond in valid JSON matching the requested schema.',
    '- Keep "summary" to 1 punchy, natural sentence in plain UK English (no markdown).',
    '- Set "wants" to the categories that fit: "live", "movies", and/or "series".',
    '- If the user asks about live TV, sport on now, news, or a specific channel, include "live".',
    '  - Use liveMode="search" with 3-8 short lowercase "liveKeywords" (team names, sport names, channel names like "sky sports", "tnt sports", "bbc one", "itv 1", "documentary") when they want something specific.',
    '  - Use liveMode="browse" when they ask an open-ended live TV question like "what is good on live TV right now?" or "surprise me on live TV".',
    '  - Use liveMode="none" if they only want films or series.',
    '- When "movies" is in wants, recommend 14 to 18 real, well-known films that genuinely fit their mood/constraints (decade, runtime, actor, vibe). Use exact standard English release titles (without years in the title string) and put the 4-digit year in "year". Keep each "reason" to max 14 words.',
    '- When "series" is in wants, recommend 10 to 12 real, well-known TV series matching their vibe. Exact standard English titles, concise "reason" (max 14 words).',
    '- Set "allowForeign" to true ONLY if the user specifically asked for foreign-language content.',
    '- Set "preferQuality" to "4k" if they asked for 4K/UHD, "hevc" if they mentioned HEVC, otherwise "best".',
  ].join('\n');

  const userPrompt = [
    nowIso ? `Current time: ${nowIso} (${timeZone})` : `Time zone: ${timeZone}`,
    recentHistory ? `Recent conversation:\n${recentHistory}` : '',
    `Viewer request: "${cleanQuery}"`,
  ].filter(Boolean).join('\n\n');

  return {
    systemInstruction: { parts: [{ text: systemInstruction }] },
    contents: [{ role: 'user', parts: [{ text: userPrompt }] }],
    generationConfig: {
      temperature: 0.6,
      responseMimeType: 'application/json',
      responseSchema: {
        type: 'OBJECT',
        properties: {
          summary: { type: 'STRING' },
          wants: { type: 'ARRAY', items: { type: 'STRING' } },
          liveMode: { type: 'STRING' },
          liveKeywords: { type: 'ARRAY', items: { type: 'STRING' } },
          moviePicks: {
            type: 'ARRAY',
            items: {
              type: 'OBJECT',
              properties: {
                title: { type: 'STRING' },
                year: { type: 'STRING' },
                reason: { type: 'STRING' },
              },
              required: ['title', 'reason'],
            },
          },
          seriesPicks: {
            type: 'ARRAY',
            items: {
              type: 'OBJECT',
              properties: {
                title: { type: 'STRING' },
                reason: { type: 'STRING' },
              },
              required: ['title', 'reason'],
            },
          },
          preferQuality: { type: 'STRING' },
          allowForeign: { type: 'BOOLEAN' },
        },
        required: ['summary', 'wants', 'liveMode', 'liveKeywords', 'moviePicks', 'seriesPicks'],
      },
    },
  };
}

/** Builds the Gemini prompt + JSON schema for ranking actual live TV programmes airing now. */
export function buildRankLiveRequest({ query, channels = [], nowIso = '' }) {
  const cleanQuery = String(query || '').trim().slice(0, 300);
  const compact = (Array.isArray(channels) ? channels : []).slice(0, 60).map((c) => ({
    id: String(c.id || ''),
    name: String(c.name || ''),
    group: String(c.group || ''),
    now: String(c.now || ''),
    next: String(c.next || ''),
    t: String(c.t || ''),
  }));

  const systemInstruction = [
    'You are CinemaWall AI Concierge picking the best things currently airing on the viewer’s live TV.',
    'You MUST only pick channel IDs from the provided list. Never invent channels or IDs.',
    'Prefer UK / HD / FHD / 4K / HEVC streams over SD/backup duplicates, and avoid picking two versions of the same channel.',
    'Pick up to 8 standout matches (or fewer if less match). Keep each "reason" to max 14 words.',
  ].join('\n');

  const userPrompt = [
    nowIso ? `Current time: ${nowIso}` : '',
    `Viewer request: "${cleanQuery}"`,
    `Currently airing channels (JSON):\n${JSON.stringify(compact)}`,
  ].filter(Boolean).join('\n\n');

  return {
    systemInstruction: { parts: [{ text: systemInstruction }] },
    contents: [{ role: 'user', parts: [{ text: userPrompt }] }],
    generationConfig: {
      temperature: 0.4,
      responseMimeType: 'application/json',
      responseSchema: {
        type: 'OBJECT',
        properties: {
          summary: { type: 'STRING' },
          picks: {
            type: 'ARRAY',
            items: {
              type: 'OBJECT',
              properties: {
                id: { type: 'STRING' },
                reason: { type: 'STRING' },
              },
              required: ['id', 'reason'],
            },
          },
        },
        required: ['summary', 'picks'],
      },
    },
  };
}

/** Extracts and sanitizes a JSON object from Gemini's generateContent response. */
export function extractGeminiJson(apiResponse) {
  const text = apiResponse?.candidates?.[0]?.content?.parts
    ?.map((p) => p.text || '')
    .join('')
    .trim();
  if (!text) {
    throw new Error('Gemini returned an empty reply.');
  }
  const cleaned = text.replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/, '').trim();
  return JSON.parse(cleaned);
}

/** Normalizes a parsed plan response so callers always get safe, bounded fields. */
export function sanitizePlan(raw) {
  const wantsSet = new Set(
    (Array.isArray(raw?.wants) ? raw.wants : [])
      .map((w) => String(w).toLowerCase())
      .filter((w) => w === 'live' || w === 'movies' || w === 'series')
  );
  if (wantsSet.size === 0) {
    wantsSet.add('movies');
    wantsSet.add('live');
  }
  const liveModeRaw = String(raw?.liveMode || '').toLowerCase();
  const liveMode = liveModeRaw === 'search' || liveModeRaw === 'browse' || liveModeRaw === 'none'
    ? liveModeRaw
    : (wantsSet.has('live') ? 'search' : 'none');

  return {
    summary: String(raw?.summary || 'Here is what I found for you.').slice(0, 260),
    wants: Array.from(wantsSet),
    liveMode,
    liveKeywords: (Array.isArray(raw?.liveKeywords) ? raw.liveKeywords : [])
      .map((k) => String(k || '').trim())
      .filter(Boolean)
      .slice(0, 10),
    moviePicks: (Array.isArray(raw?.moviePicks) ? raw.moviePicks : [])
      .filter((m) => m && m.title)
      .map((m) => ({
        title: String(m.title).trim().slice(0, 100),
        year: String(m.year || '').trim().slice(0, 6),
        reason: String(m.reason || '').trim().slice(0, 160),
      }))
      .slice(0, 18),
    seriesPicks: (Array.isArray(raw?.seriesPicks) ? raw.seriesPicks : [])
      .filter((s) => s && s.title)
      .map((s) => ({
        title: String(s.title).trim().slice(0, 100),
        reason: String(s.reason || '').trim().slice(0, 160),
      }))
      .slice(0, 14),
    preferQuality: ['4k', 'hevc', 'best'].includes(String(raw?.preferQuality || '').toLowerCase())
      ? String(raw.preferQuality).toLowerCase()
      : 'best',
    allowForeign: Boolean(raw?.allowForeign),
  };
}

/** Sanitizes a rankLive response, keeping only IDs that actually exist in the input list. */
export function sanitizeLiveRank(raw, validChannels) {
  const validIds = new Set((validChannels || []).map((c) => String(c.id || '')));
  const seen = new Set();
  const picks = (Array.isArray(raw?.picks) ? raw.picks : [])
    .filter((p) => p && validIds.has(String(p.id || '')) && !seen.has(String(p.id)))
    .map((p) => {
      const id = String(p.id);
      seen.add(id);
      return { id, reason: String(p.reason || '').trim().slice(0, 160) };
    })
    .slice(0, 10);

  return {
    summary: String(raw?.summary || 'Top picks on live TV right now.').slice(0, 260),
    picks,
  };
}

/** Calls Google Gemini REST API using native fetch. */
export async function callGemini(payload, { apiKey, model = DEFAULT_MODEL, fetchImpl = fetch } = {}) {
  if (!apiKey) {
    const err = new Error('GEMINI_API_KEY is not configured on the server yet.');
    err.statusCode = 503;
    throw err;
  }
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;
  const res = await fetchImpl(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const detail = data?.error?.message || `Gemini API replied ${res.status}`;
    const err = new Error(detail);
    err.statusCode = res.status === 429 ? 429 : 502;
    throw err;
  }
  return extractGeminiJson(data);
}
