(function () {
  var RELAY = 'https://ntfy.sh/';
  var $ = function (id) { return document.getElementById(id); };
  var topic = null, pollTimer = null, lastAt = 0, events = null;
  var pending = {}, loaded = {};
  var tvSupportsAi = false;
  var aiHistory = [];
  var aiBusy = false;

  // ---------- helpers ----------
  function toTopic(code) {
    var c = String(code || '').toLowerCase().replace(/[^a-z0-9]/g, '');
    return c.length === 16 ? 'cinemawall-' + c : null;
  }
  function store(k, v) { try { v === null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch (e) {} }
  function load(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function toast(text) {
    var t = $('toast'); t.textContent = text; t.classList.add('show');
    clearTimeout(t._h); t._h = setTimeout(function () { t.classList.remove('show'); }, 2300);
  }
  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  function ago(ms) {
    var s = Math.round((Date.now() - ms) / 1000);
    if (s < 60) return 'just now';
    var m = Math.round(s / 60); if (m < 60) return m + ' min ago';
    return Math.round(m / 60) + ' h ago';
  }
  function detectQuality(text) {
    var s = String(text || '').toUpperCase();
    if (/\b(4K|UHD|2160P?)\b/.test(s)) return '4K';
    if (/\b(HEVC|H\.?265|X265)\b/.test(s)) return 'HEVC';
    if (/\b(FHD|1080[PI]?)\b/.test(s)) return 'FHD';
    if (/\b(HD|720P?)\b/.test(s)) return 'HD';
    return '';
  }
  function cleanChannelName(raw) {
    var s = String(raw || '').trim();
    s = s.replace(/^\s*(?:\d+\s*·\s*)/, '');
    for (var i = 0; i < 3; i++) {
      s = s.replace(/^\s*[\[(|]\s*(?:UK|GB|US|USA|EN|ENG|IE|IRL|VIP|TOP|RAW|4K|UHD|FHD|HD|HEVC)\s*[\])|]\s*[-:|/]*\s*/i, '');
      s = s.replace(/^\s*(?:UK\/IE|UK|GB|US|USA|EN|ENG|IE|IRL|VIP|TOP|RAW|4K|UHD|FHD|HD|HEVC)\s*(?:[:|\-–—/]+|\s+\|\s*)\s*/i, '');
    }
    s = s.replace(/^\s*(?:UK|EN|ENG)\s+(?=[A-Z0-9])/i, '');
    for (var j = 0; j < 3; j++) {
      var next = s.replace(/(?:\s*[\[(|•·\-]\s*|\s+)(?:4K|UHD|FHD|HD|SD|HEVC|H\.?265|1080[PI]?|720P?|2160P?|50FPS|60FPS|RAW|VIP|BACKUP|BKP|ALT)\s*[\])|]?\s*$/i, '').trim();
      if (next.length >= 2) s = next;
    }
    return s.replace(/\s{2,}/g, ' ').trim() || String(raw || '').trim();
  }
  function cleanDisplayTitle(raw) {
    var s = String(raw || '').trim();
    for (var i = 0; i < 3; i++) {
      s = s.replace(/^\s*[\[(|]\s*(?:UK|GB|US|USA|EN|ENG|4K|UHD|FHD|HD|HEVC|TOP|VIP|NF|NFLX|AMZ|DSNP|HBO)\s*[\])|]\s*[-:|/]*\s*/i, '');
      s = s.replace(/^\s*(?:UK|GB|US|USA|EN|ENG|4K|UHD|FHD|HD|HEVC|TOP|VIP|NF|NFLX|AMZ|DSNP|HBO)\s*(?:[:|\-–—/]+|\s+\|\s*)\s*/i, '');
    }
    s = s.replace(/\s*[\[(]\s*(?:4K|UHD|FHD|HD|SD|HEVC|1080P|720P|2160P|EN|UK|US|MULTI[\s\-]?SUB)\s*[\])]/gi, ' ');
    for (var k = 0; k < 2; k++) {
      s = s.replace(/\s+(?:4K|UHD|FHD|HD|HEVC|1080P|720P)\s*$/i, '').replace(/\s*\(\s*(?:19|20)\d\d\s*\)\s*$/, '').trim();
    }
    return s.replace(/\s{2,}/g, ' ').trim() || String(raw || '').trim();
  }
  var TILE_GRADIENTS = [
    'linear-gradient(145deg, #2d1638, #11131f)',
    'linear-gradient(145deg, #162640, #0d111d)',
    'linear-gradient(145deg, #3a1924, #120e18)',
    'linear-gradient(145deg, #123134, #0b141a)',
    'linear-gradient(145deg, #332515, #14110f)',
  ];
  function tileGradient(seed) {
    var h = 0, s = String(seed || '');
    for (var i = 0; i < s.length; i++) h = ((h << 5) - h + s.charCodeAt(i)) | 0;
    return TILE_GRADIENTS[Math.abs(h) % TILE_GRADIENTS.length];
  }
  function normalizeTitle(raw) {
    return String(raw || '')
      .toLowerCase()
      .replace(/^\s*(?:uk|us|en|eng|4k|uhd|fhd|hd|hevc|top|vip|vod)\s*[:|\-–—/]\s*/i, '')
      .replace(/\[[^\]]*\]/g, ' ')
      .replace(/\((?:19\d\d|20\d\d|4k|uhd|fhd|hd|sd|hevc|cam|ts|en|uk|us)\)/gi, ' ')
      .replace(/\b(4k|uhd|fhd|hd|sd|hevc|h\.?265|x265|1080p|720p|2160p|multi|sub|dub)\b/gi, ' ')
      .trim()
      .replace(/\b(?:19|20)\d\d\s*$/, '')
      .replace(/[^a-z0-9]+/g, ' ')
      .trim();
  }
  function scoreCandidate(item, wantTitle, wantYear, allowForeign) {
    var title = String(item.title || '');
    var sub = String(item.sub || '');
    var combined = title + ' ' + sub;
    var normItem = normalizeTitle(title);
    var normWant = normalizeTitle(wantTitle);
    if (!normItem || !normWant) return -1;
    var score = 0;
    if (normItem === normWant) score += 100;
    else if (normItem.indexOf(normWant + ' ') === 0 || normItem.endsWith(' ' + normWant)) score += 75;
    else if (normItem.indexOf(normWant) !== -1) score += 55;
    else {
      var wt = normWant.split(' ').filter(function (w) { return w.length > 1; });
      var it = normItem.split(' ');
      var hits = wt.filter(function (w) { return it.indexOf(w) !== -1; }).length;
      if (!wt.length || hits / wt.length < 0.75) return -1;
      score += Math.round((hits / wt.length) * 50);
    }
    if (wantYear && combined.indexOf(String(wantYear)) !== -1) score += 20;
    var q = detectQuality(combined);
    if (q === '4K') score += 16;
    else if (q === 'HEVC') score += 14;
    else if (q === 'FHD') score += 12;
    else if (q === 'HD') score += 8;
    if (/\b(UK|EN|ENG|ENGLISH)\b/i.test(combined)) score += 6;
    if (/\b(CAM|HDCAM|TS|HDTS|TELESYNC|SCREENER)\b/i.test(combined)) score -= 40;
    if (!allowForeign && /\b(FR|DE|ES|IT|PT|NL|PL|TR|AR|RU|IN|HI|RO|GR|FRENCH|GERMAN|SPANISH|ITALIAN|ARABIC|TURKISH|HINDI)\b/i.test(combined) && !/\b(UK|EN|ENG|ENGLISH)\b/i.test(combined)) {
      score -= 45;
    }
    return score;
  }
  function pickBest(items, wantTitle, wantYear, allowForeign) {
    var best = null, bestScore = -1;
    (items || []).forEach(function (it) {
      var s = scoreCandidate(it, wantTitle, wantYear, allowForeign);
      if (s > bestScore) { bestScore = s; best = it; }
    });
    return bestScore >= 40 ? best : null;
  }

  // ---------- talking to the TV (ntfy.sh) ----------
  // Sends through Cinema Wall's own site first (its address isn't tied to your
  // home's ntfy.sh allowance of 250 messages per 12 hours), then straight to ntfy.sh.
  function publish(body) {
    function direct() {
      return fetch(RELAY + topic, { method: 'POST', body: body }).then(function (r) {
        if (r.status === 429) throw new Error('busy');
        if (!r.ok) throw new Error(r.status);
      });
    }
    return fetch('/api/relay?topic=' + encodeURIComponent(topic), {
      method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: body,
    }).then(function (r) { if (!r.ok) throw new Error(r.status); })
      .catch(function () { return direct(); });
  }

  function send(cmd, label, retried) {
    if (!topic) return Promise.reject();
    return publish(cmd)
      .then(function () {
        if (label) toast(label);
        setTimeout(poll, 3500); setTimeout(poll, 8000);
      })
      .catch(function (e) {
        if (!retried) { setTimeout(function () { send(cmd, label, true); }, 1500); return; }
        toast(e && e.message === 'busy'
          ? 'The relay is busy — wait a few seconds and try again'
          : 'Couldn’t reach the relay — check your signal');
      });
  }

  function ask(obj, timeoutMs) {
    var rq = Math.random().toString(36).slice(2, 10);
    obj.rq = rq;
    return new Promise(function (resolve, reject) {
      var timer = setTimeout(function () { delete pending[rq]; reject(new Error('timeout')); }, timeoutMs || 15000);
      pending[rq] = function (data) { clearTimeout(timer); delete pending[rq]; resolve(data); };
      publish(JSON.stringify(obj)).catch(function () {
        clearTimeout(timer); delete pending[rq]; reject(new Error('relay'));
      });
    });
  }

  function listen() {
    if (events) events.close();
    events = new EventSource(RELAY + topic + '-reply/sse');
    events.onmessage = function (e) {
      try {
        var o = JSON.parse(e.data);
        if (o.event && o.event !== 'message') return;
        var data = JSON.parse(o.message);
        if (data.rq && pending[data.rq]) pending[data.rq](data);
      } catch (err) {}
    };
  }

  function failed(box) {
    box.innerHTML = '';
    box.appendChild(el('div', 'empty', 'The TV didn’t answer. Check it’s on, Cinema Wall is open and Phone remote is switched on.'));
  }

  // ---------- TV status ----------
  function render(st) {
    $('now').textContent = st.now ? cleanChannelName(st.now) : 'Not watching live TV';
    $('prog').textContent = st.prog || '';
    var state = st.state || '';
    $('state').textContent = state;
    $('state').className = 'muted state ' + (/lost|reconnect/i.test(state) ? 'bad' : (/playing/i.test(state) ? 'ok' : ''));
    lastAt = st.at || 0;
    $('age').textContent = lastAt ? 'Updated ' + ago(lastAt) : '';
    tvSupportsAi = Boolean(st.ai);
    var tv = currentTv();
    if (tv) {
      tv.seen = lastAt;
      if (st.name && st.name !== 'TV' && st.name !== tv.name) tv.name = st.name;
      saveTvs(); renderTvBar();
    }
    var pill = $('tv-mode');
    pill.textContent = tvSupportsAi ? 'TV Ready · Fast AI' : 'TV Connected';
    pill.className = 'status-pill ok';

    var favs = st.favs || [];
    $('favwrap').classList.toggle('hidden', favs.length === 0);
    var box = $('favs'); box.innerHTML = '';
    favs.forEach(function (f) {
      var label = cleanChannelName(f[1]);
      var b = el('button', 'small', label);
      b.addEventListener('click', function () { send('id:' + f[0], 'Switching to ' + label); });
      box.appendChild(b);
    });
  }

  function poll() {
    if (!topic) return Promise.resolve();
    return fetch(RELAY + topic + '-status/json?poll=1&since=12h')
      .then(function (r) { return r.text(); })
      .then(function (text) {
        var latest = null;
        text.trim().split('\n').forEach(function (l) {
          try { var o = JSON.parse(l); if (o.event === 'message') latest = o; } catch (e) {}
        });
        if (!latest) {
          $('now').textContent = 'Waiting for the TV…';
          $('state').textContent = 'Make sure the TV is on and Phone remote is switched on.';
          $('tv-mode').textContent = 'Offline';
          $('tv-mode').className = 'status-pill bad';
          return;
        }
        try { render(JSON.parse(latest.message)); } catch (e) {}
      })
      .catch(function () {});
  }

  // ---------- AI Concierge ----------
  function setAiStatus(msg) {
    if (!msg) {
      $('ai-status').classList.add('hidden');
      return;
    }
    $('ai-status-text').textContent = msg;
    $('ai-status').classList.remove('hidden');
  }

  function setAiError(msg) {
    var box = $('ai-error');
    if (!msg) { box.classList.add('hidden'); return; }
    box.textContent = msg;
    box.classList.remove('hidden');
  }

  function callConciergeApi(payload) {
    return fetch('/api/concierge', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (data) {
        if (!r.ok) throw new Error(data.error || ('AI server error (' + r.status + ')'));
        return data;
      });
    });
  }

  // Runs async tasks with limited concurrency so ntfy.sh stays fast & reliable.
  function runBatched(items, concurrency, fn) {
    var out = new Array(items.length);
    var idx = 0;
    function worker() {
      if (idx >= items.length) return Promise.resolve();
      var i = idx++;
      return Promise.resolve().then(function () { return fn(items[i], i); })
        .then(function (res) { out[i] = res; })
        .catch(function () { out[i] = null; })
        .then(worker);
    }
    var workers = [];
    for (var w = 0; w < Math.min(concurrency, items.length); w++) workers.push(worker());
    return Promise.all(workers).then(function () { return out; });
  }

  function searchTvLegacy(plan, query) {
    var liveHits = [], movieHits = [], seriesHits = [];
    var tvReachable = false;
    var tasks = [];

    // 1. Live TV search via existing 'guide' command (pages 1-2 of All/Favourites)
    if (plan.wants.indexOf('live') !== -1) {
      tasks.push(
        ask({ cmd: 'guide', group: 'All', from: 0 }, 12000).then(function (d1) {
          tvReachable = true;
          var all = (d1.items || []).slice();
          var p2 = d1.next > 0
            ? ask({ cmd: 'guide', group: 'All', from: d1.next }, 10000).then(function (d2) { all = all.concat(d2.items || []); }).catch(function () {})
            : Promise.resolve();
          return p2.then(function () {
            if (plan.liveMode === 'browse' || !plan.liveKeywords.length) {
              var withProg = all.filter(function (c) { return c.now; });
              var pool = withProg.length ? withProg : all;
              return callConciergeApi({ action: 'rankLive', query: query, channels: pool.slice(0, 45) })
                .then(function (ranked) {
                  var byId = {};
                  pool.forEach(function (c) { byId[c.id] = c; });
                  (ranked.picks || []).forEach(function (p) {
                    if (byId[p.id]) liveHits.push(Object.assign({}, byId[p.id], { reason: p.reason }));
                  });
                }).catch(function () {
                  liveHits = pool.slice(0, 6);
                });
            }
            var kws = plan.liveKeywords.map(function (k) { return k.toLowerCase(); });
            liveHits = all
              .map(function (c) {
                var hay = (c.name + ' ' + (c.now || '') + ' ' + (c.next || '')).toLowerCase();
                var score = 0;
                kws.forEach(function (k) { if (hay.indexOf(k) !== -1) score += 20; });
                if (score === 0) return null;
                var q = detectQuality(c.name);
                if (q === '4K') score += 8;
                else if (q === 'HEVC') score += 7;
                else if (q === 'FHD') score += 6;
                else if (q === 'HD') score += 4;
                return { c: c, score: score };
              })
              .filter(Boolean)
              .sort(function (a, b) { return b.score - a.score; })
              .slice(0, 8)
              .map(function (x) { return x.c; });
          });
        }).catch(function () {})
      );
    }

    // 2. Films search via existing 'movies' command (top 10 picks, batched 3 at a time)
    if (plan.wants.indexOf('movies') !== -1 && plan.moviePicks.length) {
      var mPicks = plan.moviePicks.slice(0, 10);
      tasks.push(
        runBatched(mPicks, 3, function (pick) {
          return ask({ cmd: 'movies', q: pick.title, cat: '', from: 0 }, 10000).then(function (d) {
            tvReachable = true;
            var best = pickBest(d.items || [], pick.title, pick.year, plan.allowForeign);
            return best ? Object.assign({}, best, { reason: pick.reason, year: pick.year }) : null;
          });
        }).then(function (hits) {
          var seen = {};
          hits.forEach(function (h) { if (h && !seen[h.id]) { seen[h.id] = 1; movieHits.push(h); } });
        })
      );
    }

    // 3. Series search via existing 'series' command (top 8 picks, batched 3 at a time)
    if (plan.wants.indexOf('series') !== -1 && plan.seriesPicks.length) {
      var sPicks = plan.seriesPicks.slice(0, 8);
      tasks.push(
        runBatched(sPicks, 3, function (pick) {
          return ask({ cmd: 'series', q: pick.title, cat: '', from: 0 }, 10000).then(function (d) {
            tvReachable = true;
            var best = pickBest(d.items || [], pick.title, '', plan.allowForeign);
            return best ? Object.assign({}, best, { reason: pick.reason }) : null;
          });
        }).then(function (hits) {
          var seen = {};
          hits.forEach(function (h) { if (h && !seen[h.id]) { seen[h.id] = 1; seriesHits.push(h); } });
        })
      );
    }

    return Promise.all(tasks).then(function () {
      return { tvReachable: tvReachable, live: liveHits, movies: movieHits, series: seriesHits };
    });
  }

  function searchTvFast(plan, query) {
    var payload = {
      cmd: 'aisearch',
      movies: plan.wants.indexOf('movies') !== -1 ? plan.moviePicks.map(function (p) { return p.title; }) : [],
      years: plan.wants.indexOf('movies') !== -1 ? plan.moviePicks.map(function (p) { return p.year || ''; }) : [],
      series: plan.wants.indexOf('series') !== -1 ? plan.seriesPicks.map(function (p) { return p.title; }) : [],
      live: plan.wants.indexOf('live') !== -1 ? plan.liveKeywords : [],
      browseLive: plan.liveMode === 'browse',
      foreign: Boolean(plan.allowForeign),
    };
    return ask(payload, 15000).then(function (res) {
      var movieReasons = {};
      plan.moviePicks.forEach(function (p, i) { movieReasons[i] = p.reason; });
      var seriesReasons = {};
      plan.seriesPicks.forEach(function (p, i) { seriesReasons[i] = p.reason; });

      var movies = (res.movies || []).map(function (m) {
        return Object.assign({}, m, { reason: movieReasons[m.pi] || '' });
      });
      var series = (res.series || []).map(function (s) {
        return Object.assign({}, s, { reason: seriesReasons[s.pi] || '' });
      });
      var live = res.live || [];

      if (plan.liveMode === 'browse' && live.length > 0) {
        setAiStatus('Picking the standout shows on live TV right now…');
        return callConciergeApi({ action: 'rankLive', query: query, channels: live })
          .then(function (ranked) {
            var byId = {};
            live.forEach(function (c) { byId[c.id] = c; });
            var picked = (ranked.picks || []).map(function (p) {
              return byId[p.id] ? Object.assign({}, byId[p.id], { reason: p.reason }) : null;
            }).filter(Boolean);
            return {
              tvReachable: true,
              summaryOverride: ranked.summary,
              live: picked.length ? picked : live.slice(0, 6),
              movies: movies,
              series: series,
            };
          })
          .catch(function () { return { tvReachable: true, live: live.slice(0, 6), movies: movies, series: series }; });
      }
      return { tvReachable: true, live: live, movies: movies, series: series };
    });
  }

  function renderAiResults(plan, found) {
    var box = $('ai-results');
    box.innerHTML = '';

    var summaryText = found.summaryOverride || plan.summary;
    $('ai-summary').textContent = summaryText;
    $('ai-summary').classList.remove('hidden');
    $('ai-followup').classList.remove('hidden');

    if (!found.tvReachable) {
      var warn = el('div', 'notice', 'Couldn’t reach your Firestick to check your library — make sure Cinema Wall is open and Phone remote is switched on. Here are the AI picks anyway:');
      box.appendChild(warn);
      if (plan.moviePicks.length) {
        box.appendChild(el('h3', null, 'Suggested films'));
        var ml = el('div', 'list');
        plan.moviePicks.slice(0, 8).forEach(function (p) {
          var card = el('div', 'ai-card');
          var body = el('div', 'ai-body');
          body.appendChild(el('div', 'ai-title', p.title + (p.year ? ' (' + p.year + ')' : '')));
          if (p.reason) body.appendChild(el('div', 'ai-reason', p.reason));
          card.appendChild(body);
          ml.appendChild(card);
        });
        box.appendChild(ml);
      }
      return;
    }

    var totalFound = found.live.length + found.movies.length + found.series.length;
    if (totalFound === 0) {
      box.appendChild(el('div', 'empty', 'None of those turned up in your TV’s library right now. Try a broader vibe or tap “Different picks” above.'));
      return;
    }

    if (found.live.length) {
      box.appendChild(el('h3', null, 'On Live TV now (' + found.live.length + ')'));
      var ll = el('div', 'list');
      found.live.forEach(function (c) {
        var cleanName = cleanChannelName(c.name);
        var q = c.q || detectQuality(c.name);
        var card = el('div', 'ai-card');
        var logoBox = el('div', 'ch-logo');
        if (c.logo) {
          var limg = el('img');
          limg.src = c.logo; limg.alt = ''; limg.loading = 'lazy';
          limg.onerror = function () { logoBox.textContent = cleanName.slice(0, 2).toUpperCase(); };
          logoBox.appendChild(limg);
        } else {
          logoBox.textContent = cleanName.slice(0, 2).toUpperCase();
        }
        card.appendChild(logoBox);

        var body = el('div', 'ai-body');
        var head = el('div', 'ai-head');
        head.appendChild(el('span', 'tag live', 'LIVE'));
        if (q) head.appendChild(el('span', 'tag ' + (q === '4K' || q === 'HEVC' ? 'q4k' : 'qhd'), q));
        body.appendChild(head);

        body.appendChild(el('div', 'ai-title', cleanName));
        if (c.now) body.appendChild(el('div', 'ai-reason', c.now + (c.t ? '  ·  ' + c.t : '')));
        if (c.reason) body.appendChild(el('div', 'ai-meta', '✨ ' + c.reason));
        else if (c.next) body.appendChild(el('div', 'ai-meta', 'Next: ' + c.next));

        if (typeof c.pc === 'number' && c.pc >= 0) {
          var bar = el('div', 'bar');
          var fill = el('i');
          fill.style.width = c.pc + '%';
          bar.appendChild(fill);
          body.appendChild(bar);
        }

        var actions = el('div', 'ai-actions');
        var playBtn = el('button', 'primary', '▶ Watch on TV');
        playBtn.addEventListener('click', function () { send('id:' + c.id, 'Switching TV to ' + cleanName); });
        actions.appendChild(playBtn);
        body.appendChild(actions);
        card.appendChild(body);
        ll.appendChild(card);
      });
      box.appendChild(ll);
    }

    if (found.movies.length) {
      box.appendChild(el('h3', null, 'Films in your library (' + found.movies.length + ')'));
      var fl = el('div', 'list');
      found.movies.forEach(function (m) {
        var cleanTitle = cleanDisplayTitle(m.title);
        var q = m.q || detectQuality(m.title + ' ' + (m.sub || ''));
        var card = el('div', 'ai-card');
        if (m.poster) {
          var img = el('img', 'ai-poster');
          img.src = m.poster;
          img.alt = '';
          img.loading = 'lazy';
          img.onerror = function () { img.style.display = 'none'; };
          card.appendChild(img);
        }
        var body = el('div', 'ai-body');
        var head = el('div', 'ai-head');
        head.appendChild(el('span', 'tag', 'FILM'));
        if (q) head.appendChild(el('span', 'tag ' + (q === '4K' || q === 'HEVC' ? 'q4k' : 'qhd'), q));
        body.appendChild(head);

        body.appendChild(el('div', 'ai-title', cleanTitle));
        if (m.reason) body.appendChild(el('div', 'ai-reason', m.reason));
        if (m.sub) body.appendChild(el('div', 'ai-meta', m.sub));

        var actions = el('div', 'ai-actions');
        var playBtn = el('button', 'primary', '▶ Play on TV');
        playBtn.addEventListener('click', function () {
          ask({ cmd: 'playmovie', id: m.id }).catch(function () {});
          toast('Playing ' + cleanTitle + ' on your TV');
          setTimeout(poll, 4000);
        });
        actions.appendChild(playBtn);
        body.appendChild(actions);
        card.appendChild(body);
        fl.appendChild(card);
      });
      box.appendChild(fl);
    }

    if (found.series.length) {
      box.appendChild(el('h3', null, 'Series in your library (' + found.series.length + ')'));
      var sl = el('div', 'list');
      found.series.forEach(function (s) {
        var cleanTitle = cleanDisplayTitle(s.title);
        var card = el('div', 'ai-card');
        if (s.poster) {
          var img = el('img', 'ai-poster');
          img.src = s.poster;
          img.alt = '';
          img.loading = 'lazy';
          img.onerror = function () { img.style.display = 'none'; };
          card.appendChild(img);
        }
        var body = el('div', 'ai-body');
        var head = el('div', 'ai-head');
        head.appendChild(el('span', 'tag', 'SERIES'));
        body.appendChild(head);

        body.appendChild(el('div', 'ai-title', cleanTitle));
        if (s.reason) body.appendChild(el('div', 'ai-reason', s.reason));
        if (s.sub) body.appendChild(el('div', 'ai-meta', s.sub));

        var actions = el('div', 'ai-actions');
        var epBtn = el('button', 'primary', 'Pick Episode →');
        epBtn.addEventListener('click', function () {
          showTab('series');
          openSeries({ id: s.id, title: cleanTitle });
        });
        actions.appendChild(epBtn);
        body.appendChild(actions);
        card.appendChild(body);
        sl.appendChild(card);
      });
      box.appendChild(sl);
    }
  }

  function runAiQuery(queryText) {
    var q = String(queryText || '').trim();
    if (!q || aiBusy) return;
    aiBusy = true;
    $('ai-q').value = q;
    $('ai-q').blur();
    $('ai-go').disabled = true;
    setAiError('');
    setAiStatus('Asking Gemini for picks…');

    callConciergeApi({
      action: 'plan',
      query: q,
      history: aiHistory.slice(-6),
      nowIso: new Date().toISOString(),
      timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone || 'Europe/London',
    })
      .then(function (plan) {
        aiHistory.push({ role: 'user', text: q });
        aiHistory.push({ role: 'assistant', text: plan.summary });
        if (aiHistory.length > 8) aiHistory = aiHistory.slice(-8);

        setAiStatus(tvSupportsAi ? 'Checking your TV library…' : 'Searching your TV library & guide…');
        var searchPromise = tvSupportsAi
          ? searchTvFast(plan, q).catch(function () { return searchTvLegacy(plan, q); })
          : searchTvLegacy(plan, q);

        return searchPromise.then(function (found) {
          setAiStatus('');
          renderAiResults(plan, found);
        });
      })
      .catch(function (err) {
        setAiStatus('');
        setAiError(err.message || 'Could not reach the AI concierge.');
      })
      .then(function () {
        aiBusy = false;
        $('ai-go').disabled = false;
      });
  }

  // Voice input (Web Speech API)
  var SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (SpeechRec) {
    var micBtn = $('ai-mic');
    micBtn.classList.remove('hidden');
    var rec = null;
    micBtn.addEventListener('click', function () {
      if (rec) { rec.stop(); return; }
      rec = new SpeechRec();
      rec.lang = 'en-GB';
      rec.interimResults = false;
      rec.maxAlternatives = 1;
      micBtn.classList.add('listening');
      rec.onresult = function (ev) {
        var spoken = ev.results[0] && ev.results[0][0] ? ev.results[0][0].transcript : '';
        if (spoken) runAiQuery(spoken);
      };
      rec.onerror = function () { toast('Could not hear voice input — try typing'); };
      rec.onend = function () { micBtn.classList.remove('listening'); rec = null; };
      rec.start();
    });
  }

  $('ai-go').addEventListener('click', function () { runAiQuery($('ai-q').value); });
  $('ai-q').addEventListener('keydown', function (e) { if (e.key === 'Enter') runAiQuery($('ai-q').value); });
  document.querySelectorAll('#ai-chips .chip').forEach(function (c) {
    c.addEventListener('click', function () { runAiQuery(c.dataset.prompt); });
  });
  document.querySelectorAll('#ai-followup .chip[data-followup]').forEach(function (c) {
    c.addEventListener('click', function () { runAiQuery(c.dataset.followup); });
  });
  $('ai-reset').addEventListener('click', function () {
    aiHistory = [];
    $('ai-q').value = '';
    $('ai-summary').classList.add('hidden');
    $('ai-followup').classList.add('hidden');
    $('ai-results').innerHTML = '';
    setAiError('');
    $('ai-q').focus();
  });

  // Check server health on load to show a helpful badge
  fetch('/api/health').then(function (r) { return r.json(); }).then(function (h) {
    if (!h.aiConfigured) {
      $('ai-badge').textContent = 'Add Gemini Key';
    }
  }).catch(function () {});

  // ---------- lists (visual tiles & channel cards) ----------
  function fillSelect(sel, items, first) {
    var keep = sel.value;
    sel.innerHTML = '';
    if (first) { var o0 = el('option', null, first); o0.value = ''; sel.appendChild(o0); }
    (items || []).forEach(function (g) {
      var val = typeof g === 'string' ? g : (g.id || '');
      var label = typeof g === 'string' ? g : (g.label || g.id || '');
      var o = el('option', null, label);
      o.value = val;
      sel.appendChild(o);
    });
    if (keep) sel.value = keep;
  }

  function posterTile(title, sub, poster, quality, onClick) {
    var cleanTitle = cleanDisplayTitle(title);
    var q = quality || detectQuality(title + ' ' + (sub || ''));
    var tile = el('button', 'poster-tile');

    var art = el('div', 'poster-art');
    art.style.background = tileGradient(cleanTitle);
    var fallback = el('div', 'poster-fallback', cleanTitle);
    art.appendChild(fallback);
    if (poster) {
      var img = el('img');
      img.src = poster;
      img.alt = cleanTitle;
      img.loading = 'lazy';
      img.onload = function () { fallback.style.display = 'none'; };
      img.onerror = function () { img.remove(); };
      art.appendChild(img);
    }
    art.appendChild(el('div', 'poster-scrim'));
    if (q) {
      var badge = el('span', 'poster-q tag ' + (q === '4K' || q === 'HEVC' ? 'q4k' : 'qhd'), q);
      art.appendChild(badge);
    }
    tile.appendChild(art);

    var info = el('div', 'poster-info');
    info.appendChild(el('div', 'poster-title', cleanTitle));
    if (sub) info.appendChild(el('div', 'poster-sub', sub));
    tile.appendChild(info);

    tile.addEventListener('click', onClick);
    return tile;
  }

  function pager(listBox, moreBtn, req, row) {
    var next = 0, busy = false;
    function fetchPage(reset) {
      if (busy) return; busy = true;
      if (reset) { next = 0; listBox.innerHTML = ''; listBox.appendChild(el('div', 'empty', 'Asking the TV…')); }
      var r = req(); r.from = next;
      ask(r).then(function (data) {
        if (reset || listBox.querySelector('.empty')) listBox.innerHTML = '';
        (data.items || []).forEach(function (it) { listBox.appendChild(row(it, data)); });
        if (!listBox.children.length) listBox.appendChild(el('div', 'empty', 'Nothing here.'));
        next = data.next; moreBtn.classList.toggle('hidden', !(next > 0));
      }).catch(function () { failed(listBox); moreBtn.classList.add('hidden'); })
        .then(function () { busy = false; });
    }
    moreBtn.addEventListener('click', function () { fetchPage(false); });
    return fetchPage;
  }

  function itemButton(title, sub, extra) {
    var b = el('button', 'item');
    b.appendChild(el('div', 't', title));
    if (extra) b.appendChild(extra);
    if (sub) b.appendChild(el('div', 's', sub));
    return b;
  }

  var guidePage = pager($('guidelist'), $('guidemore'),
    function () { return { cmd: 'guide', group: $('group').value }; },
    function (c) {
      var cleanName = cleanChannelName(c.name);
      var q = c.q || detectQuality(c.name);
      var card = el('button', 'ch-card');
      var logoBox = el('div', 'ch-logo');
      if (c.logo) {
        var img = el('img');
        img.src = c.logo; img.alt = ''; img.loading = 'lazy';
        img.onerror = function () { logoBox.textContent = cleanName.slice(0, 2).toUpperCase(); };
        logoBox.appendChild(img);
      } else {
        logoBox.textContent = cleanName.slice(0, 2).toUpperCase();
      }
      card.appendChild(logoBox);

      var body = el('div', 'ch-body');
      var top = el('div', 'ch-top');
      top.appendChild(el('div', 'ch-name', cleanName));
      if (q) top.appendChild(el('span', 'tag ' + (q === '4K' || q === 'HEVC' ? 'q4k' : 'qhd'), q));
      body.appendChild(top);
      if (c.now) body.appendChild(el('div', 'ch-now', c.now + (c.t ? '  ·  ' + c.t : '')));
      if (c.pc >= 0) { var bar = el('div', 'bar'); var fill = el('i'); fill.style.width = c.pc + '%'; bar.appendChild(fill); body.appendChild(bar); }
      if (c.next) body.appendChild(el('div', 'ch-next', 'Next: ' + c.next));
      card.appendChild(body);

      card.dataset.search = (cleanName + ' ' + (c.now || '') + ' ' + (c.next || '')).toLowerCase();
      card.addEventListener('click', function () { send('id:' + c.id, 'Switching to ' + cleanName); });
      return card;
    });
  $('group').addEventListener('change', function () { store('cw_group', $('group').value); $('gq').value = ''; guidePage(true); });
  $('gq').addEventListener('input', function () {
    var needle = $('gq').value.trim().toLowerCase();
    Array.from($('guidelist').children).forEach(function (node) {
      if (!node.dataset.search) return;
      node.classList.toggle('hidden', needle && node.dataset.search.indexOf(needle) === -1);
    });
  });

  var filmPage = pager($('filmlist'), $('filmmore'),
    function () { return { cmd: 'movies', q: $('fq').value.trim(), cat: $('fcat').value }; },
    function (m) {
      var cleanTitle = cleanDisplayTitle(m.title);
      return posterTile(cleanTitle, m.sub, m.poster, m.q, function () {
        ask({ cmd: 'playmovie', id: m.id }).catch(function () {});
        toast('Playing ' + cleanTitle + ' on the TV');
        setTimeout(poll, 4000);
      });
    });
  $('fgo').addEventListener('click', function () { $('fq').blur(); filmPage(true); });
  $('fq').addEventListener('keydown', function (e) { if (e.key === 'Enter') { $('fq').blur(); filmPage(true); } });
  $('fcat').addEventListener('change', function () { filmPage(true); });

  var currentSeries = null;
  var seriesPage = pager($('serieslist'), $('seriesmore'),
    function () { return { cmd: 'series', q: $('sq').value.trim(), cat: $('scat').value }; },
    function (s) {
      var cleanTitle = cleanDisplayTitle(s.title);
      return posterTile(cleanTitle, s.sub, s.poster, s.q, function () {
        openSeries({ id: s.id, title: cleanTitle });
      });
    });
  $('sgo').addEventListener('click', function () { $('sq').blur(); seriesPage(true); });
  $('sq').addEventListener('keydown', function (e) { if (e.key === 'Enter') { $('sq').blur(); seriesPage(true); } });
  $('scat').addEventListener('change', function () { seriesPage(true); });

  var epPage = pager($('eplist'), $('epmore'),
    function () { var r = { cmd: 'episodes', id: currentSeries.id }; if ($('season').value) r.season = +$('season').value; return r; },
    function (e, data) {
      if (data.seasons) {
        var sel = $('season'), want = String(data.season);
        if (sel.options.length !== data.seasons.length) {
          sel.innerHTML = '';
          data.seasons.forEach(function (n) { var o = el('option', null, 'Season ' + n); o.value = n; sel.appendChild(o); });
        }
        sel.value = want;
      }
      var b = itemButton(e.t, '');
      b.addEventListener('click', function () { ask({ cmd: 'playep', id: currentSeries.id, i: e.i }).catch(function () {}); toast('Playing on the TV'); });
      return b;
    });

  function openSeries(s) {
    currentSeries = s;
    $('eptitle').textContent = s.title;
    $('season').innerHTML = '';
    $('serieslistview').classList.add('hidden');
    $('episodeview').classList.remove('hidden');
    window.scrollTo(0, 0);
    epPage(true);
  }
  $('season').addEventListener('change', function () { epPage(true); });
  $('epback').addEventListener('click', function () {
    $('episodeview').classList.add('hidden'); $('serieslistview').classList.remove('hidden');
  });

  // ---------- tabs ----------
  function showTab(name) {
    ['ai', 'remote', 'guide', 'films', 'series'].forEach(function (t) {
      $('tab-' + t).classList.toggle('hidden', t !== name);
    });
    document.querySelectorAll('#tabs button').forEach(function (b) { b.classList.toggle('on', b.dataset.tab === name); });
    window.scrollTo(0, 0);
    if (loaded[name]) return;
    loaded[name] = true;
    if (name === 'guide') {
      ask({ cmd: 'groups' }).then(function (d) {
        fillSelect($('group'), d.items || []);
        var saved = load('cw_group'); if (saved) $('group').value = saved;
        guidePage(true);
      }).catch(function () { loaded.guide = false; failed($('guidelist')); });
    } else if (name === 'films') {
      ask({ cmd: 'moviecats' }).then(function (d) { fillSelect($('fcat'), d.items || [], 'All categories'); }).catch(function () {});
      filmPage(true);
    } else if (name === 'series') {
      ask({ cmd: 'seriescats' }).then(function (d) { fillSelect($('scat'), d.items || [], 'All categories'); }).catch(function () {});
      seriesPage(true);
    }
  }
  document.querySelectorAll('#tabs button').forEach(function (b) {
    b.addEventListener('click', function () { showTab(b.dataset.tab); });
  });

  // ---------- startup ----------
  function showApp() {
    $('pair').classList.add('hidden'); $('app').classList.remove('hidden'); $('tabs').classList.remove('hidden');
    $('tvbar').classList.remove('hidden');
    loaded = {}; pending = {};
    listen();
    // Only ask the TV for news if what's on the relay is more than 2 minutes old.
    poll().then(function () { if (!lastAt || Date.now() - lastAt > 120000) send('status'); });
    clearInterval(pollTimer); pollTimer = setInterval(poll, 20000);
    showTab('ai');
  }
  function showPair() {
    clearInterval(pollTimer); if (events) events.close();
    $('app').classList.add('hidden'); $('tabs').classList.add('hidden'); $('pair').classList.remove('hidden');
    $('tvbar').classList.add('hidden');
    $('cancelpair').classList.toggle('hidden', !topic);
  }

  // ---------- your TVs (one phone, several Fire Sticks) ----------
  var tvs = [];
  try { tvs = JSON.parse(load('cw_tvs') || '[]') || []; } catch (e) { tvs = []; }
  if (!tvs.length && load('cw_topic')) tvs = [{ topic: load('cw_topic'), name: 'My TV' }]; // from before
  function saveTvs() { store('cw_tvs', JSON.stringify(tvs)); }
  function currentTv() { for (var i = 0; i < tvs.length; i++) if (tvs[i].topic === topic) return tvs[i]; return null; }
  function addTv(t, name) {
    var tv = null;
    for (var i = 0; i < tvs.length; i++) if (tvs[i].topic === t) tv = tvs[i];
    if (!tv) { tv = { topic: t, name: name || ('TV ' + (tvs.length + 1)) }; tvs.push(tv); }
    else if (name) tv.name = name;
    saveTvs();
    return tv;
  }
  function useTv(t) {
    topic = t; store('cw_topic', t);
    $('now').textContent = 'Checking…'; $('prog').textContent = ''; $('state').textContent = ''; $('age').textContent = '';
    $('tv-mode').textContent = 'Connecting'; $('tv-mode').className = 'status-pill';
    lastAt = 0;
    renderTvBar(); showApp();
  }
  function renderTvBar() {
    var bar = $('tvbar'); bar.innerHTML = '';
    bar.classList.toggle('hidden', !topic);
    tvs.forEach(function (tv) {
      var b = el('button', 'chip' + (tv.topic === topic ? ' on' : ''));
      var fresh = tv.seen && (Date.now() - tv.seen < 15 * 60 * 1000);
      b.appendChild(el('span', 'dot' + (fresh ? ' ok' : '')));
      b.appendChild(document.createTextNode(tv.name));
      b.addEventListener('click', function () { if (tv.topic !== topic) useTv(tv.topic); });
      bar.appendChild(b);
    });
    var add = el('button', 'chip', '+ Add TV');
    add.addEventListener('click', function () { showPair(); });
    bar.appendChild(add);
  }

  // A scanned QR code / link looks like  #K7QM2XPA9RTDB4WN&n=Living%20room
  var hash = location.hash.slice(1), linkName = '';
  var nameAt = hash.indexOf('&n=');
  if (nameAt >= 0) { try { linkName = decodeURIComponent(hash.slice(nameAt + 3)); } catch (e) {} hash = hash.slice(0, nameAt); }
  var fromLink = toTopic(hash);
  if (fromLink) {
    addTv(fromLink, linkName && linkName !== 'TV' ? linkName : '');
    history.replaceState(null, '', location.pathname);
    if (linkName) setTimeout(function () { toast('Added ' + linkName); }, 400);
  }
  var saved = load('cw_topic');
  topic = fromLink || (currentTvFor(saved) ? saved : (tvs[0] && tvs[0].topic)) || null;
  function currentTvFor(t) { for (var i = 0; i < tvs.length; i++) if (tvs[i].topic === t) return true; return false; }
  if (topic) { store('cw_topic', topic); renderTvBar(); showApp(); } else showPair();

  document.querySelectorAll('#namechips .chip').forEach(function (b) {
    b.addEventListener('click', function () { $('tvname').value = b.textContent; });
  });
  $('cancelpair').addEventListener('click', function () { if (topic) { renderTvBar(); showApp(); } });
  $('savecode').addEventListener('click', function () {
    var t = toTopic($('code').value);
    if (!t) { toast('That code should be 16 letters and numbers'); return; }
    addTv(t, $('tvname').value.trim());
    $('code').value = ''; $('tvname').value = '';
    useTv(t);
  });
  $('prev').addEventListener('click', function () { send('prev', 'Previous channel'); });
  $('next').addEventListener('click', function () { send('next', 'Next channel'); });
  $('reload').addEventListener('click', function () { send('reload', 'Reloading the picture'); });
  $('home').addEventListener('click', function () { send('home', 'Going to the home screen'); });
  $('refresh').addEventListener('click', function () { send('status', 'Asking the TV…'); });
  function go() { var q = $('q').value.trim(); if (!q) return; send('play:' + q, 'Switching to ' + q); $('q').blur(); }
  $('go').addEventListener('click', go);
  $('q').addEventListener('keydown', function (e) { if (e.key === 'Enter') go(); });
  $('forget').addEventListener('click', function (e) {
    e.preventDefault();
    var tv = currentTv();
    if (!confirm('Remove ' + (tv ? tv.name : 'this TV') + ' from this phone?')) return;
    tvs = tvs.filter(function (x) { return x.topic !== topic; }); saveTvs();
    if (tvs.length) useTv(tvs[0].topic); else { store('cw_topic', null); topic = null; showPair(); }
  });
  setInterval(function () { if (lastAt) $('age').textContent = 'Updated ' + ago(lastAt); }, 30000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden && topic) { listen(); poll(); } });
})();
