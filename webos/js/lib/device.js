(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // Runs the source scripts the API serves to phones, each in a Worker of its own. The Worker is the
  // sandbox: a script has no page, no storage and no Luna bridge there. What it asks for comes back here
  // as a message and leaves the TV through the service (service/proxy.js, /f), as CORS stops the app.

  var CALL_TIMEOUT = 45000;
  var LOAD_TIMEOUT = 20000;
  var PROBE_TIMEOUT = 4000;
  var KNOWN_WAIT = 6000;
  var MAX_WORKERS = 2;

  // Newest first. The API's runtime needs 2020, its film resolvers 2018, its catalogue scripts only ES5.
  var LEVELS = [
    { level: 2020, code: 'var a = null; var b = a?.c ?? 1;' },
    { level: 2018, code: 'async function f() { await 0; } var r = /./s; var o = { ...{} };' },
    { level: 5, code: 'if (typeof Promise !== "function" || typeof URL !== "function") throw 0;' }
  ];

  // Runs inside the Worker, from its own source text, so it uses nothing from this file.
  function boot(scope) {
    var waiting = {};
    var seq = 0;
    // Some of these sit on the scope's prototypes, where a script could still reach them.
    ['XMLHttpRequest', 'fetch', 'WebSocket', 'WebSocketStream', 'WebTransport', 'EventSource', 'importScripts', 'Worker', 'indexedDB', 'caches', 'BroadcastChannel'].forEach(function (name) {
      for (var o = scope; o; o = Object.getPrototypeOf(o)) {
        if (o !== scope && !Object.prototype.hasOwnProperty.call(o, name)) continue;
        try { Object.defineProperty(o, name, { value: undefined, writable: true, configurable: false }); } catch (e) { o[name] = undefined; }
      }
    });
    scope.dartFetch = function (req) {
      return new Promise(function (resolve) {
        seq++;
        waiting[seq] = resolve;
        scope.postMessage({ ask: seq, req: JSON.stringify(req || {}) });
      });
    };
    // As the phone's bridge does: JSON arrives decoded, and a request that got no answer has status 0.
    function answer(text) {
      var r = null;
      try { r = JSON.parse(text); } catch (e) { r = null; }
      if (!r || !r.status) return { status: 0, data: null, headers: {} };
      if (/application\/json/i.test((r.headers || {})['content-type'] || '')) {
        try { r.data = JSON.parse(r.data); } catch (e2) { r.data = String(r.data); }
      }
      return r;
    }
    scope.onmessage = function (event) {
      var m = event.data;
      if (m.answer) {
        var resolve = waiting[m.answer];
        delete waiting[m.answer];
        if (resolve) resolve(answer(m.text));
        return;
      }
      Promise.resolve().then(function () {
        var p = scope.__sozoProvider;
        if (!p || typeof p[m.fn] !== 'function') throw new Error('');
        return p[m.fn].apply(p, m.args);
      }).then(function (value) {
        scope.postMessage({ done: m.call, value: JSON.stringify(value === undefined ? null : value) });
      }).then(null, function (e) {
        scope.postMessage({ done: m.call, error: String((e && e.message) || (typeof e === 'string' ? e : '')) });
      });
    };
  }

  // The runtime's names are global, as on the phone; the script gets a scope of its own on top.
  function compose(runtime, code) {
    return '(' + boot + ')(self);\n' + runtime + '\n;(function () {\n' + code +
      '\nif (typeof Provider !== "undefined") self.__sozoProvider = Provider;\n})();\nself.postMessage({ ready: 1 });\n';
  }

  function scriptPath(ext) {
    var url = ext && (ext.url || '/extractors/' + ext.name);
    return typeof url === 'string' && /^\/extractors\/[a-z0-9-]+$/.test(url) ? url : null;
  }

  // options: {relay, onChange, base, Worker, Blob, URL, xhr, setTimeout, clearTimeout}. relay is Sozo.Relabel's.
  function create(options) {
    var o = options || {};
    var relay = o.relay;
    var base = o.base || Sozo.Api.BASE;
    var WorkerCtor = o.Worker || root.Worker;
    var BlobCtor = o.Blob || root.Blob;
    var urls = o.URL || root.URL;
    var newXhr = o.xhr || function () { return new root.XMLHttpRequest(); };
    var setT = o.setTimeout || function (f, t) { return setTimeout(f, t); };
    var clearT = o.clearTimeout || function (id) { clearTimeout(id); };
    var onChange = o.onChange || function () {};

    var known = false;
    var knownWaiters = [];
    var level = 0;
    var probed = false;
    var probeWaiters = [];
    var offered = {};
    var texts = {};
    var workers = [];
    var calls = 0;

    function spawn(code) {
      var url = urls.createObjectURL(new BlobCtor([code], { type: 'application/javascript' }));
      var w = new WorkerCtor(url);
      w._sozoUrl = url;
      return w;
    }

    function kill(w) {
      w.onmessage = null;
      w.onerror = null;
      try { w.terminate(); } catch (e) { return; }
      try { urls.revokeObjectURL(w._sozoUrl); } catch (e2) { return; }
    }

    // The engine is asked, not its version number: a level counts once a Worker has run that syntax.
    function probe(cb) {
      if (probed) { cb(level); return; }
      probeWaiters.push(cb);
      if (probeWaiters.length > 1) return;
      function settle(found) {
        probed = true;
        level = found;
        var list = probeWaiters;
        probeWaiters = [];
        list.forEach(function (f) { f(level); });
      }
      function attempt(i) {
        if (i >= LEVELS.length || typeof WorkerCtor !== 'function' || !BlobCtor || !urls || !urls.createObjectURL) { settle(0); return; }
        var w = null;
        var timer = null;
        function next(ok) {
          if (timer === null) return;
          clearT(timer);
          timer = null;
          if (w) kill(w);
          if (ok) settle(LEVELS[i].level); else attempt(i + 1);
        }
        timer = setT(function () { next(false); }, PROBE_TIMEOUT);
        try {
          w = spawn(LEVELS[i].code + '\nself.postMessage(1);');
          w.onmessage = function () { next(true); };
          w.onerror = function (e) { if (e && e.preventDefault) e.preventDefault(); next(false); };
        } catch (e) {
          next(false);
        }
      }
      attempt(0);
    }

    function getText(path, version, cb) {
      var key = path + '@' + version;
      if (texts[key]) { cb(null, texts[key]); return; }
      var x = newXhr();
      x.onload = function () {
        if (x.status < 200 || x.status >= 300 || !x.responseText) { cb({ kind: 'http', status: x.status, code: null, retryAfter: null }); return; }
        texts[key] = x.responseText;
        cb(null, x.responseText);
      };
      x.onerror = function () { cb({ kind: 'network' }); };
      x.ontimeout = function () { cb({ kind: 'timeout' }); };
      x.open('GET', base + path, true);
      x.timeout = LOAD_TIMEOUT;
      x.send();
    }

    function relayRequest(host, m) {
      host.asked++;
      var x = newXhr();
      host.open.push(x);
      function reply(text) {
        host.open = host.open.filter(function (other) { return other !== x; });
        if (!host.dead) host.worker.postMessage({ answer: m.ask, text: text });
      }
      x.onload = function () {
        var text = x.status === 200 ? x.responseText : '';
        if (/^\{"status":[1-9]/.test(text)) host.answered++;
        reply(text);
      };
      x.onerror = function () { reply(''); };
      try {
        x.open('POST', relay.fetchUrl(), true);
        x.send(m.req);
      } catch (e) {
        reply('');
      }
    }

    function drop(host, err) {
      if (host.dead) return;
      host.dead = true;
      host.error = err;
      if (host.worker) kill(host.worker);
      host.open.splice(0).forEach(function (x) { x.onload = x.onerror = null; x.abort(); });
      workers = workers.filter(function (h) { return h !== host; });
      var pending = host.pending;
      host.pending = {};
      Object.keys(pending).forEach(function (id) { pending[id](err); });
    }

    // The Worker for one script, started on first use. Only the last few stay, as a TV has little memory.
    function hostFor(ext) {
      var key = ext.name + '@' + ext.version;
      for (var i = 0; i < workers.length; i++) {
        if (workers[i].key !== key) continue;
        workers.push(workers.splice(i, 1)[0]);
        return workers[workers.length - 1];
      }
      var host = { key: key, worker: null, ready: false, dead: false, queue: [], pending: {}, open: [], asked: 0, answered: 0 };
      workers.push(host);
      while (workers.length > MAX_WORKERS) {
        var idle = workers.filter(function (h) { return h !== host && !Object.keys(h.pending).length; })[0];
        if (!idle) break;
        drop(idle, { kind: 'aborted' });
      }
      function run(runtime, code) {
        if (host.dead) return;
        try { host.worker = spawn(compose(runtime, code)); } catch (e) { drop(host, { kind: 'device', reason: '' }); return; }
        host.worker.onerror = function (e) {
          if (e && e.preventDefault) e.preventDefault();
          if (!host.ready) drop(host, { kind: 'device', reason: '' });
        };
        host.worker.onmessage = function (event) {
          var m = event.data;
          if (m.ready) {
            host.ready = true;
            host.queue.forEach(function (msg) { host.worker.postMessage(msg); });
            host.queue = [];
          } else if (m.ask) {
            relayRequest(host, m);
          } else if (m.done && host.pending[m.done]) {
            host.pending[m.done](m.error === undefined ? null : { kind: 'device', reason: Sozo.Api.reasonText(m.error) }, m.value);
          }
        };
      }
      var path = scriptPath(ext);
      if (!path) { setT(function () { drop(host, { kind: 'device', reason: '' }); }, 0); return host; }
      getText(path, ext.version, function (err, code) {
        if (err) { drop(host, err); return; }
        if (level < 2020) { run('', code); return; }
        getText('/extractors/runtime', '', function (err2, runtime) { if (err2) drop(host, err2); else run(runtime, code); });
      });
      return host;
    }

    // cb(err, value) once, never after abort(). err.reason is the script's own sentence, when it gave one.
    function call(ext, fn, args, cb) {
      var id = ++calls;
      var host = hostFor(ext);
      var asked = host.asked;
      var answered = host.answered;
      var timer = null;
      function finish(err, text) {
        if (timer === null) return;
        clearT(timer);
        timer = null;
        delete host.pending[id];
        if (err) {
          // With no answer from any site, "not on this source" would be the script's guess, not a fact.
          var cutOff = err.kind === 'device' && host.asked > asked && host.answered === answered;
          cb(cutOff ? { kind: 'network' } : err);
          return;
        }
        var value = null;
        try { value = JSON.parse(text); } catch (e) { value = null; }
        if (!value || typeof value !== 'object') cb({ kind: 'badData' }); else cb(null, value);
      }
      timer = setT(function () {
        finish({ kind: 'timeout' });
        // A script that hangs may never recover, so the next call starts a fresh one.
        drop(host, { kind: 'timeout' });
      }, CALL_TIMEOUT);
      host.pending[id] = finish;
      var msg = { call: id, fn: fn, args: args };
      if (host.dead) setT(function () { finish(host.error); }, 0);
      else if (host.ready) host.worker.postMessage(msg); else host.queue.push(msg);
      return {
        abort: function () {
          if (timer !== null) clearT(timer);
          timer = null;
          delete host.pending[id];
          host.queue = host.queue.filter(function (m) { return m.call !== id; });
          // Six connections to the relay is the engine's limit, so requests left behind would hold up the next screen.
          if (host.open.length && !Object.keys(host.pending).length) drop(host, { kind: 'aborted' });
        }
      };
    }

    function settleKnown() {
      if (known) return;
      known = true;
      var list = knownWaiters;
      knownWaiters = [];
      list.forEach(function (f) { f(); });
    }

    function relayChanged() {
      if (!known && (relay.pending() || !probed)) return;
      settleKnown();
      onChange();
    }

    // Off a TV there is no relay, so nothing can run and nothing is worth waiting for.
    function start() {
      if (!relay.started()) { settleKnown(); return; }
      probe(relayChanged);
      setT(settleKnown, KNOWN_WAIT);
    }

    function able(needs) {
      return !!relay && relay.ready() && level >= needs;
    }

    function scriptFor(providerId) {
      var p = Sozo.Providers.byId(providerId);
      return p && p.device && offered[providerId] && able(p.device) ? offered[providerId] : null;
    }

    // Device first, the API second. Of two failures the script's own reason tells the viewer more.
    function first(providerId, fn, args, isEmpty, onServer, cb) {
      var ext = scriptFor(providerId);
      if (!ext) return onServer(cb);
      var handle = { inner: null, abort: function () { if (handle.inner) handle.inner.abort(); } };
      handle.inner = call(ext, fn, args, function (err, data) {
        if (!err && !isEmpty(data)) { cb(null, data); return; }
        var own = err || null;
        handle.inner = onServer(function (err2, data2) {
          if (!err2 && !isEmpty(data2)) { cb(null, data2); return; }
          if (own && (own.reason || !err2)) cb(own);
          else if (!own) cb(null, data);
          else cb(err2);
        });
      });
      return handle;
    }

    function noItems(d) { return !d || !Array.isArray(d.items) || !d.items.length; }
    function noVideo(d) { return !d || !(d.videoUrl || (Array.isArray(d.videoSources) && d.videoSources.length)); }

    // The same calls as Sozo.Api. Only sources marked `device` in Sozo.Providers run here, and
    // `catalogue` says whether their lists come from the script too or just the video.
    function wrap(api) {
      function catalogue(id) {
        var p = Sozo.Providers.byId(id);
        return !!p && p.catalogue === true;
      }
      var out = {};
      for (var k in api) if (Object.prototype.hasOwnProperty.call(api, k)) out[k] = api[k];
      out.home = function (id, cb) {
        if (!catalogue(id)) return api.home(id, cb);
        return first(id, 'getHome', [], function (d) { return !d || !Array.isArray(d.sections) || !d.sections.length; }, function (done) { return api.home(id, done); }, cb);
      };
      out.list = function (path, id, page, cb) {
        var m = /^(latest|category|genre|year)(?:\/(.+))?$/.exec(path);
        if (!catalogue(id) || !m) return api.list(path, id, page, cb);
        var fn = { latest: 'getLatest', category: 'getCategory', genre: 'getGenre', year: 'getYear' }[m[1]];
        var args = m[2] === undefined ? [page] : [decodeURIComponent(m[2]), page];
        // Past the first page nothing is a fair answer, as the list ends there.
        return first(id, fn, args, function (d) { return page <= 1 ? noItems(d) : !d; }, function (done) { return api.list(path, id, page, done); }, cb);
      };
      out.categories = function (id, cb) {
        if (!catalogue(id)) return api.categories(id, cb);
        return first(id, 'getCategoryList', [], function (d) { return Array.isArray(d) ? !d.length : noItems(d); }, function (done) { return api.categories(id, done); }, function (err, d) {
          cb(err, Array.isArray(d) ? { items: d } : d);
        });
      };
      out.search = function (id, q, page, cb) {
        if (!catalogue(id)) return api.search(id, q, page, cb);
        return first(id, 'search', [q, page], function (d) { return !d || !Array.isArray(d.items); }, function (done) { return api.search(id, q, page, done); }, cb);
      };
      out.detail = function (id, url, cb) {
        if (!catalogue(id)) return api.detail(id, url, cb);
        return first(id, 'getDetail', [url], function (d) { return !d || !d.title; }, function (done) { return api.detail(id, url, done); }, cb);
      };
      out.episodes = function (id, url, page, cb) {
        if (!catalogue(id)) return api.episodes(id, url, page, cb);
        return first(id, 'getEpisodes', [url, { page: page, size: 100, sort: 'asc' }], function (d) { return !d || !Array.isArray(d.episodes); }, function (done) { return api.episodes(id, url, page, done); }, cb);
      };
      out.media = function (id, ref, lang, cb) {
        return first(id, 'resolveMedia', [ref, { lang: lang || 'sub' }], noVideo, function (done) { return api.media(id, ref, lang, done); }, cb);
      };
      return out;
    }

    return {
      start: start,
      relayChanged: relayChanged,
      // Calls back once it is known what this TV can run, so the first list already has it. A silent
      // relay holds that up for a few seconds at most; onChange reports what comes later.
      whenKnown: function (cb) { if (known) cb(); else knownWaiters.push(cb); },
      probe: probe,
      level: function () { return level; },
      able: able,
      // Remembers which script each source has, from the live provider list.
      offer: function (items) {
        offered = {};
        (items || []).forEach(function (p) {
          if (p && p.id && p.extractor && scriptPath(p.extractor)) offered[p.id] = p.extractor;
        });
      },
      call: call,
      wrap: wrap
    };
  }

  var api = { create: create, compose: compose, LEVELS: LEVELS, CALL_TIMEOUT: CALL_TIMEOUT, KNOWN_WAIT: KNOWN_WAIT };
  Sozo.Device = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
