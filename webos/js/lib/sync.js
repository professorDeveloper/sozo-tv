(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // Waits between tries that keep failing. The account allows 20 edits a minute.
  var RETRY = [15000, 30000, 60000, 120000, 300000];
  var TOO_FAST = 65000;
  // Answers that no second try changes.
  var REFUSED = { 400: 1, 404: 1, 409: 1, 413: 1, 422: 1 };

  // Keeps one profile's Library and the account in step, one request at a time.
  // options: request(method, path, body, cb), library, onChange, setTimeout, clearTimeout
  function create(o) {
    var lib = o.library;
    var setT = o.setTimeout || function (f, t) { return setTimeout(f, t); };
    var clearT = o.clearTimeout || function (id) { clearTimeout(id); };
    var cursor = null;
    var running = false;
    var again = false;
    var stopped = false;
    var timer = null;
    var tries = 0;
    var waiters = [];

    function settle(ok) {
      var list = waiters;
      waiters = [];
      list.forEach(function (fn) { fn(ok); });
    }

    function finish(err) {
      running = false;
      if (stopped || (err && err.kind === 'gone')) { settle(false); return; }
      if (err) {
        again = false;
        later(err.status === 429 ? TOO_FAST : RETRY[Math.min(tries++, RETRY.length - 1)]);
        settle(false);
        return;
      }
      tries = 0;
      if (again) { again = false; run(); return; }
      settle(true);
    }

    function later(ms) {
      if (timer !== null) clearT(timer);
      timer = setT(function () { timer = null; run(); }, ms);
    }

    // The first answer of a run holds everything the account has, so a removal this TV slept through
    // shows as well. Nothing is sent before it, because it also tells the account's time.
    function history(whole, cb) {
      var out = whole ? { items: [], sent: {}, removed: {} } : lib.outgoing();
      o.request('POST', 'history/sync', { items: out.items, since: cursor }, function (err, data) {
        if (err) { cb(err); return; }
        if (stopped) { cb({ kind: 'gone' }); return; }
        lib.learnTime(Date.parse(data.serverTime));
        cursor = data.serverTime || cursor;
        lib.accepted(out);
        if (lib.mergeHistory(data.items, whole)) changed();
        if (whole && lib.outgoing().items.length) history(false, cb);
        else cb(null);
      });
    }

    function edits(cb) {
      var edit = lib.nextEdit();
      if (!edit) { cb(null); return; }
      var item = edit.item;
      var body = edit.add
        ? { provider: item.provider, contentUrl: item.url, title: item.title || null, thumbnail: item.thumbnail || null }
        : { contentUrl: item.url };
      o.request(edit.add ? 'POST' : 'DELETE', 'favorites', body, function (err) {
        if (err && !(err.kind === 'http' && REFUSED[err.status])) { lib.release(); cb(err); return; }
        if (stopped) { cb({ kind: 'gone' }); return; }
        lib.editDone(edit, !err);
        edits(cb);
      });
    }

    function list(cb) {
      o.request('GET', 'favorites', null, function (err, data) {
        if (err) { cb(err); return; }
        if (stopped) { cb({ kind: 'gone' }); return; }
        if (lib.mergeList(data.items)) changed();
        cb(null);
      });
    }

    function changed() { if (o.onChange) o.onChange(); }

    // cb(ok) once everything has gone both ways, or the try failed. A failed one is repeated by itself.
    function run(cb) {
      if (cb) waiters.push(cb);
      if (stopped) { settle(false); return; }
      if (running) { again = true; return; }
      running = true;
      if (timer !== null) clearT(timer);
      timer = null;
      history(cursor === null, function (err) {
        if (err) { finish(err); return; }
        // The account's list comes first the first time: what it already has is not added again.
        list(function (err2) {
          if (err2) { finish(err2); return; }
          var changes = !!lib.nextEdit();
          lib.release();
          if (!changes) { finish(null); return; }
          edits(function (err3) {
            if (err3) { finish(err3); return; }
            list(finish);
          });
        });
      });
    }

    return {
      run: run,
      stop: function () {
        stopped = true;
        if (timer !== null) clearT(timer);
        timer = null;
      }
    };
  }

  var api = { create: create, RETRY: RETRY, TOO_FAST: TOO_FAST };
  Sozo.Sync = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
