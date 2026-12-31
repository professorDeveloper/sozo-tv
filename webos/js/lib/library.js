(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // The account's own caps.
  var MAX_ROWS = 100;
  var MAX_LIST = 200;
  // Clocks this close count as the same.
  var CLOCK_SLACK = 60000;
  var CREDITS = 100000;
  var CREDITS_FROM = 600000;

  function bare(url) { return String(url || '').replace(/\/+$/, ''); }

  function titleKey(provider, url) { return provider + '|' + bare(url); }

  function num(v) {
    var n = v === null || v === undefined || v === '' ? NaN : Number(v);
    return isFinite(n) ? n : null;
  }

  // The server's buildHistoryKey. A different key here would make a second row for the same episode.
  function keyOf(row) {
    var episode = row.number === null ? row.index : row.number;
    var head = row.provider + '|' + row.url;
    return row.isSerial && episode !== null ? head + '|e' + episode : head;
  }

  // What this TV can show and open. Anything else stays on the account, unseen and untouched.
  function usable(provider, url, title) {
    if (typeof provider !== 'string' || typeof url !== 'string' || !url || url.indexOf('\u0001') >= 0) return false;
    if (Sozo.Providers && !Sozo.Providers.byId(provider)) return false;
    return !(Sozo.Filter && (Sozo.Filter.isAdultText(title) || Sozo.Filter.isAdultText(url)));
  }

  function fromWire(r, old) {
    var url = String(r.contentUrl || '');
    if ((r.contentId && r.contentId !== url) || (r.extra && r.extra.mediaType) || !usable(r.provider, url, r.title)) return null;
    var provider = Sozo.Providers && Sozo.Providers.byId(r.provider);
    if (provider && provider.kind === 'live') return null;
    var row = {
      provider: r.provider, url: url, title: String(r.title || ''), thumbnail: String(r.thumbnail || ''), isSerial: r.isSerial === true,
      number: num(r.episodeNumber), index: num(r.episodeIndex), label: String(r.episodeLabel || ''),
      positionMs: num(r.positionMs) || 0, durationMs: num(r.durationMs) || 0, at: Date.parse(r.watchedAt) || 0,
      finale: !!(r.extra && r.extra.finale)
    };
    // What only this TV knows of the same episode, or of the same title.
    ['ref', 'season', 'year'].forEach(function (k) { if (old && old[k] !== undefined) row[k] = old[k]; });
    return row;
  }

  function toWire(row) {
    return {
      provider: row.provider, contentUrl: row.url, title: row.title, thumbnail: row.thumbnail || null, isSerial: row.isSerial,
      episodeIndex: row.index, episodeNumber: row.number, episodeLabel: row.label || null,
      positionMs: row.positionMs, durationMs: row.durationMs, extra: row.finale ? { finale: true } : null,
      watchedAt: new Date(row.at).toISOString()
    };
  }

  // One profile's history and list, as kept on this TV: what the account last said, with what this TV has
  // changed since laid over it. It answers the same calls as the TV's own lists in Sozo.Store.
  // options: blob (the saved form or null), save(blob), now, edited(quiet) after a change the viewer made,
  // quiet for a place in a film that is still playing
  function create(o) {
    var clock = o.now || function () { return Date.now(); };
    var b = o.blob && typeof o.blob === 'object' ? o.blob : {};
    // rows by key; unsent rows by key; removed keys with the time; list as on the account; edits to it, oldest first
    var s = { rows: b.rows || {}, unsent: b.unsent || {}, gone: b.gone || {}, list: b.list || [], edits: b.edits || [], hidden: b.hidden || 0, skew: b.skew || 0 };
    var sending = null;
    // Free places in the account's list.
    var room = MAX_LIST;

    function save() { o.save(s); }

    function edited(quiet) {
      save();
      if (o.edited) o.edited(!!quiet);
    }

    function now() { return Math.round(clock() + s.skew); }

    /* History */

    function newestOf(provider, url) {
      var key = titleKey(provider, url);
      var best = null;
      Object.keys(s.rows).forEach(function (k) {
        var r = s.rows[k];
        if (titleKey(r.provider, r.url) === key && (!best || r.at > best.at)) best = r;
      });
      return best;
    }

    // The phone's rule on top of this TV's: of a series, only the credits are left.
    function isOver(row) {
      var left = row.durationMs - row.positionMs;
      return Sozo.Store.isFinished(row.positionMs / 1000, row.durationMs / 1000) ||
        (row.isSerial && row.durationMs >= CREDITS_FROM && left <= CREDITS);
    }

    function entryOf(row) {
      var finished = isOver(row);
      var e = {
        provider: row.provider, url: row.url, title: row.title, thumbnail: row.thumbnail, year: row.year || '', isSerial: row.isSerial,
        position: finished ? 0 : row.positionMs / 1000, duration: row.durationMs / 1000, finished: finished, updatedAt: row.at
      };
      if (row.finale) e.finale = true;
      // Another device ended the episode before this one and filed this one as the next to watch.
      if (row.isSerial && !row.positionMs && !row.durationMs) e.upNext = true;
      if (row.isSerial || row.ref) {
        e.episode = { mediaRef: row.ref || '', season: row.season === undefined ? null : row.season, episode: row.number, number: row.number, index: row.index, label: row.label };
      }
      return e;
    }

    function trim() {
      var keys = Object.keys(s.rows).filter(function (k) { return !s.unsent[k]; });
      var over = Object.keys(s.rows).length - MAX_ROWS;
      if (over <= 0) return;
      keys.sort(function (x, y) { return s.rows[x].at - s.rows[y].at; });
      keys.slice(0, over).forEach(function (k) { delete s.rows[k]; });
    }

    function put(row) {
      var key = keyOf(row);
      s.rows[key] = row;
      s.unsent[key] = 1;
      delete s.gone[key];
      trim();
    }

    // place: {number, index} from Model.episodePlaces
    function saveProgress(p) {
      if (!p || !p.provider || !p.url) return false;
      var known = Sozo.Providers && Sozo.Providers.byId(p.provider);
      if (known && known.kind === 'live') return false;
      var position = Number(p.position) || 0;
      var duration = Number(p.duration) || 0;
      var finished = Sozo.Store.isFinished(position, duration);
      var last = newestOf(p.provider, p.url);
      var ep = p.episode;
      var place = p.place || { number: ep ? num(ep.episode) : null, index: null };
      var row = {
        provider: p.provider, url: last ? last.url : p.url, title: p.title || '', thumbnail: p.thumbnail || '', isSerial: !!p.isSerial,
        number: place.number, index: place.index, label: ep && ep.label ? String(ep.label) : '',
        positionMs: Math.round((finished ? duration : position) * 1000), durationMs: Math.round(duration * 1000),
        at: Math.max(now(), last ? last.at + 1 : 0), finale: false
      };
      if (ep && ep.mediaRef) row.ref = ep.mediaRef;
      if (ep) row.season = Sozo.Model.seasonOf(ep);
      if (p.year) row.year = p.year;
      var old = s.rows[keyOf(row)];
      if (!finished && position < Sozo.Store.MIN_POSITION && !old) return false;
      if (finished && old && old.finale) row.finale = true;
      dropLoose(row);
      put(row);
      edited(true);
      return true;
    }

    // The last episode is over, so nothing of the series is left to continue. The phone marks it the same way.
    function finishSeries(provider, url) {
      var row = newestOf(provider, url);
      if (!row || row.finale) return;
      if (row.loose) { dropLoose(row); save(); return; }
      row.finale = true;
      row.at++;
      put(row);
      edited();
    }

    function dropLoose(row) {
      Object.keys(s.rows).forEach(function (k) {
        var r = s.rows[k];
        if (r.loose && titleKey(r.provider, r.url) === titleKey(row.provider, row.url)) { delete s.rows[k]; delete s.unsent[k]; }
      });
    }

    function continueList() {
      var newest = {};
      Object.keys(s.rows).forEach(function (k) {
        var r = s.rows[k];
        var key = '$' + titleKey(r.provider, r.url);
        if (!newest[key] || r.at > newest[key].at) newest[key] = r;
      });
      return Object.keys(newest).map(function (k) { return entryOf(newest[k]); })
        .filter(function (e) { return !e.finished || (e.isSerial && !e.finale); })
        .sort(function (x, y) { return y.updatedAt - x.updatedAt; });
    }

    // Leaves the account too, on every device.
    function clearHistory() {
      Object.keys(s.rows).forEach(function (k) {
        if (!s.rows[k].loose) s.gone[k] = Math.max(now(), s.rows[k].at);
      });
      s.rows = {};
      s.unsent = {};
      edited();
    }

    // What a sync sends: rows and removals the account has not confirmed.
    function outgoing() {
      var out = { items: [], sent: {}, removed: {} };
      Object.keys(s.unsent).forEach(function (k) {
        var row = s.rows[k];
        if (!row || row.loose) return;
        out.items.push(toWire(row));
        out.sent[k] = row.at;
      });
      Object.keys(s.gone).forEach(function (k) {
        var at = new Date(s.gone[k]).toISOString();
        out.items.push({ provider: '', key: k, deletedAt: at, watchedAt: at });
        out.removed[k] = s.gone[k];
      });
      return out;
    }

    // Anything written while the request was on its way has a later time, and stays unsent.
    function accepted(out) {
      Object.keys(out.sent).forEach(function (k) { if (s.rows[k] && s.rows[k].at === out.sent[k]) delete s.unsent[k]; });
      Object.keys(out.removed).forEach(function (k) { if (s.gone[k] === out.removed[k]) delete s.gone[k]; });
      save();
    }

    // whole: items is everything the account has, so what it does not name is gone from it.
    function mergeHistory(items, whole) {
      var before = shape();
      var seen = {};
      (Array.isArray(items) ? items : []).forEach(function (r) {
        if (!r) return;
        if (r.deletedAt) {
          var was = s.rows[r.key];
          if (was && !(s.unsent[r.key] && was.at > Date.parse(r.deletedAt))) { delete s.rows[r.key]; delete s.unsent[r.key]; }
          return;
        }
        var row = fromWire(r, s.rows[r.key]);
        if (!row || keyOf(row) !== r.key) return;
        seen[r.key] = true;
        if (s.gone[r.key] >= row.at) return;
        var mine = s.rows[r.key];
        if (mine && mine.at >= row.at) return;
        s.rows[r.key] = row;
        delete s.unsent[r.key];
      });
      if (whole) {
        Object.keys(s.rows).forEach(function (k) { if (!seen[k] && !s.unsent[k] && !s.rows[k].loose) delete s.rows[k]; });
      }
      trim();
      save();
      return shape() !== before;
    }

    // A TV set by hand is often hours off, and the newest time wins on the account. The server's clock
    // decides, also for what was written before it was known.
    function learnTime(serverMs) {
      var diff = serverMs - clock();
      if (!isFinite(diff)) return;
      var skew = Math.abs(diff) < CLOCK_SLACK ? 0 : diff;
      if (Math.abs(skew - s.skew) < CLOCK_SLACK) return;
      var by = skew - s.skew;
      Object.keys(s.unsent).forEach(function (k) { if (s.rows[k]) s.rows[k].at = Math.round(s.rows[k].at + by); });
      Object.keys(s.gone).forEach(function (k) { s.gone[k] = Math.round(s.gone[k] + by); });
      s.skew = skew;
      save();
    }

    /* My List */

    function holds(list, item) {
      for (var i = 0; i < list.length; i++) {
        if (titleKey(list[i].provider, list[i].url) === titleKey(item.provider, item.url)) return i;
      }
      return -1;
    }

    function applied(list, edit) {
      var at = holds(list, edit.item);
      if (edit.add) return at >= 0 ? list : [edit.item].concat(list).slice(0, MAX_LIST);
      return at < 0 ? list : list.filter(function (x, i) { return i !== at; });
    }

    function myList() { return s.edits.reduce(applied, s.list); }

    // An edit that undoes one still waiting cancels it. One already on its way has to be followed by its opposite.
    function record(edit) {
      s.edits = s.edits.filter(function (e) { return e === sending || holds([e.item], edit.item) < 0; });
      var list = myList();
      if ((holds(list, edit.item) >= 0) !== edit.add) s.edits.push(edit);
    }

    function toggleMyList(card) {
      var item = { provider: card.provider, url: card.url, title: card.title || '', thumbnail: card.thumbnail || '', year: card.year || '' };
      var list = myList();
      var at = holds(list, item);
      record({ add: at < 0, item: at < 0 ? item : list[at] });
      edited();
      return at < 0;
    }

    function clearMyList() {
      myList().forEach(function (item) { record({ add: false, item: item }); });
      edited();
    }

    function nextEdit() {
      // What a guest had kept waits while the account's list is full: adding it would push the oldest title off.
      for (var i = 0; i < s.edits.length; i++) if (room > 0 || !s.edits[i].guest) { sending = s.edits[i]; return sending; }
      return null;
    }

    // The edit did not get through and waits for another try.
    function release() { sending = null; }

    function editDone(edit, taken) {
      sending = null;
      var at = s.edits.indexOf(edit);
      if (at >= 0) s.edits.splice(at, 1);
      if (taken) {
        s.list = applied(s.list, edit);
        room += edit.add ? -1 : 1;
      }
      save();
    }

    function mergeList(items) {
      var before = JSON.stringify(myList());
      var all = Array.isArray(items) ? items : [];
      var years = {};
      s.list.forEach(function (x) { years['$' + titleKey(x.provider, x.url)] = x.year; });
      s.list = [];
      all.forEach(function (r) {
        if (!r || !usable(r.provider, r.contentUrl, r.title)) return;
        s.list.push({ provider: r.provider, url: r.contentUrl, title: String(r.title || ''), thumbnail: String(r.thumbnail || ''), year: years['$' + titleKey(r.provider, r.contentUrl)] || '' });
      });
      s.hidden = all.length - s.list.length;
      room = MAX_LIST - all.length;
      s.edits = s.edits.filter(function (e) { return (holds(s.list, e.item) >= 0) !== e.add; });
      save();
      return JSON.stringify(myList()) !== before;
    }

    /* What a guest left on this TV joins the first account opened on it */

    function adopt(history, list) {
      history.forEach(function (e) {
        var ep = e.episode || {};
        var season = ep.season === undefined ? null : ep.season;
        var number = ep.number === undefined ? num(ep.episode) : ep.number;
        var row = {
          provider: e.provider, url: e.url, title: e.title || '', thumbnail: e.thumbnail || '', isSerial: !!e.isSerial,
          number: number, index: ep.index === undefined ? null : ep.index, label: ep.label || '',
          positionMs: Math.round((e.finished ? e.duration : e.position) * 1000) || 0, durationMs: Math.round(e.duration * 1000) || 0,
          at: Math.round((e.updatedAt || 0) + s.skew), finale: false
        };
        if (ep.mediaRef) row.ref = ep.mediaRef;
        if (e.episode) row.season = season;
        if (e.year) row.year = e.year;
        // Saved before this TV noted the number the phone counts by. In a later season it would name another
        // episode there, so the row stays here until the series is watched again.
        if (row.isSerial && ep.number === undefined && season > 1) {
          row.loose = true;
          s.rows[titleKey(row.provider, row.url) + '|loose'] = row;
          return;
        }
        var old = s.rows[keyOf(row)];
        if (!old || old.at < row.at) put(row);
      });
      list.slice().reverse().forEach(function (item) { record({ add: true, item: item, guest: true }); });
      save();
    }

    function shape() {
      return JSON.stringify(continueList());
    }

    return {
      myList: myList,
      inMyList: function (provider, url) { return holds(myList(), { provider: provider, url: url }) >= 0; },
      toggleMyList: toggleMyList, clearMyList: clearMyList,
      // Titles of the account's list whose source does not run on this TV.
      hiddenInList: function () { return s.hidden; },
      continueList: continueList,
      progress: function (provider, url) {
        var row = newestOf(provider, url);
        return row ? entryOf(row) : null;
      },
      saveProgress: saveProgress, finishSeries: finishSeries, clearHistory: clearHistory,
      outgoing: outgoing, accepted: accepted, mergeHistory: mergeHistory, learnTime: learnTime,
      nextEdit: nextEdit, release: release, editDone: editDone, mergeList: mergeList, adopt: adopt,
      unsent: function () {
        return outgoing().items.length + s.edits.length;
      }
    };
  }

  var api = { create: create, keyOf: keyOf, titleKey: titleKey, MAX_ROWS: MAX_ROWS, MAX_LIST: MAX_LIST };
  Sozo.Library = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
