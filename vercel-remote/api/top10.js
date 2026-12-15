/**
 * Parses Netflix Tudum UK Top 10 HTML pages (Movies and TV) to extract each
 * ranked item's title, search title (parentShow for TV), 1200x675 widescreen
 * backdrop, transparent PNG title logo, short synopsis, year and UK rating.
 *
 * Edge-cached on Vercel for 6 hours so Cinema Wall loads it almost instantly.
 */

const MOVIES_URL = 'https://www.netflix.com/tudum/top10/united-kingdom';
const TV_URL = 'https://www.netflix.com/tudum/top10/united-kingdom/tv';

const HEADERS = {
  'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
  'Accept-Language': 'en-GB,en;q=0.9',
};

function decodeEscaped(str) {
  if (!str) return '';
  return String(str)
    .replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCharCode(parseInt(h, 16)))
    .replace(/\\'/g, "'")
    .replace(/\\"/g, '"')
    .replace(/\\\//g, '/')
    .replace(/\\\\/g, '\\')
    .replace(/&#x27;/g, "'")
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .trim();
}

export function parseNetflixTudumHtml(html) {
  const src = String(html || '');

  // 1. Collect logo PNG URLs keyed by alt text from data-uia="top10-card-logo"
  const logosByAlt = new Map();
  const logoRe = /data-uia="top10-card-logo"[^>]*>\s*<img[^>]*src="([^"]+)"[^>]*alt="([^"]+)"/gi;
  let lm;
  while ((lm = logoRe.exec(src)) !== null) {
    const url = decodeEscaped(lm[1]);
    const alt = decodeEscaped(lm[2]).toLowerCase();
    if (url.startsWith('http') && alt) logosByAlt.set(alt, url);
  }

  // 2. Extract each Top10PulseVideo block together with the preceding 1200x675 storyArt URL
  const items = [];
  const seen = new Set();
  const blockRe = /"top10Video"\s*:\s*\{"__typename"\s*:\s*"Top10PulseVideo"\s*,\s*"title"\s*:\s*"((?:[^"\\]|\\.)*)"[^}]*?"shortSynopsis"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|null)[^}]*?"releaseYear"\s*:\s*(\d{4}|null)[^}]*?"parentShow"\s*:\s*(?:\{"__typename"\s*:\s*"Top10PulseVideo"\s*,\s*"title"\s*:\s*"((?:[^"\\]|\\.)*)"\}|null)[^}]*?"maturityRating"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|null)/g;

  let m;
  while ((m = blockRe.exec(src)) !== null && items.length < 10) {
    const rawTitle = decodeEscaped(m[1]);
    if (!rawTitle) continue;
    const key = rawTitle.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);

    const synopsis = decodeEscaped(m[2] || '');
    const year = m[3] && m[3] !== 'null' ? m[3] : '';
    const parentShow = decodeEscaped(m[4] || '');
    const rating = decodeEscaped(m[5] || '');

    // Look back up to 900 chars for the closest 1200x675 storyArt URL
    const before = src.slice(Math.max(0, m.index - 950), m.index);
    const urls = [...before.matchAll(/"url"\s*:\s*"(https?:[^"\\]+)"/g)];
    const backdrop = urls.length ? decodeEscaped(urls[urls.length - 1][1]) : '';

    // Clean search title (for TV, prefer parentShow or strip ": Season X" / ": Limited Series")
    const searchTitle = (parentShow || rawTitle)
      .replace(/:\s*(?:Season|Series|Part|Volume|Book|Chapter)\s+\d+.*$/i, '')
      .replace(/:\s*Limited Series$/i, '')
      .trim();

    const logo = logosByAlt.get(key) || logosByAlt.get(searchTitle.toLowerCase()) || '';

    items.push({
      rank: items.length + 1,
      title: rawTitle,
      searchTitle,
      synopsis,
      year,
      rating,
      backdrop,
      logo,
    });
  }

  // Fallback: parse the HTML ranking table if Netflix changes its internal JSON key names
  if (items.length === 0) {
    const rowRe = /<tr[^>]*>([\s\S]*?)<\/tr>/gi;
    let rm;
    while ((rm = rowRe.exec(src)) !== null && items.length < 10) {
      const cells = [...rm[1].matchAll(/<td[^>]*>([\s\S]*?)<\/td>/gi)]
        .map((c) => decodeEscaped(c[1].replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ')));
      if (cells.length >= 2 && /^\d{1,2}$/.test(cells[0])) {
        const rawTitle = cells[1];
        if (!rawTitle || seen.has(rawTitle.toLowerCase())) continue;
        seen.add(rawTitle.toLowerCase());
        const searchTitle = rawTitle
          .replace(/:\s*(?:Season|Series|Part|Volume|Book|Chapter)\s+\d+.*$/i, '')
          .replace(/:\s*Limited Series$/i, '')
          .trim();
        items.push({
          rank: Number(cells[0]) || (items.length + 1),
          title: rawTitle,
          searchTitle,
          synopsis: '',
          year: '',
          rating: '',
          backdrop: '',
          logo: logosByAlt.get(rawTitle.toLowerCase()) || '',
        });
      }
    }
  }

  return items;
}

export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, OPTIONS');
  res.setHeader('Cache-Control', 'public, s-maxage=21600, stale-while-revalidate=86400');

  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }

  try {
    const [mRes, tvRes] = await Promise.all([
      fetch(MOVIES_URL, { headers: HEADERS }),
      fetch(TV_URL, { headers: HEADERS }),
    ]);
    if (!mRes.ok || !tvRes.ok) {
      throw new Error(`Netflix Tudum replied ${mRes.status} / ${tvRes.status}`);
    }
    const [mHtml, tvHtml] = await Promise.all([mRes.text(), tvRes.text()]);
    res.status(200).json({
      ok: true,
      region: 'united-kingdom',
      updatedAt: new Date().toISOString(),
      movies: parseNetflixTudumHtml(mHtml),
      series: parseNetflixTudumHtml(tvHtml),
    });
  } catch (err) {
    res.status(502).json({
      ok: false,
      error: err?.message || 'Could not fetch Netflix UK Top 10',
      movies: [],
      series: [],
    });
  }
}
