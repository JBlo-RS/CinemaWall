/**
 * Fetches TMDB Trending Movies of the Week and TMDB Trending TV Shows of the
 * Week (strictly separate lists), enriched with official widescreen w1280
 * backdrops, transparent English PNG title logos, ratings and release dates.
 *
 * Automatically works with EITHER a TMDB v3 API key OR a TMDB v4 Read Access
 * Token stored in TMDB_API_KEY (or TMDB_READ_ACCESS_TOKEN).
 */

const TMDB_API = 'https://api.themoviedb.org/3';
const IMG_BACKDROP = 'https://image.tmdb.org/t/p/w1280';
const IMG_POSTER = 'https://image.tmdb.org/t/p/w500';
const IMG_LOGO = 'https://image.tmdb.org/t/p/w500';

// Skip kids / news / talk genres on TV charts, and skip premieres/interviews/promos on both
const EXCLUDED_TV_GENRES = new Set([10762, 10763, 10767]);
const PROMO_TITLE_RE = /\b(world\s+premiere|red\s+carpet|premiere|behind\s+the\s+scenes|making\s+of|featurette|interview|interviews|first\s+look|sneak\s+peek|special\s+look|official\s+trailer|trailer|promo|recap|livestream|live\s+stream|q\s*&\s*a|after\s*show|aftershow|cast\s+special|tv\s+special)\b/i;
const MONTHS = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
];

function getTmdbKey() {
  return (process.env.TMDB_API_KEY || process.env.TMDB_READ_ACCESS_TOKEN || '').trim();
}

function isBearerToken(key) {
  return key.startsWith('eyJ') || key.length > 48;
}

async function tmdbFetch(path, key) {
  const sep = path.includes('?') ? '&' : '?';
  const bearer = isBearerToken(key);
  const url = bearer ? `${TMDB_API}${path}` : `${TMDB_API}${path}${sep}api_key=${encodeURIComponent(key)}`;
  const headers = { Accept: 'application/json' };
  if (bearer) headers.Authorization = `Bearer ${key}`;
  const res = await fetch(url, { headers });
  if (!res.ok) throw new Error(`TMDB replied ${res.status}`);
  return res.json();
}

function formatDate(raw) {
  const s = String(raw || '').trim();
  const m = /^(\d{4})-(\d{2})/.exec(s);
  if (!m) return s;
  const idx = Number(m[2]) - 1;
  return idx >= 0 && idx < 12 ? `${MONTHS[idx]} ${m[1]}` : m[1];
}

function pickEnglishLogo(imagesJson) {
  const logos = Array.isArray(imagesJson?.logos) ? imagesJson.logos : [];
  const pngs = logos.filter((l) => l && l.file_path && !String(l.file_path).endsWith('.svg'));
  const en = pngs.find((l) => l.iso_639_1 === 'en') || pngs[0];
  return en ? `${IMG_LOGO}${en.file_path}` : '';
}

async function enrichList(rawItems, type, key, limit = 16) {
  const seen = new Set();
  const filtered = (Array.isArray(rawItems) ? rawItems : [])
    .filter((it) => {
      if (!it || !it.backdrop_path) return false;
      if (it.id && seen.has(it.id)) return false;
      const title = String(type === 'movie' ? (it.title || it.original_title || '') : (it.name || it.original_name || '')).trim();
      if (!title || PROMO_TITLE_RE.test(title)) return false;
      const genres = Array.isArray(it.genre_ids) ? it.genre_ids : [];
      if (type === 'movie' && genres.length === 0) return false;
      if (type === 'tv' && genres.some((g) => EXCLUDED_TV_GENRES.has(g))) {
        return false;
      }
      if (it.id) seen.add(it.id);
      return true;
    })
    .slice(0, limit);

  // Fetch transparent English PNG title logos in parallel
  const logos = await Promise.all(
    filtered.map((it) =>
      tmdbFetch(`/${type}/${it.id}/images?include_image_language=en,null`, key)
        .then(pickEnglishLogo)
        .catch(() => '')
    )
  );

  return filtered.map((it, i) => {
    const title = String(type === 'movie' ? (it.title || it.original_title || '') : (it.name || it.original_name || '')).trim();
    const rawDate = String(type === 'movie' ? (it.release_date || '') : (it.first_air_date || '')).trim();
    const year = rawDate.slice(0, 4);
    const vote = Number(it.vote_average || 0);
    return {
      rank: i + 1,
      tmdbId: it.id || 0,
      title,
      searchTitle: title,
      synopsis: String(it.overview || '').trim(),
      year,
      releaseDate: formatDate(rawDate),
      rating: vote > 0 ? vote.toFixed(1) : '',
      poster: it.poster_path ? `${IMG_POSTER}${it.poster_path}` : '',
      backdrop: it.backdrop_path ? `${IMG_BACKDROP}${it.backdrop_path}` : '',
      logo: logos[i] || '',
    };
  });
}

export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, OPTIONS');

  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }

  const key = getTmdbKey();
  if (!key) {
    res.setHeader('Cache-Control', 'no-store');
    res.status(503).json({
      ok: false,
      error: 'TMDB_API_KEY is not set in Vercel environment variables yet.',
      source: 'tmdb',
      movies: [],
      series: [],
    });
    return;
  }

  try {
    const [moviesPage1, moviesPage2, tvData] = await Promise.all([
      tmdbFetch('/trending/movie/week?language=en-GB&region=GB&page=1', key),
      tmdbFetch('/trending/movie/week?language=en-GB&region=GB&page=2', key).catch(() => ({ results: [] })),
      tmdbFetch('/trending/tv/week?language=en-GB', key),
    ]);

    const combinedMovies = [
      ...(Array.isArray(moviesPage1?.results) ? moviesPage1.results : []),
      ...(Array.isArray(moviesPage2?.results) ? moviesPage2.results : []),
    ];

    const [movies, series] = await Promise.all([
      enrichList(combinedMovies, 'movie', key, 20),
      enrichList(tvData?.results, 'tv', key, 16),
    ]);

    res.setHeader('Cache-Control', 'public, s-maxage=21600, stale-while-revalidate=86400');
    res.status(200).json({
      ok: true,
      source: 'tmdb',
      updatedAt: new Date().toISOString(),
      movies,
      series,
    });
  } catch (err) {
    res.setHeader('Cache-Control', 'no-store');
    res.status(502).json({
      ok: false,
      error: err?.message || 'Could not reach TMDB',
      source: 'tmdb',
      movies: [],
      series: [],
    });
  }
}
