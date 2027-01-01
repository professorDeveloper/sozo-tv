(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  var AFTER_EDIT = 1500;
  var WHILE_PLAYING = 180000;
  var FRESH = 60000;
  var LAST_TRY = 8000;

  // A storage that ends with the app.
  function scratch() {
    var kept = {};
    return {
      getItem: function (k) { return Object.prototype.hasOwnProperty.call(kept, k) ? kept[k] : null; },
      setItem: function (k, v) { kept[k] = v; },
      removeItem: function (k) { delete kept[k]; }
    };
  }

  // Puts the open profile's lists behind Sozo.Store and keeps them in step with the account.
  // options: store, onChange(why), why being 'signedIn', 'signedOut', 'expired', 'profile' or 'library', and
  // whatever Sozo.Account takes
  function create(o) {
    var store = o.store;
    var setT = o.setTimeout || function (f, t) { return setTimeout(f, t); };
    var clearT = o.clearTimeout || function (id) { clearTimeout(id); };
    var now = o.now || function () { return Date.now(); };
    var library = null;
    var sync = null;
    var timer = null;
    var due = 0;
    var syncedAt = 0;

    var account = Sozo.Account.create({
      store: store, xhr: o.xhr, setTimeout: o.setTimeout, clearTimeout: o.clearTimeout, now: o.now, base: o.base,
      onChange: function (why) {
        if (why === 'signedOut') forget(null);
        if (why === 'signedIn') forget(account.user().id);
        openLibrary();
        o.onChange(why);
      }
    });

    // With no profile open it may be the household's child, who would otherwise get past the filter with Back.
    Sozo.Filter.kidsWhen(function () {
      var profile = account.profile();
      return profile ? profile.isKids : account.profiles().some(function (p) { return p.isKids; });
    });

    // Drops the lists of everyone but keepUser from this TV.
    function forget(keepUser) {
      var kept = store.getBlob('libraries', []).filter(function (name) {
        if (keepUser !== null && name.indexOf('library.' + keepUser + '.') === 0) return true;
        store.removeBlob(name);
        return false;
      });
      if (kept.length) store.setBlob('libraries', kept);
      else store.removeBlob('libraries');
    }

    function openLibrary() {
      if (sync) sync.stop();
      if (timer !== null) clearT(timer);
      timer = null;
      sync = null;
      library = null;
      store.attach(null);
      var profile = account.profile();
      // What is watched before somebody says who they are belongs to nobody, and goes when somebody does.
      if (account.state() === 'choose') store.attach(Sozo.Store.create(scratch()));
      if (account.state() !== 'ready') return;
      var name = 'library.' + account.user().id + '.' + profile.id;
      var names = store.getBlob('libraries', []);
      if (names.indexOf(name) < 0) store.setBlob('libraries', names.concat(name));
      library = Sozo.Library.create({
        blob: store.getBlob(name, null), now: o.now,
        save: function (blob) { store.setBlob(name, blob); },
        edited: function (quiet) { soon(quiet ? WHILE_PLAYING : AFTER_EDIT); }
      });
      // A child's profile does not take in what the household watched before.
      if (!profile.isKids) {
        var guest = store.takeGuest();
        if (guest.history.length || guest.list.length) library.adopt(guest.history, guest.list);
      }
      store.attach(library);
      sync = Sozo.Sync.create({
        library: library, request: account.request, setTimeout: o.setTimeout, clearTimeout: o.clearTimeout,
        onChange: function () { o.onChange('library'); }
      });
      run();
    }

    function run(cb) {
      if (timer !== null) clearT(timer);
      timer = null;
      if (!sync) { if (cb) cb(false); return; }
      sync.run(function (ok) {
        if (ok) syncedAt = now();
        if (cb) cb(ok);
      });
    }

    // The earliest of the asked times wins.
    function soon(ms) {
      if (!sync || (timer !== null && due <= now() + ms)) return;
      if (timer !== null) clearT(timer);
      due = now() + ms;
      timer = setT(function () { timer = null; run(); }, ms);
    }

    // cb(left): how many changes the account has not got. 0 means the viewer is signed out now.
    function signOut(anyway, cb) {
      var settled = false;
      var wait = null;
      function end() {
        if (settled) return;
        settled = true;
        if (wait !== null) clearT(wait);
        var left = library ? library.unsent() : 0;
        if (left && !anyway) { cb(left); return; }
        account.signOut();
        cb(0);
      }
      if (anyway || !library || !library.unsent()) { end(); return; }
      wait = setT(function () { wait = null; end(); }, LAST_TRY);
      run(end);
    }

    return {
      account: account,
      // Called once the app can hear of changes.
      start: function () {
        openLibrary();
        if (account.state() !== 'guest') account.loadProfiles(function () {});
      },
      flush: function () { run(); },
      // Back in front, or online again.
      wake: function () { if (sync && now() - syncedAt > FRESH) run(); },
      signOut: signOut,
      hiddenInList: function () { return library ? library.hiddenInList() : 0; }
    };
  }

  var api = { create: create };
  Sozo.Session = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
