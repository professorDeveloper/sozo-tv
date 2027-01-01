'use strict';
// The account half of the API, in memory: the rules of sozo-backend's deviceAuthService, authService and
// profileService as of 2026-12-31. handle() takes {method, path, headers, body} with path after /api and
// answers {status, body}. phone is the other device: it approves codes and writes to the same account.
const crypto = require('crypto');

const HISTORY_LIMIT = 100;
const FAVORITES_LIMIT = 200;

const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');

function historyKey(r) {
  const base = String(r.contentId || r.contentUrl || '').trim();
  if (!base) return null;
  const head = r.provider + '|' + base;
  const ep = r.episodeNumber ?? r.episodeIndex;
  return !r.isSerial || ep === null || ep === undefined ? head : head + '|e' + ep;
}

function createAccount(options) {
  const o = Object.assign({ now: () => Date.now(), accessLife: 900, interval: 3, profiles: [{ name: 'Aziz', isDefault: true }] }, options);
  const pairings = new Map();
  const sessions = new Map();
  const access = new Map();
  const user = { _id: 'u1', username: 'aziz', email: 'private@example.test', displayName: 'Aziz', photoURL: null };
  const profiles = o.profiles.map((p, i) => Object.assign({ id: 'p' + (i + 1), avatar: null, color: null, isKids: false, isDefault: false, pin: null }, p));
  const data = {};
  const of = (id) => (data[id] = data[id] || { favorites: [], history: [] });
  let serial = 0;
  let lastWrite = 0;
  // Writes never share a time, so a cursor taken between two of them always tells them apart.
  const writeTime = () => (lastWrite = Math.max(o.now(), lastWrite + 1));

  function mint(sid) {
    const at = Math.floor(o.now() / 1000);
    const token = b64({ alg: 'none' }) + '.' + b64({ id: user._id, username: user.username, iat: at, exp: at + o.accessLife, n: ++serial }) + '.x';
    access.set(token, o.now() + o.accessLife * 1000);
    const refresh = 'refresh-' + sid + '-' + (++serial);
    sessions.set(sid, refresh);
    return { accessToken: token, refreshToken: refresh };
  }

  function merge(rows, incoming) {
    const byKey = new Map(rows.map((r) => [r.key, r]));
    for (const raw of incoming) {
      if (!raw.provider) {
        const old = byKey.get(raw.key);
        const at = Date.parse(raw.deletedAt);
        if (!old || !at || (old.deletedAt && Date.parse(old.deletedAt) >= at) || Date.parse(old.watchedAt) > at) continue;
        byKey.set(raw.key, Object.assign({}, old, { deletedAt: raw.deletedAt, updatedAt: writeTime() }));
        continue;
      }
      const key = historyKey(raw);
      const old = byKey.get(key);
      const at = Date.parse(raw.watchedAt);
      if (old && (old.deletedAt ? !(at > Date.parse(old.deletedAt)) : Date.parse(old.watchedAt) >= at)) continue;
      byKey.set(key, Object.assign({ contentId: null, extra: null, deletedAt: null }, raw, { key, updatedAt: writeTime() }));
    }
    return [...byKey.values()].sort((a, b) => Date.parse(b.watchedAt) - Date.parse(a.watchedAt)).slice(0, HISTORY_LIMIT);
  }

  function sync(store, items, since) {
    store.history = merge(store.history, items || []);
    const rows = store.history.filter((r) => (since ? r.updatedAt > Date.parse(since) : !r.deletedAt));
    return { items: rows, serverTime: new Date(Math.max(o.now(), lastWrite)).toISOString(), achievements: [] };
  }

  function addFavorite(store, item) {
    if (store.favorites.some((f) => f.contentUrl === item.contentUrl)) return;
    store.favorites = [item].concat(store.favorites).slice(0, FAVORITES_LIMIT);
  }

  const fail = (status, code) => ({ status, body: { message: 'x', code } });

  function handle(req) {
    const path = req.path.replace(/\?.*/, '');
    const body = req.body || {};
    api.log.push({ method: req.method, path, body, headers: req.headers });
    if (api.outage) return typeof api.outage === 'number' ? fail(api.outage) : api.outage.status ? api.outage : { abort: true };
    if (path === '/auth/device/code') {
      const pairing = { device: crypto.randomBytes(16).toString('hex'), user: 'ABCD23' + (40 + pairings.size), status: 'pending', until: o.now() + 600000 };
      pairings.set(pairing.device, pairing);
      api.lastCode = pairing.user;
      return { status: 201, body: { device_code: pairing.device, user_code: pairing.user, expires_in: 600, interval: o.interval } };
    }
    if (path === '/auth/device/token') {
      const p = pairings.get(body.device_code);
      if (!p) return fail(404);
      if (p.status === 'claimed') return fail(410);
      if (p.until <= o.now()) return { status: 200, body: { status: 'expired' } };
      if (p.status !== 'approved') return { status: 200, body: { status: 'pending' } };
      p.status = 'claimed';
      const sid = 's' + (sessions.size + 1);
      return { status: 200, body: Object.assign({ status: 'approved', user: Object.assign({ favorites: [], watchHistory: [] }, user), sessionId: sid }, mint(sid)) };
    }
    if (path === '/auth/device/refresh') {
      const sid = [...sessions.keys()].find((k) => sessions.get(k) === body.refreshToken);
      return sid ? { status: 200, body: mint(sid) } : fail(401);
    }
    if (path === '/auth/device/logout') {
      const sid = String(body.refreshToken).split('-')[1];
      sessions.delete(sid);
      return { status: 200, body: { message: 'ok' } };
    }
    const headers = Object.fromEntries(Object.entries(req.headers || {}).map(([k, v]) => [k.toLowerCase(), v]));
    const until = access.get(String(headers.authorization || '').replace(/^Bearer /, ''));
    if (!until || until <= o.now()) return fail(401, 'AUTH_REQUIRED');
    const wanted = headers['x-sozo-profile'];
    const profile = wanted ? profiles.find((p) => p.id === wanted) : profiles.find((p) => p.isDefault);
    if (!profile) return fail(404, 'PROFILE_NOT_FOUND');
    const store = of(profile.id);
    if (path === '/auth/profiles') {
      return { status: 200, body: { profiles: profiles.map(({ pin, ...p }) => Object.assign({ hasPin: !!pin }, p)), activeProfileId: profile.id, max: 4 } };
    }
    const pin = /^\/auth\/profiles\/([^/]+)\/verify-pin$/.exec(path);
    if (pin) {
      const target = profiles.find((p) => p.id === pin[1]);
      return target.pin === body.pin ? { status: 200, body: { ok: true } } : fail(403, 'PIN_INVALID');
    }
    if (path === '/auth/history/sync') return { status: 200, body: sync(store, body.items, body.since) };
    if (path === '/auth/favorites') {
      if (req.method === 'POST') addFavorite(store, body);
      if (req.method === 'DELETE') store.favorites = store.favorites.filter((f) => f.contentUrl !== body.contentUrl);
      return { status: 200, body: { items: store.favorites } };
    }
    return fail(404);
  }

  const api = {
    handle, log: [], outage: null, lastCode: null, profiles, sessions, user,
    phone: {
      approve(code) { for (const p of pairings.values()) if (p.user === (code || api.lastCode)) p.status = 'approved'; },
      expireCodes() { for (const p of pairings.values()) p.until = 0; },
      watch(row, profile) {
        const r = Object.assign({ isSerial: false, episodeIndex: null, episodeNumber: null, episodeLabel: null, thumbnail: null, positionMs: 0, durationMs: 0, extra: null, watchedAt: new Date(o.now()).toISOString() }, row);
        return sync(of(profile || 'p1'), [r], null).items;
      },
      remove(key, profile) { sync(of(profile || 'p1'), [{ provider: '', key, deletedAt: new Date(o.now()).toISOString() }], null); },
      add(item, profile) { addFavorite(of(profile || 'p1'), Object.assign({ thumbnail: null }, item)); },
      unlist(contentUrl, profile) { const s = of(profile || 'p1'); s.favorites = s.favorites.filter((f) => f.contentUrl !== contentUrl); },
      history: (profile) => of(profile || 'p1').history.filter((r) => !r.deletedAt),
      favorites: (profile) => of(profile || 'p1').favorites,
      unlink() { sessions.clear(); access.clear(); }
    }
  };
  return api;
}

