import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildPlanRequest,
  buildRankLiveRequest,
  detectQuality,
  extractGeminiJson,
  normalizeTitle,
  pickBestMatch,
  sanitizeLiveRank,
  sanitizePlan,
  scoreCandidate,
} from '../lib/concierge-core.js';
import conciergeHandler from '../api/concierge.js';
import healthHandler from '../api/health.js';

test('detectQuality picks the right badge from IPTV labels', () => {
  assert.equal(detectQuality('UK: Sky Sports Main Event UHD 4K'), '4K');
  assert.equal(detectQuality('UK: ITV 1 HEVC'), 'HEVC');
  assert.equal(detectQuality('EN - Heat (1995) FHD'), 'FHD');
  assert.equal(detectQuality('BBC One HD'), 'HD');
  assert.equal(detectQuality('Channel 4'), '');
});

test('normalizeTitle cleans prefixes, years and quality tags', () => {
  assert.equal(normalizeTitle('UK - Reservoir Dogs (1992) [4K]'), 'reservoir dogs');
  assert.equal(normalizeTitle('EN | Heat 1995 FHD'), 'heat');
  assert.equal(normalizeTitle('4K: The Usual Suspects (1995)'), 'the usual suspects');
});

test('pickBestMatch prefers clean 4K/English matches over CAM or foreign dubs', () => {
  const candidates = [
    { id: '1', title: 'FR - Heat (1995) 4K', sub: '1995 · French Movies' },
    { id: '2', title: 'Heat (1995) HDCAM', sub: '1995 · New Releases' },
    { id: '3', title: 'UK - Heat (1995) FHD', sub: '1995 · UK Movies' },
    { id: '4', title: 'Heatwave (2022)', sub: '2022 · Thriller' },
  ];
  const winner = pickBestMatch(candidates, 'Heat', '1995', false);
  assert.equal(winner?.id, '3');

  // Foreign dub allowed when explicitly requested
  assert.ok(scoreCandidate(candidates[0], 'Heat', '1995', true) > scoreCandidate(candidates[0], 'Heat', '1995', false));
});

test('buildPlanRequest creates a valid Gemini JSON-schema payload', () => {
  const payload = buildPlanRequest({
    query: 'gritty 90s heist film under 2 hours',
    history: [{ role: 'user', text: 'thriller' }],
    nowIso: '2026-12-15T20:00:00Z',
  });
  assert.equal(payload.generationConfig.responseMimeType, 'application/json');
  assert.ok(payload.contents[0].parts[0].text.includes('gritty 90s heist film'));
});

test('extractGeminiJson strips markdown fences and parses cleanly', () => {
  const parsed = extractGeminiJson({
    candidates: [{ content: { parts: [{ text: '```json\n{"summary":"Great picks","wants":["movies"]}\n```' }] } }],
  });
  assert.equal(parsed.summary, 'Great picks');
});

test('sanitizePlan enforces defaults and limits', () => {
  const clean = sanitizePlan({
    summary: 'Tonight’s lineup',
    wants: ['MOVIES', 'bogus'],
    liveMode: 'invalid',
    liveKeywords: ['football', ''],
    moviePicks: [{ title: 'Heat', year: '1995', reason: 'Classic crime epic' }, { title: '' }],
    seriesPicks: [{ title: 'Ozark', reason: 'Tense crime drama' }],
  });
  assert.deepEqual(clean.wants, ['movies']);
  assert.equal(clean.liveMode, 'none');
  assert.equal(clean.moviePicks.length, 1);
  assert.equal(clean.seriesPicks.length, 1);
  assert.equal(clean.preferQuality, 'best');
});

test('sanitizeLiveRank rejects invented channel IDs and duplicates', () => {
  const valid = [
    { id: 'x:1', name: 'Sky Sports Main Event 4K', now: 'Liverpool v Arsenal' },
    { id: 'x:2', name: 'ITV 1 HD', now: 'News' },
  ];
  const ranked = sanitizeLiveRank({
    summary: 'Big match on now.',
    picks: [
      { id: 'x:1', reason: 'Live Premier League in 4K' },
      { id: 'x:1', reason: 'Duplicate' },
      { id: 'x:999', reason: 'Hallucinated channel' },
    ],
  }, valid);
  assert.equal(ranked.picks.length, 1);
  assert.equal(ranked.picks[0].id, 'x:1');
});

test('buildRankLiveRequest caps channel payload cleanly', () => {
  const req = buildRankLiveRequest({
    query: 'What is good on now?',
    channels: [{ id: 'x:1', name: 'BBC One', group: 'UK', now: 'Planet Earth', next: 'News', t: '20:00-21:00' }],
  });
  assert.ok(req.contents[0].parts[0].text.includes('Planet Earth'));
});

test('API handlers respond cleanly when GEMINI_API_KEY is missing', async () => {
  const prevKey = process.env.GEMINI_API_KEY;
  delete process.env.GEMINI_API_KEY;

  const mockRes = () => {
    const out = { statusCode: 200, headers: {}, body: null };
    out.setHeader = (k, v) => { out.headers[k] = v; };
    out.status = (c) => { out.statusCode = c; return out; };
    out.json = (b) => { out.body = b; };
    out.end = () => {};
    return out;
  };

  try {
    const hRes = mockRes();
    healthHandler({ method: 'GET' }, hRes);
    assert.equal(hRes.statusCode, 200);
    assert.equal(hRes.body.ok, true);
    assert.equal(hRes.body.aiConfigured, false);

    const cRes = mockRes();
    await conciergeHandler({ method: 'POST', headers: {}, body: { action: 'plan', query: 'funny film' } }, cRes);
    assert.equal(cRes.statusCode, 503);
    assert.ok(cRes.body.error.includes('GEMINI_API_KEY'));
  } finally {
    if (prevKey !== undefined) process.env.GEMINI_API_KEY = prevKey;
  }
});
