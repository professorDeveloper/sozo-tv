(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  var TIMEOUT = 20000;
  var EARLY = 60000;
  var POLL_MAX = 30000;
  var LINK = 'https://sozo.azamov.me/link/';
  var LINK_TEXT = 'sozo.azamov.me/link';

  function claims(jwt) {
    try {
      var part = String(jwt).split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
      while (part.length % 4) part += '=';
      return JSON.parse(root.atob(part)) || {};
    } catch (e) {
      return {};
    }
  }

  // Seconds an access token lives. The TV's clock may be wrong, so only the span between the two times counts.
  function tokenLife(jwt) {
    var c = claims(jwt);
    var life = c.exp - c.iat;
    return life > 0 ? life : 600;
  }

  function text(v) {
    return typeof v === 'string' ? v.replace(/\s+/g, ' ').replace(/^ | $/g, '') : '';
  }

  function cleanProfile(p) {
    return {
      id: String(p.id), name: text(p.name) || '?', color: /^#[0-9a-f]{6}$/i.test(p.color) ? p.color : '',
      isKids: p.isKids === true, hasPin: p.hasPin === true, isDefault: p.isDefault === true
    };
  }

  function transient(err) {
    return err.kind !== 'http' || err.status === 408 || err.status >= 500;
  }

  // Signs this TV in with a code the phone approves, and carries every request made in the account's name.
  // options: store {getBlob, setBlob, removeBlob}, onChange(why), xhr, setTimeout, clearTimeout, now, base
  function create(o) {
    var base = o.base || Sozo.Api.BASE;
    var newXhr = o.xhr || function () { return new root.XMLHttpRequest(); };
    var setT = o.setTimeout || function (f, t) { return setTimeout(f, t); };
    var clearT = o.clearTimeout || function (id) { clearTimeout(id); };
    var now = o.now || function () { return Date.now(); };
    var onChange = o.onChange || function () {};
    var saved = o.store.getBlob('account', null);
    var session = saved && saved.user && saved.user.id && saved.refresh ? saved : null;
    var unlocked = !!session && !!session.profile && !session.profile.hasPin;
    // Goes up when the person or the profile changes, so that an answer to the one before is dropped.
    var generation = 0;
    var waiting = null;

    function persist() {
      if (session) o.store.setBlob('account', session);
      else o.store.removeBlob('account');
    }

    // The one place a request is made. path is always under this API, so a token cannot reach another host.
    function send(method, path, body, headers, cb) {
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
        var data = null;
        try { data = JSON.parse(xhr.responseText); } catch (e) { data = null; }
        if (xhr.status >= 200 && xhr.status < 300) {
          if (data && typeof data === 'object') finish(null, data);
          else finish({ kind: 'badData', status: xhr.status });
          return;
        }
        finish({ kind: 'http', status: xhr.status, code: data && typeof data.code === 'string' ? data.code : null });
      };
      xhr.onerror = function () { finish({ kind: 'network' }); };
      timer = setT(function () {
        try { xhr.abort(); } catch (e) { timer = null; }
        finish({ kind: 'timeout' });
      }, TIMEOUT);
      try {
        xhr.open(method, base + '/auth/' + path, true);
        xhr.setRequestHeader('Accept', 'application/json');
        for (var k in headers) if (Object.prototype.hasOwnProperty.call(headers, k)) xhr.setRequestHeader(k, headers[k]);
        if (body) xhr.setRequestHeader('Content-Type', 'application/json');
        xhr.send(body ? JSON.stringify(body) : null);
      } catch (e2) {
        finish({ kind: 'network' });
      }
    }

    function hold(tokens) {
      session.access = tokens.accessToken;
      session.refresh = tokens.refreshToken;
      session.until = now() + tokenLife(tokens.accessToken) * 1000;
      persist();
    }

    function drop(why) {
      generation++;
      session = null;
      unlocked = false;
      waiting = null;
      persist();
      onChange(why);
    }

    // The server takes each refresh token once, so one request serves all who wait, and what it brings is
    // written down before it is used.
    function refresh(cb) {
      if (waiting) { waiting.push(cb); return; }
      var list = waiting = [cb];
      var mine = session;
      send('POST', 'device/refresh', { refreshToken: session.refresh }, {}, function (err, data) {
        if (!err && !(data.accessToken && data.refreshToken)) err = { kind: 'badData' };
        if (mine === session) {
          waiting = null;
          if (!err) hold(data);
          // A firewall on the way answers 403 as well, and has none of our codes.
          else if (err.kind === 'http' && (err.status === 401 || (err.status === 403 && err.code))) drop('expired');
        }
        list.forEach(function (fn) { fn(err || null); });
      });
    }

    // cb(err, data). {kind: 'gone'} when the viewer signed out or changed profile before the answer came.
    function request(method, path, body, cb) {
      if (!session) { cb({ kind: 'gone' }); return; }
      var gen = generation;
      var headers = { Authorization: '' };
      if (session.profile && !/^profiles/.test(path)) headers['X-Sozo-Profile'] = session.profile.id;

      function attempt(again) {
        headers.Authorization = 'Bearer ' + session.access;
        send(method, path, body, headers, function (err, data) {
          if (gen !== generation) { cb({ kind: 'gone' }); return; }
          if (err && err.status === 401 && again) { renew(); return; }
          if (err && err.code === 'PROFILE_NOT_FOUND' && headers['X-Sozo-Profile']) { leaveProfile(); cb({ kind: 'gone' }); return; }
          cb(err || null, data);
        });
      }
      function renew() {
        refresh(function (err) {
          if (gen !== generation) { cb({ kind: 'gone' }); return; }
          if (err) { cb(err); return; }
          attempt(false);
        });
      }
      if (!session.access || session.until - now() < EARLY) renew();
      else attempt(true);
    }

    function leaveProfile() {
      generation++;
      session.profile = null;
      unlocked = false;
      persist();
      onChange('profile');
    }

    function accept(data) {
      var u = data.user || {};
      generation++;
      waiting = null;
      unlocked = false;
      session = { user: { id: String(u._id || u.id || claims(data.accessToken).id || ''), name: text(u.displayName) || text(u.username) }, profile: null, profiles: [] };
      hold(data);
      onChange('signedIn');
    }

    function use(profile) {
      if (unlocked && session.profile && session.profile.id === profile.id) return;
      generation++;
      session.profile = profile;
      unlocked = true;
      persist();
      onChange('profile');
    }

    // A profile the household protects stays closed until its PIN is given, also after a restart.
    function loadProfiles(cb) {
      request('GET', 'profiles', null, function (err, data) {
        if (err) { cb(err); return; }
        var list = (Array.isArray(data.profiles) ? data.profiles : []).filter(function (p) { return p && p.id; }).map(cleanProfile);
        session.profiles = list;
        var mine = session.profile && list.filter(function (p) { return p.id === session.profile.id; })[0];
        // Removed, or given a PIN, on another device.
        if (session.profile && (!mine || (mine.hasPin && !session.profile.hasPin))) leaveProfile();
        else if (mine) session.profile = mine;
        persist();
        if (!session.profile && list.length === 1 && !list[0].hasPin) use(list[0]);
        cb(null, list);
      });
    }

    function choose(profile, pin, cb) {
      if (!profile.hasPin) { use(profile); cb(null); return; }
      request('POST', 'profiles/' + encodeURIComponent(profile.id) + '/verify-pin', { pin: pin }, function (err) {
        if (!err) use(profile);
        cb(err);
      });
    }

    function signOut() {
      if (!session) return;
      var token = session.refresh;
      drop('signedOut');
      send('POST', 'device/logout', { refreshToken: token }, {}, function () {});
    }

    // Shows a code and waits for the phone. onState gets {phase, code, url, until, troubled}, where phase is
    // 'loading', 'code', 'expired', 'blocked' or 'failed' with err. A signed-in TV hears of it through onChange.
    function pair(deviceName, onState) {
      var stopped = false;
      var paused = false;
      var timer = null;
      var renewals = 1;
      var code = null;
      var failures = 0;
      var asking = false;
      var round = 0;

      function later(ms) {
        if (stopped || paused) return;
        timer = setT(function () { timer = null; poll(); }, ms);
      }

      function show(state) { if (!stopped) onState(state); }

      function showCode() {
        show({ phase: 'code', code: code.user, url: LINK + code.user, until: code.until, troubled: failures > 1 });
      }

      function begin() {
        var mine = ++round;
        code = null;
        failures = 0;
        show({ phase: 'loading' });
        send('POST', 'device/code', { deviceName: deviceName }, {}, function (err, data) {
          if (stopped || mine !== round) return;
          if (!err && !(data.device_code && data.user_code)) err = { kind: 'badData' };
          if (err) { show({ phase: 'failed', err: err }); return; }
          code = {
            device: data.device_code, user: String(data.user_code), interval: Math.max(1, Number(data.interval) || 3) * 1000,
            until: now() + (Number(data.expires_in) || 600) * 1000
          };
          showCode();
          later(code.interval);
        });
      }

      // A code nobody used renews itself once. After that the TV may be on its own, so it waits for a button.
      function over() {
        code = null;
        if (renewals > 0) { renewals--; begin(); return; }
        show({ phase: 'expired' });
      }

      function poll() {
        if (!code) return;
        if (now() >= code.until) { over(); return; }
        var asked = code;
        asking = true;
        send('POST', 'device/token', { device_code: asked.device }, {}, function (err, data) {
          asking = false;
          // The tokens come once. They count even if the viewer has just left the screen: the phone said yes.
          if (!err && data.status === 'approved' && data.accessToken && data.refreshToken) {
            stopped = true;
            accept(data);
            return;
          }
          if (stopped || asked !== code) return;
          if (!err && data.status === 'expired') { over(); return; }
          if (err && err.status === 403) { code = null; show({ phase: 'blocked' }); return; }
          if (err && err.kind === 'http' && err.status !== 429 && !transient(err)) { over(); return; }
          var before = failures > 1;
          failures = err ? failures + 1 : 0;
          if (failures > 1 !== before) showCode();
          later(Math.min(POLL_MAX, code.interval * Math.pow(2, failures)));
        });
      }

      begin();
      return {
        renew: function () {
          if (timer !== null) clearT(timer);
          timer = null;
          renewals = 1;
          begin();
        },
        pause: function () {
          paused = true;
          if (timer !== null) clearT(timer);
          timer = null;
        },
        resume: function () {
          if (!paused) return;
          paused = false;
          if (code && !asking) poll();
        },
        stop: function () {
          stopped = true;
          if (timer !== null) clearT(timer);
          timer = null;
        }
      };
    }

    return {
      // 'guest', 'choose' when signed in with no profile open, or 'ready'.
      state: function () { return !session ? 'guest' : unlocked ? 'ready' : 'choose'; },
      user: function () { return session ? session.user : null; },
      profile: function () { return session && unlocked ? session.profile : null; },
      profiles: function () { return session ? session.profiles || [] : []; },
      request: request, loadProfiles: loadProfiles, choose: choose, signOut: signOut, pair: pair
    };
  }

  var api = { create: create, tokenLife: tokenLife, transient: transient, LINK_TEXT: LINK_TEXT };
  Sozo.Account = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
