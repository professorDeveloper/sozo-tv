(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  function str(v) {
    if (v === null || v === undefined) return '';
    if (typeof v === 'string') {
      var s = v.trim();
      return s === 'null' || s === 'undefined' ? '' : s;
    }
    return typeof v === 'number' && isFinite(v) ? String(v) : '';
  }

  var ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', laquo: '«', raquo: '»', mdash: '—', ndash: '–' };

  // Output goes into textContent only. This just removes markup that a source left in.
  function cleanText(v) {
    return str(v)
      .replace(/<[^<>]*>/g, ' ')
      .replace(/&(#\d+|[a-z]+);/gi, function (m, name) {
        if (name.charAt(0) === '#') {
          var code = parseInt(name.slice(1), 10);
          return code > 0 && code < 65536 ? String.fromCharCode(code) : ' ';
        }
        var r = ENTITIES[name.toLowerCase()];
        return r === undefined ? m : r;
      })
      .replace(/[ \t]+/g, ' ')
      .replace(/[ \t]*[\r\n]+\s*/g, '\n')
      .trim();
  }

  function cardUrl(card) {
    return card ? str(card.contentUrl) || str(card.slug) : '';
  }

  function cardKey(provider, url) {
    return provider + '|' + url;
  }

  function year(v) {
    var s = str(v);
    return /^\d{4}$/.test(s) && s !== '0000' ? s : '';
  }

  function rating(v) {
    var n = typeof v === 'number' ? v : parseFloat(v);
    return isFinite(n) && n > 0 ? n.toFixed(1) : '';
  }

  // The browser's reading of the host wins over the pattern's, as it decides where the request goes.
  function parseUrl(raw) {
    if (/[\\\t\r\n]/.test(raw)) return null;
    var m = /^(https?):\/\/(?:([^\/?#@]*)@)?(\[[^\]]*\]|[^\/?#:]*)(?::(\d*))?([^?#]*)/i.exec(raw);
    if (!m || !m[3]) return null;
    var host = m[3].toLowerCase();
    var userInfo = m[2];
    if (typeof root.URL === 'function') {
      try {
        var u = new root.URL(raw);
        host = u.hostname.toLowerCase();
        if (userInfo === undefined && (u.username || u.password)) userInfo = u.username;
      } catch (e) {
        return null;
      }
    }
    return { scheme: m[1].toLowerCase(), userInfo: userInfo, host: host, path: m[5] || '/' };
  }

  function isPrivateHost(host) {
    var name = host.replace(/\.+$/, '');
    if (!name || name === 'localhost' || /\.(localhost|local|internal)$/.test(name)) return true;
    if (name.charAt(0) === '[') return /^\[(::1?|f[cd]|fe[89ab]|::ffff:)/.test(name);
    // A host ending in a number or hex is read as IPv4 by browsers, as in 127.1, 2130706433, 0x7f.0.0.1 and 0177.0.0.1.
    if (!/(^|\.)(\d+|0x[0-9a-f]*)$/.test(name)) return false;
    var m = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(name);
    if (!m || /(^|\.)0\d/.test(name) || +m[1] > 255 || +m[2] > 255 || +m[3] > 255 || +m[4] > 255) return true;
    var a = +m[1];
    var b = +m[2];
    return a === 0 || a === 10 || a === 127 || (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168);
  }

  function isPublicUrl(raw) {
    var p = parseUrl(raw);
    return !!p && p.userInfo === undefined && !isPrivateHost(p.host);
  }

  function safeImage(url) {
    var s = str(url);
    if (s.indexOf('//') === 0) s = 'https:' + s;
    return /^https?:\/\/[^\s]+$/i.test(s) && isPublicUrl(s) ? s : '';
  }

  // Smaller TMDB renditions save a lot of memory on old TVs.
  function posterUrl(url) {
    return safeImage(url).replace(/(image\.tmdb\.org\/t\/p\/)(w500|w780|original)\//, '$1w342/');
  }

  function bannerUrl(url) {
    return safeImage(url).replace(/(image\.tmdb\.org\/t\/p\/)original\//, '$1w1280/');
  }

  function toggleSlash(url) {
    var s = str(url);
    if (!/^https?:\/\//i.test(s) || /[?#]/.test(s)) return null;
    return s.charAt(s.length - 1) === '/' ? s.slice(0, -1) : s + '/';
  }

  var LIST_TYPES = { latest: true, category: true, year: true, genre: true };

  function listPath(type, slug) {
    if (!Object.prototype.hasOwnProperty.call(LIST_TYPES, type)) return null;
    var sl = str(slug);
    if (type === 'latest') return 'latest';
    return sl ? type + '/' + encodeURIComponent(sl) : null;
  }

  function nameList(list) {
    var out = [];
    if (typeof list === 'string') list = list.split(',');
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
      var it = list[i];
      var name = cleanText(typeof it === 'object' && it ? (it.name || it.label || it.title) : it);
      if (name) out.push(name);
    }
    return out;
  }

  function seasonOf(ep) {
    if (!ep) return null;
    var raw = ep.season !== undefined && ep.season !== null ? ep.season : ep.seasonNumber;
    var n = parseInt(raw, 10);
    return isFinite(n) ? n : null;
  }

  // Specials after the last season, and what has no season after everything.
  function seasonRank(season) {
    if (season === null) return 1e9;
    return season === 0 ? 1e9 - 1 : season;
  }

  // Keeps server order inside a season. A missing season joins a single unnamed group.
  function groupSeasons(episodes) {
    var groups = [];
    var map = {};
    var list = Array.isArray(episodes) ? episodes : [];
    for (var i = 0; i < list.length; i++) {
      var s = seasonOf(list[i]);
      var key = s === null ? 'none' : 's' + s;
      if (!map[key]) {
        map[key] = { season: s, episodes: [] };
        groups.push(map[key]);
      }
      map[key].episodes.push(list[i]);
    }
    groups.sort(function (a, b) { return seasonRank(a.season) - seasonRank(b.season); });
    return groups;
  }

  // Every episode, season after season: the order they are watched in.
  function inOrder(episodes) {
    return groupSeasons(episodes).reduce(function (all, g) { return all.concat(g.episodes); }, []);
  }

  function episodeNumber(ep) {
    return ep ? str(ep.episode) : '';
  }

  function isFilmEnvelope(resp) {
    return !!resp && resp.isSerial !== true && Array.isArray(resp.videoSources) && resp.videoSources.length > 0;
  }

  function hasMore(page, totalPages) {
    var p = parseInt(page, 10) || 1;
    var t = parseInt(totalPages, 10) || 1;
    return p < t;
  }

  function mergeCards(existing, incoming) {
    var seen = {};
    var out = existing.slice();
    var i;
    for (i = 0; i < out.length; i++) seen['$' + cardUrl(out[i])] = true;
    for (i = 0; i < incoming.length; i++) {
      var k = '$' + cardUrl(incoming[i]);
      if (!seen[k]) { seen[k] = true; out.push(incoming[i]); }
    }
    return out;
  }

  function sameEpisode(ep, saved) {
    if (!ep || !saved) return false;
    if (saved.mediaRef && ep.mediaRef) return ep.mediaRef === saved.mediaRef;
    return str(ep.episode) === str(saved.episode) && seasonOf(ep) === seasonOf(saved);
  }

  // The number and place the phone files each episode under. Two seasons that both start at 1 are counted
  // on in season order, as in EpisodeSeasons.number there: the account's key has no season in it.
  function episodePlaces(episodes) {
    var list = Array.isArray(episodes) ? episodes : [];
    var numbers = list.map(function (e) {
      var n = Number(str(e && e.episode) || NaN);
      return isFinite(n) ? n : null;
    });
    var seasons = {};
    var used = {};
    var collide = false;
    for (var i = 0; i < list.length; i++) {
      var s = seasonOf(list[i]);
      if (s !== null) seasons[s] = true;
      if (used['$' + numbers[i]]) collide = true;
      used['$' + numbers[i]] = true;
    }
    if (Object.keys(seasons).length < 2) {
      return numbers.map(function (n, at) { return { number: n, index: at }; });
    }
    var order = list.map(function (e, at) { return at; }).sort(function (a, b) {
      return seasonRank(seasonOf(list[a])) - seasonRank(seasonOf(list[b])) || (numbers[a] || 0) - (numbers[b] || 0) || a - b;
    });
    var out = [];
    order.forEach(function (at, place) { out[at] = { number: collide ? place + 1 : numbers[at], index: place }; });
    return out;
  }

  // Labels that say no more than the number does, as "Episode 5", "5-qism" and "12".
  var ONLY_NUMBER = /^(?:(?:episode|ep|e|qism|seriya|серия|эпизод|выпуск|bölüm|folge|episodio)?[\s.:#№-]*\d+[\s.:-]*(?:qism|seriya|серия|эпизод|выпуск|bölüm|folge)?)?$/;
  var LABEL_SEASON = /\bs\s*(\d{1,2})\s*[.\-_ ]?\s*e\s*\d{1,3}\b|(?:^|[^a-zа-яё])(?:season|сезона?|fasl|mavsum)\s*[:.\-]?\s*(\d{1,2})(?!\d)|(?:^|\D)(\d{1,2})\s*-?\s*(?:fasl|mavsum|сезон)/i;

  function telling(label) {
    var s = str(label).toLowerCase();
    return s && !ONLY_NUMBER.test(s) ? s : '';
  }

  function labelSeason(label) {
    var m = LABEL_SEASON.exec(str(label));
    return m ? parseInt(m[1] || m[2] || m[3], 10) : null;
  }

  function labelsAgree(a, b) {
    var x = telling(a);
    var y = telling(b);
    if (!x || !y || x === y) return true;
    var season = labelSeason(a);
    return season !== null && season === labelSeason(b);
  }

  // Where in episodes the saved one is, or -1. An entry of this TV names its video. One from another device
  // has a number, a label and a place in that device's list, and two seasons can share a number.
  function findEpisode(episodes, saved) {
    var list = Array.isArray(episodes) ? episodes : [];
    var i;
    if (!saved) return -1;
    if (saved.mediaRef || saved.index === undefined) {
      for (i = 0; i < list.length; i++) if (sameEpisode(list[i], saved)) return i;
      if (saved.index === undefined) return -1;
    }
    var number = saved.number === undefined ? saved.episode : saved.number;
    var places = episodePlaces(list);
    var numbered = [];
    var named = [];
    var wanted = telling(saved.label);
    for (i = 0; i < list.length; i++) {
      var fits = labelsAgree(list[i].label, saved.label);
      if (places[i].index === saved.index && fits && (places[i].number === number || Number(str(list[i].episode)) === number)) return i;
      if (places[i].number === number) numbered.push(i);
      if (wanted && telling(list[i].label) === wanted) named.push(i);
    }
    for (i = 0; i < numbered.length; i++) if (labelsAgree(list[numbered[i]].label, saved.label)) return numbered[i];
    if (named.length === 1) return named[0];
    // Renamed since, unless the names say these are two seasons.
    var season = labelSeason(saved.label);
    for (i = 0; i < numbered.length; i++) {
      var its = labelSeason(list[numbered[i]].label);
      if (its === null) its = seasonOf(list[numbered[i]]);
      if (season === null || its === null || season === its) return numbered[i];
    }
    return -1;
  }

  // What Play should do for a series, given a saved progress entry.
  // incomplete: later pages are still to come, so a saved episode that is missing, or a finished one
  // with nothing after it yet, is an open question. The answer is {pending: true}.
  function resumeTarget(episodes, entry, incomplete) {
    var list = inOrder(episodes);
    if (!list.length) return null;
    if (entry && entry.episode) {
      var i = findEpisode(list, entry.episode);
      if (i >= 0) {
        if (entry.finished) {
          if (i + 1 < list.length) return { episode: list[i + 1], index: i + 1, position: 0, resume: true };
          if (incomplete) return { pending: true, episode: null, position: 0, resume: false };
          return { episode: list[0], index: 0, position: 0, resume: false };
        }
        return { episode: list[i], index: i, position: entry.position || 0, resume: (entry.position || 0) > 0 || !!entry.upNext };
      }
      if (incomplete) return { pending: true, episode: null, position: 0, resume: false };
    }
    return { episode: list[0], index: 0, position: 0, resume: false };
  }

  function seriesDone(episodes, entry) {
    var list = inOrder(episodes);
    return !!entry && !!entry.finished && list.length > 0 && findEpisode(list, entry.episode) === list.length - 1;
  }

  function clock(seconds) {
    var s = Math.max(0, Math.floor(Number(seconds) || 0));
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var r = s % 60;
    var mm = h > 0 && m < 10 ? '0' + m : String(m);
    return (h > 0 ? h + ':' : '') + mm + ':' + (r < 10 ? '0' + r : r);
  }

  function progressRatio(position, duration) {
    var p = Number(position) || 0;
    var d = Number(duration) || 0;
    return d > 0 ? Math.max(0, Math.min(1, p / d)) : 0;
  }

  // A clock behind the time it was loaded at has been set since, so it proves nothing.
  function isStale(loadedAt, now) { return now - loadedAt > 60 * 60 * 1000 || now < loadedAt; }

  var api = {
    str: str, cleanText: cleanText, cardUrl: cardUrl, cardKey: cardKey, year: year, rating: rating,
    parseUrl: parseUrl, isPrivateHost: isPrivateHost, isPublicUrl: isPublicUrl,
    safeImage: safeImage, posterUrl: posterUrl, bannerUrl: bannerUrl, toggleSlash: toggleSlash,
    listPath: listPath, nameList: nameList, seasonOf: seasonOf, groupSeasons: groupSeasons, inOrder: inOrder,
    episodeNumber: episodeNumber, isFilmEnvelope: isFilmEnvelope, hasMore: hasMore, mergeCards: mergeCards,
    sameEpisode: sameEpisode, episodePlaces: episodePlaces, findEpisode: findEpisode, resumeTarget: resumeTarget, seriesDone: seriesDone, clock: clock, progressRatio: progressRatio, isStale: isStale
  };
  Sozo.Model = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