// A stand-in for XMLHttpRequest that asks the fake account, on a timer queue the test drives.
function fakeXhr(account, clock) {
  return function () {
    const headers = {};
    let method;
    let url;
    let dead = false;
    const x = {
      open(m, u) { method = m; url = u; },
      setRequestHeader(k, v) { headers[k] = v; },
      abort() { dead = true; },
      send(body) {
        clock.setTimeout(() => {
          if (dead) return;
          account.urls = (account.urls || []).concat(url);
          const res = account.handle({ method, path: url.replace(/^https:\/\/[^/]+\/api/, ''), headers, body: body ? JSON.parse(body) : null });
          clock.setTimeout(() => {
            if (dead) return;
            if (res.abort) { x.onerror(); return; }
            x.status = res.status;
            x.responseText = JSON.stringify(res.body);
            x.onload();
          }, 20);
        }, 20);
      }
    };
    return x;
  };
}

function fakeClock(start) {
  let at = start || Date.parse('2026-12-31T20:00:00Z');
  let id = 0;
  let queue = [];
  return {
    now: () => at,
    setTimeout(fn, ms) { queue.push({ id: ++id, at: at + (ms || 0), fn }); return id; },
    clearTimeout(which) { queue = queue.filter((t) => t.id !== which); },
    tick(ms) {
      const end = at + ms;
      for (;;) {
        const next = queue.filter((t) => t.at <= end).sort((a, b) => a.at - b.at || a.id - b.id)[0];
        if (!next) break;
        queue = queue.filter((t) => t !== next);
        at = next.at;
        next.fn();
      }
      at = end;
    },
    pending: () => queue.length
  };
}

module.exports = { createAccount, fakeXhr, fakeClock, historyKey };
