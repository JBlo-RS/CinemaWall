/**
 * Fetches rich Nuvio-style TMDB details for a single movie or TV show:
 * director/creators, cast with w185 headshots, genres, full release date,
 * runtime, countries, rating, w1280 backdrop, transparent English PNG logo,
 * and official YouTube trailer video key.
 *
 * GET /api/tmdb-detail?type=movie|tv&id=<tmdbId>
 * GET /api/tmdb-detail?type=movie|tv&title=<name>&year=<optionalYear>
 */

const TMDB_API = 'https://api.themoviedb.org/3';
const IMG_BACKDROP = 'https://image.tmdb.org/t/p/w1280';
const IMG_POSTER = 'https://image.tmdb.org/t/p/w500';
const IMG_LOGO = 'https://image.tmdb.org/t/p/w500';
const IMG_CAST = 'https://image.tmdb.org/t/p/w185';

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

function formatFullDate(raw) {
  const s = String(raw || '').trim();
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(s);
  if (!m) return s;
  const idx = Number(m[2]) - 1;
  const day = Number(m[3]);
  return idx >= 0 && idx < 12 ? `${day} ${MONTHS[idx]} ${m[1]}` : m[1];
}

function formatRuntime(mins) {
  const m = Number(mins || 0);
  if (!m || m <= 0) return '';
  const h = Math.floor(m / 60);
  const rem = m % 60;
  if (h > 0 && rem > 0) return `${h}h ${rem}m`;
  if (h > 0) return `${h}h`;
  return `${rem}m`;
}

function pickEnglishLogo(imagesJson) {
  const logos = Array.isArray(imagesJson?.logos) ? imagesJson.logos : [];
  const pngs = logos.filter((l) => l && l.file_path && !String(l.file_path).endsWith('.svg'));
  const en = pngs.find((l) => l.iso_639_1 === 'en') || pngs[0];
  return en ? `${IMG_LOGO}${en.file_path}` : '';
}

function pickTrailerKey(videosJson) {
  const list = Array.isArray(videosJson?.results) ? videosJson.results : [];
  const yt = list.filter((v) => v && v.site === 'YouTube' && v.key);
  if (!yt.length) return '';
  const score = (v) => {
    let s = 0;
    if (v.type === 'Trailer') s += 40;
    else if (v.type === 'Teaser') s += 20;
    if (v.official) s += 15;
    if (v.iso_639_1 === 'en') s += 10;
    if (/official/i.test(String(v.name || ''))) s += 5;
    return s;
  };
  yt.sort((a, b) => score(b) - score(a));
  return String(yt[0].key || '');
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
    res.status(503).json({ ok: false, error: 'TMDB_API_KEY not configured' });
    return;
  }

  const type = String(req.query?.type || 'movie').toLowerCase() === 'tv' ? 'tv' : 'movie';
  let id = Number(req.query?.id || 0);
  const title = String(req.query?.title || '').trim();
  const year = String(req.query?.year || '').replace(/[^\d]/g, '').slice(0, 4);

  try {
    if (!id && title) {
      const yrParam = year ? (type === 'movie' ? `&year=${year}` : `&first_air_date_year=${year}`) : '';
      let search = await tmdbFetch(
        `/search/${type}?query=${encodeURIComponent(title)}&language=en-GB&include_adult=false${yrParam}`,
        key,
      );
      if ((!search?.results || !search.results.length) && year) {
        search = await tmdbFetch(
          `/search/${type}?query=${encodeURIComponent(title)}&language=en-GB&include_adult=false`,
          key,
        );
      }
      const first = Array.isArray(search?.results) ? search.results[0] : null;
      if (first?.id) id = Number(first.id);
    }

    if (!id) {
      res.setHeader('Cache-Control', 'public, s-maxage=3600');
      res.status(404).json({ ok: false, error: 'Not found on TMDB' });
      return;
    }

    const detail = await tmdbFetch(
      `/${type}/${id}?language=en-GB&append_to_response=videos,credits,images&include_image_language=en,null`,
      key,
    );

    const genres = (Array.isArray(detail.genres) ? detail.genres : [])
      .map((g) => g?.name)
      .filter(Boolean)
      .slice(0, 4);

    const countries = (Array.isArray(detail.production_countries) ? detail.production_countries : [])
      .map((c) => c?.name)
      .filter(Boolean)
      .slice(0, 4);

    let director = '';
    if (type === 'movie') {
      const crew = Array.isArray(detail.credits?.crew) ? detail.credits.crew : [];
      director = crew
        .filter((c) => c?.job === 'Director' && c?.name)
        .map((c) => c.name)
        .slice(0, 2)
        .join(', ');
    } else {
      const creators = Array.isArray(detail.created_by) ? detail.created_by : [];
      director = creators.map((c) => c?.name).filter(Boolean).slice(0, 2).join(', ');
    }

    const cast = (Array.isArray(detail.credits?.cast) ? detail.credits.cast : [])
      .filter((c) => c?.name)
      .slice(0, 12)
      .map((c) => ({
        name: String(c.name).trim(),
        character: String(c.character || '').trim(),
        photo: c.profile_path ? `${IMG_CAST}${c.profile_path}` : '',
      }));

    const rawDate = type === 'movie' ? detail.release_date : detail.first_air_date;
    const rawRuntime = type === 'movie'
      ? detail.runtime
      : (Array.isArray(detail.episode_run_time) ? detail.episode_run_time[0] : 0);
    const vote = Number(detail.vote_average || 0);

    res.setHeader('Cache-Control', 'public, s-maxage=86400, stale-while-revalidate=604800');
    res.status(200).json({
      ok: true,
      tmdbId: id,
      type,
      title: String(type === 'movie' ? (detail.title || '') : (detail.name || '')).trim(),
      synopsis: String(detail.overview || '').trim(),
      director,
      genres: genres.join(' • '),
      releaseDate: formatFullDate(rawDate),
      rating: vote > 0 ? vote.toFixed(1) : '',
      runtime: formatRuntime(rawRuntime),
      countries: countries.join(', '),
      backdrop: detail.backdrop_path ? `${IMG_BACKDROP}${detail.backdrop_path}` : '',
      poster: detail.poster_path ? `${IMG_POSTER}${detail.poster_path}` : '',
      logo: pickEnglishLogo(detail.images),
      trailerKey: pickTrailerKey(detail.videos),
      cast,
    });
  } catch (err) {
    res.setHeader('Cache-Control', 'no-store');
    res.status(502).json({ ok: false, error: err?.message || 'TMDB detail lookup failed' });
  }
}
