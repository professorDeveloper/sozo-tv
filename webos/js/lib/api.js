(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  var BASE = 'https://apisozo.azamov.me/api';
  var TIMEOUT = 30000;
  var MEDIA_TIMEOUT = 75000;
  // Finds the IMDb id of a title, which is what subtitles are filed under. It is told the title and nothing else.
  var TITLES = 'https://v3-cinemeta.strem.io/catalog/';
  var FORBIDDEN_PARAMS = { nsfw: true, adult: true };

  function buildUrl(base, path, params) {
    var parts = [];
    if (params) {
      for (var k in params) {
        if (!Object.prototype.hasOwnProperty.call(params, k)) continue;
        if (FORBIDDEN_PARAMS[k.toLowerCase()]) continue;
        if (params[k] === null || params[k] === undefined || params[k] === '') continue;
        parts.push(encodeURIComponent(k) + '=' + encodeURIComponent(params[k]));
      }
    }
    return base + '/contents/' + path + (parts.length ? '?' + parts.join('&') : '');
  }

  // Seconds or an HTTP date. null when absent or unreadable.
  function parseRetryAfter(value, nowMs) {
    if (value === null || value === undefined) return null;
    var s = String(value).replace(/^\s+|\s+$/g, '');
    if (!s) return null;
    if (/^\d+$/.test(s)) return parseInt(s, 10);
    var when = Date.parse(s);
    if (isNaN(when)) return null;
    return Math.max(0, Math.ceil((when - (nowMs === undefined ? Date.now() : nowMs)) / 1000));
  }

  function headerFrom(all, name) {
    var lines = String(all || '').split(/\r?\n/);
    var wanted = name.toLowerCase() + ':';
    for (var i = 0; i < lines.length; i++) {
      if (lines[i].toLowerCase().indexOf(wanted) === 0) return lines[i].slice(wanted.length);
    }
    return null;
  }

  // Sentences that explain nothing to a viewer: a bare status, the API's own "nothing found", what concerns
  // only its server, a server path, or a fault in a program.
  var NO_REASON = /^http \d+$|\bthis server\b|^(video topilmadi|hech narsa topilmadi|internal server error|bad gateway|service unavailable|gateway time-?out|not found|forbidden|error|network error)\.?$|cannot read|is not (a function|defined|iterable|an object)|\b(undefined|null|json|mediaRef|urls?)\b|unexpected token|\s\/[a-z]/i;
  var MAX_REASON = 180;

  // A source's own sentence for why it failed, as one plain line, or '' when it says nothing useful.
  function reasonText(raw) {
    if (typeof raw !== 'string') return '';
    var s = Sozo.Model.cleanText(raw)
      .replace(/^SOURCE_[A-Z_]+:\s*/, '')
      .replace(/^[a-z][a-z0-9-]*:\s+/, '')
      .replace(/https?:\/\/[^\s)]+/gi, '')
      .replace(/\s+/g, ' ')
      .replace(/^ | $/g, '');
    if (s.length < 8 || /^[A-Z0-9_]+$/.test(s) || NO_REASON.test(s) || (Sozo.Filter && Sozo.Filter.isAdultText(raw))) return '';
    if (s.length > MAX_REASON) s = s.slice(0, MAX_REASON).replace(/\s+\S*$/, '') + '\u2026';
    return s.charAt(0).toUpperCase() + s.slice(1);
  }

  // What the sentences of the sources and their scripts come down to, most telling first. They are in English
  // or Uzbek, whatever the viewer reads, so a known one is said in the app's own words.
  var MEANINGS = [
    ['why.region', /\b(country|region)\b|only inside|mamlakat/i],
    ['why.expired', /\bexpired\b|no longer be matched/i],
    ['why.refused', /\b(refuse[sd]?|blocked|forbidden|captcha|cloudflare)\b|\bhttp 40[13]\b/i],
    ['why.down', /not (responding|answering)|\b(is|are) (busy|down)\b|\bno (api host )?answer|\btime(d )?-?out\b|\bnetwork\b|fetch failed|tarmoq|\bhttp (429|5\d\d)\b|try again shortly/i],
    ['why.noVideo', /\bno (playable|stream|streams|video|mp4|file|files|player|episodes)\b|no stream yet|(playlist|mp4) not found|unreadable playlist|empty playlist|oqim topilmadi|havola/i],
    ['why.gone', /\bnot found\b|taken down|\b(removed|deleted)\b|does not exist|topilmadi|\bhttp (404|410)\b/i]
  ];

  // i18n key for a reason with a known meaning, or null for one that is quoted as it stands.
  function reasonKey(text) {
    for (var i = 0; i < MEANINGS.length; i++) if (MEANINGS[i][1].test(text)) return MEANINGS[i][0];
    return null;
  }

  function httpError(status, bodyText, retryAfter) {
    var code = null;
    var reason = '';
    try {
      var body = JSON.parse(bodyText);
      if (body && typeof body.code === 'string') code = body.code;
      // 400 and 429 are about the request, and these two codes about the API's own limits, not about the source.
      if (body && status !== 400 && status !== 429 && code !== 'ROUTE_TIMEOUT' && code !== 'PROVIDER_BUSY') reason = reasonText(body.message);
    } catch (e) { code = null; }
    return { kind: 'http', status: status, code: code, retryAfter: retryAfter === undefined ? null : retryAfter, reason: reason };
  }

  // Delay before the single automatic retry, or null for none. retryAfter is null when the header
  // is absent or CORS hides it: the API does not expose it, so a packaged app usually sees null.
  function retryDelay(err) {
    if (err.kind === 'offline' || err.kind === 'aborted') return null;
    if (err.kind !== 'http') return 800;
    var s = err.status;
    if (s === 429 || s === 503) {
      if (err.code) return null;
      if (err.retryAfter === null || err.retryAfter === undefined) return 3000;
      return err.retryAfter <= 5 ? Math.max(500, err.retryAfter * 1000) : null;
    }
    if (s === 500 || s === 502 || s === 504 || (s >= 520 && s <= 530)) return 1000;
    return null;
  }

  // i18n key prefix for the viewer's message. A source's own reason is shown under it (Sozo.View.errorMessage).
  function errorKey(err) {
    if (!err) return 'err.generic';
    if (err.kind === 'offline') return 'err.offline';
    if (err.kind === 'timeout') return 'err.timeout';
    if (err.kind === 'network') return 'err.network';
    if (err.kind === 'badData') return 'err.badData';
    if (err.kind === 'adult') return 'err.notAvailable';
    if (err.kind === 'device') return 'err.source';
    var s = err.status;
    if (err.code === 'SOURCE_REGION_LOCKED' || err.code === 'GEO_BLOCKED' || s === 451) return 'err.region';
    if (err.code === 'SOURCE_RUNS_ON_DEVICE' || err.code === 'APP_UPDATE_REQUIRED' || s === 409 || s === 426 || s === 428) return 'err.device';
    if (err.code === 'SOURCE_REMOVED' || err.code === 'SOURCE_DISABLED' || s === 410) return 'err.gone';
    if (s === 429) return 'err.rate';
    if (s === 404) return 'err.notFound';
    if (s === 400) return 'err.request';
    if (s >= 500) return err.reason ? 'err.source' : 'err.unavailable';
    return 'err.generic';
  }

  function create(options) {
    var o = options || {};
    var base = o.base || BASE;
    var newXhr = o.xhr || function () { return new root.XMLHttpRequest(); };
    var setT = o.setTimeout || function (f, t) { return setTimeout(f, t); };
    var clearT = o.clearTimeout || function (id) { clearTimeout(id); };
    var online = o.isOnline || function () {
      return !(root.navigator && root.navigator.onLine === false);
    };
    var onStatus = o.onStatus || function () {};

    function once(url, timeoutMs, cb) {
      var xhr = newXhr();
      var settled = false;
      var timer = null;

      function finish(err, data) {
        if (settled) return;
        settled = true;
        if (timer !== null) clearT(timer);
        cb(err, data);
      }

      xhr.onload = function () {
        var status = xhr.status;
        if (status >= 200 && status < 300) {
          var parsed;
          try { parsed = JSON.parse(xhr.responseText); } catch (e) {
            finish({ kind: 'badData', status: status });
            return;
          }
          if (parsed === null || typeof parsed !== 'object') {
            finish({ kind: 'badData', status: status });
            return;
          }
          finish(null, parsed);
          return;
        }
        var header = null;
        try { header = headerFrom(xhr.getAllResponseHeaders(), 'retry-after'); } catch (e2) { header = null; }
        finish(httpError(status, xhr.responseText, parseRetryAfter(header)));
      };
      xhr.onerror = function () { finish({ kind: online() ? 'network' : 'offline' }); };
      xhr.ontimeout = function () { finish({ kind: 'timeout' }); };

      timer = setT(function () {
        try { xhr.abort(); } catch (e) { timer = null; }
        finish({ kind: 'timeout' });
      }, timeoutMs);

      try {
        xhr.open('GET', url, true);
        xhr.setRequestHeader('Accept', 'application/json');
        xhr.setRequestHeader('Accept-Language', 'en');
        xhr.send();
      } catch (e3) {
        finish({ kind: 'network' });
      }
      return { abort: function () { settled = true; if (timer !== null) clearT(timer); try { xhr.abort(); } catch (e) { return; } } };
    }

    function get(path, params, opts, cb) {
      return ask(buildUrl(base, path, params), opts, cb);
    }

    // cb(err, data) is called once, never after abort().
    function ask(url, opts, cb) {
      var aborted = false;
      var current = null;
      var waiter = null;
      var timeoutMs = (opts && opts.timeout) || TIMEOUT;

      function attempt(n) {
        if (!online()) {
          onStatus(false);
          waiter = setT(function () { waiter = null; if (!aborted) cb({ kind: 'offline' }); }, 0);
          return;
        }
        current = once(url, timeoutMs, function (err, data) {
          current = null;
          if (aborted) return;
          if (!err) { onStatus(true); cb(null, data); return; }
          if (err.kind === 'network' || err.kind === 'timeout') onStatus(online());
          var delay = n === 0 ? retryDelay(err) : null;
          if (delay === null) { cb(err); return; }
          waiter = setT(function () { waiter = null; if (!aborted) attempt(n + 1); }, delay);
        });
      }
      attempt(0);
      return {
        abort: function () {
          aborted = true;
          if (current) current.abort();
          if (waiter !== null) clearT(waiter);
        }
      };
    }

    // A second attempt with the trailing slash toggled, per contract section 4. Network failures
    // are not retried here because get() has already tried twice.
    function withSlashRetry(path, provider, url, extra, isEmpty, cb) {
      var handle = { abort: function () {} };
      function params(u) {
        var p = { provider: provider, url: u };
        for (var k in extra) if (Object.prototype.hasOwnProperty.call(extra, k)) p[k] = extra[k];
        return p;
      }
      handle.inner = get(path, params(url), null, function (err, data) {
        var toggled = Sozo.Model.toggleSlash(url);
        var worthRetry = toggled && (err ? err.kind === 'http' && !err.code : isEmpty(data));
        if (!worthRetry) { cb(err, data); return; }
        handle.inner = get(path, params(toggled), null, function (err2, data2) {
          if (!err2 && !isEmpty(data2)) { cb(null, data2); return; }
          if (err) cb(err); else cb(null, data);
        });
      });
      handle.abort = function () { handle.inner.abort(); };
      return handle;
    }

    return {
      get: get,
      providers: function (cb) {
        return get('providers', null, null, function (err, data) {
          // The list is the API's own, so what it says here is not a source speaking.
          if (err) err.reason = '';
          cb(err, data);
        });
      },
      health: function (cb) { return get('providers/health', null, null, cb); },
      home: function (provider, cb) { return get('home', { provider: provider }, null, cb); },
      // path comes from Model.listPath, for example "latest" or "category/popular".
      list: function (path, provider, page, cb) { return get(path, { provider: provider, page: page }, null, cb); },
      categories: function (provider, cb) { return get('categories', { provider: provider }, null, cb); },
      genres: function (provider, cb) { return get('genres', { provider: provider }, null, cb); },
      search: function (provider, q, page, cb) { return get('search', { provider: provider, q: q, page: page }, null, cb); },
      detail: function (provider, url, cb) {
        return withSlashRetry('detail', provider, url, {}, function (d) { return !d || !d.title; }, cb);
      },
      episodes: function (provider, url, page, cb) {
        return withSlashRetry('episodes', provider, url, { page: page, size: 100, sort: 'asc' }, function (d) { return !d; }, cb);
      },
      // q comes from Subtitles.question. cb(err, {name, body}), with body null when the title is not known.
      subtitles: function (q, want, cb) {
        var handle = { abort: function () { handle.inner.abort(); } };
        var film = q.season === null;
        handle.inner = ask(TITLES + (film ? 'movie' : 'series') + '/top/search=' + encodeURIComponent(q.title) + '.json', null, function (err, found) {
          if (err) { cb(err); return; }
          var hit = Sozo.Subtitles.match(found.metas, q);
          if (!hit) { cb(null, { name: '', body: null }); return; }
          handle.inner = get('subtitles', { id: hit.id, type: film ? 'movie' : 'tv', season: q.season, episode: q.episode, want: want }, null, function (err2, body) {
            cb(err2, err2 ? null : { name: Sozo.Model.cleanText(hit.name), body: body });
          });
        });
        return handle;
      },
      media: function (provider, ref, lang, cb) {
        return get('media', { provider: provider, ref: ref, lang: lang }, { timeout: MEDIA_TIMEOUT }, function (err, data) {
          if (!err && data && data.error && !(data.videoSources && data.videoSources.length)) {
            cb({ kind: 'http', status: 503, code: null, retryAfter: null, reason: reasonText(data.error) });
            return;
          }
          cb(err, data);
        });
      }
    };
  }

  var api = { create: create, BASE: BASE, TIMEOUT: TIMEOUT, MEDIA_TIMEOUT: MEDIA_TIMEOUT, buildUrl: buildUrl, parseRetryAfter: parseRetryAfter, retryDelay: retryDelay, errorKey: errorKey, httpError: httpError, reasonText: reasonText, reasonKey: reasonKey };
  Sozo.Api = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
