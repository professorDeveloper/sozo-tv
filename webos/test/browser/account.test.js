'use strict';
const test = require('node:test');
const assert = require('node:assert');
const http = require('http');
const { createAccount } = require('../fake-account.js');
const { openApp, closeBrowser, press, pressCode, back, waitFocus, shot, card, sleep, setHidden } = require('./harness.js');

test.after(closeBrowser);

const url = (n) => card(n).contentUrl;
const row = (n, pos, extra) => Object.assign({ provider: 'uzbeklar', contentUrl: url(n), title: 'Phone title ' + n, positionMs: pos * 1000, durationMs: 6000000 }, extra);
const add = (account, n, profile) => account.phone.add({ provider: 'uzbeklar', contentUrl: url(n), title: 'Phone title ' + n }, profile);
const text = (page, sel) => page.evaluate((s) => Array.from(document.querySelectorAll(s)).map((e) => e.textContent), sel);
const focusFid = (page) => page.evaluate(() => { const c = window.Sozo.Nav.current(); return c && c._fid; });
const waitFid = (page, fid) => page.waitForFunction((f) => { const c = window.Sozo.Nav.current(); return c && c._fid === f; }, fid, { timeout: 8000 });
const goTo = (page, tab) => page.evaluate((t) => window.Sozo.App.tab(t), tab);
const continueTitles = (page) => page.evaluate(() => {
  const label = Array.from(document.querySelectorAll('.row-label')).find((e) => e.textContent === 'Continue watching');
  return label ? Array.from(label.parentNode.querySelectorAll('.card-title')).map((e) => e.textContent) : [];
});
const signed = (account) => {
  // A TV that was signed in before, as storage keeps it. The access token has run out meanwhile.
  account.sessions.set('s1', 'refresh-s1-0');
  return `if (!localStorage.getItem('sozo.v1.account')) localStorage.setItem('sozo.v1.account', JSON.stringify({ user: { id: 'u1', name: 'Aziz' }, access: 'old', refresh: 'refresh-s1-0', until: 0, profiles: [], profile: { id: 'p1', name: 'Aziz', color: '', isKids: false, hasPin: false, isDefault: true } }));`;
};

test('from Settings: a code to scan, the phone says yes, and its titles are on Home and in My List', async () => {
  const account = createAccount({ interval: 1 });
  account.phone.watch(row(41, 1500));
  add(account, 42);
  const { page, log } = await openApp({ account });
  await waitFocus(page, /Title/);
  assert.equal(log.api.some((r) => r.url.includes('/auth/')), false, 'nobody is asked anything before signing in');
  await goTo(page, 'settings');
  await press(page, 'ArrowDown');
  assert.equal(await focusFid(page), 'account');
  await shot(page, 'account-settings-guest');
  await press(page, 'Enter');
  await page.waitForSelector('.signin-code');
  const code = (await text(page, '.signin-code'))[0].replace(/\s/g, '');
  assert.equal(code, account.lastCode);
  assert.match((await text(page, '.signin-text'))[0], /sozo\.azamov\.me\/link/);
  assert.match((await text(page, '.signin-card'))[0], /Works for another (10:00|9:5\d)/);
  assert.ok(await page.evaluate(() => document.querySelector('.signin-drawing path').getAttribute('d').length > 1000));
  await shot(page, 'account-signin');
  account.phone.approve(code);
  await page.waitForSelector('.settings');
  assert.equal(await focusFid(page), 'account');
  assert.match((await text(page, '.settings-text'))[0], /Signed in as Aziz.*Profile: Aziz/);
  await shot(page, 'account-settings-signed-in');
  await goTo(page, 'mylist');
  await page.waitForFunction(() => /Phone title 42/.test(document.body.textContent));
  assert.deepEqual(await continueTitles(page), ['Phone title 41']);
  await shot(page, 'account-mylist');
  await goTo(page, 'home');
  await page.waitForFunction(() => /Phone title 41/.test(document.body.textContent));
  assert.deepEqual(log.errors.concat(log.consoleErrors), []);
});

test('a film watched here is continued on the phone, and My List goes there as well', async () => {
  const account = createAccount();
  account.phone.watch(row(2, 0, { positionMs: 1000, durationMs: 2000, title: 'Phone title 2' }));
  const { page } = await openApp({ account, init: signed(account), media: () => 'clip' });
  await page.waitForFunction(() => /Phone title 2/.test(document.body.textContent));
  await page.evaluate((u) => window.Sozo.App.openDetail({ contentUrl: u, title: 'Phone title 2' }, 'uzbeklar'), url(2));
  await waitFocus(page, /Resume|Play/);
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  for (let i = 0; i < 40 && !account.phone.favorites().length; i++) await sleep(100);
  assert.deepEqual(account.phone.favorites().map((f) => f.contentUrl), [url(2)]);
});

test('Home takes in what the phone did meanwhile without moving the viewer', async () => {
  const account = createAccount();
  account.phone.watch(row(41, 1500));
  const { page } = await openApp({ account, init: signed(account) });
  await page.waitForFunction(() => /Phone title 41/.test(document.body.textContent));
  await press(page, 'ArrowDown');
  await waitFocus(page, /Phone title 41/);
  account.phone.watch(row(43, 700));
  await page.evaluate(() => window.Sozo.App.session.flush());
  await page.waitForFunction(() => /Phone title 43/.test(document.body.textContent));
  assert.deepEqual(await continueTitles(page), ['Phone title 43', 'Phone title 41']);
  await waitFocus(page, /Phone title 41/);
  // And from the top bar, which keeps the focus.
  await press(page, 'ArrowUp', 2);
  const before = await focusFid(page);
  assert.match(String(before), /^tab-/);
  account.phone.remove('uzbeklar|' + url(41));
  await page.evaluate(() => window.Sozo.App.session.flush());
  await page.waitForFunction(() => !/Phone title 41/.test(document.body.textContent));
  assert.equal(await focusFid(page), before);
});

test('a household chooses who is watching, a PIN opens with the pad or the number keys, and Back returns', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321', color: '#1e88e5' }, { name: 'Lola', color: '#ffd54f' }, { name: 'Kid', isKids: true, color: '#66bb6a' }] });
  account.phone.watch(row(41, 1500), 'p1');
  account.phone.watch(row(42, 1500), 'p2');
  const { page, log } = await openApp({ account, init: signed(account) });
  // The stored profile had no PIN when this TV last looked. It has one now.
  await page.waitForSelector('.profile');
  assert.deepEqual(await text(page, '.profile-name'), ['Aziz', 'Lola', 'Kid']);
  await shot(page, 'account-profiles');
  assert.doesNotMatch(await page.evaluate(() => JSON.stringify(window.Sozo.App.store.continueList())), /Phone title/);
  await press(page, 'Enter');
  await page.waitForSelector('.pin-pad');
  for (const d of [49, 49, 49, 49]) await pressCode(page, d);
  assert.equal((await page.$$('.pin-dot.is-on')).length, 4);
  assert.equal(await focusFid(page), 'pin-open');
  await press(page, 'Enter');
  await page.waitForFunction(() => /Wrong PIN/.test(document.querySelector('.pin-note').textContent));
  assert.equal((await page.$$('.pin-dot.is-on')).length, 0);
  await shot(page, 'account-pin');
  await back(page);
  await waitFid(page, 'profile-p1');
  await press(page, 'Enter');
  await page.waitForSelector('.pin-pad');
  // 4 3 2 1 on the pad
  for (const k of ['4', '3', '2', '1']) await page.evaluate((x) => { const e = Array.from(document.querySelectorAll('.key')).find((n) => n._fid === 'pin-' + x); window.Sozo.Nav.focus(e); e._onOk(); }, k);
  await waitFid(page, 'pin-open');
  await press(page, 'Enter');
  await page.waitForFunction(() => /Phone title 41/.test(document.body.textContent));
  assert.equal((await text(page, '.who'))[0], 'A');
  // Another one, from the disc in the top bar.
  await page.evaluate(() => window.Sozo.App.push('profiles', {}));
  await page.waitForSelector('.profile');
  await waitFid(page, 'profile-p1');
  await press(page, 'ArrowRight');
  await waitFid(page, 'profile-p2');
  await press(page, 'Enter');
  await page.waitForFunction(() => /Phone title 42/.test(document.body.textContent) && !/Phone title 41/.test(document.body.textContent));
  assert.deepEqual(log.errors.concat(log.consoleErrors), []);
});

test('what the phone does meanwhile does not close the choice of profile or the PIN pad', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Lola', pin: '4321' }] });
  const { page, log } = await openApp({ account, init: signed(account) });
  await waitFocus(page, /Title/);
  await page.evaluate(() => window.Sozo.App.push('profiles', {}));
  await waitFid(page, 'profile-p1');
  const stored = (n) => page.waitForFunction((t) => JSON.stringify(window.Sozo.App.store.continueList()).includes(t), 'Phone title ' + n);
  account.phone.watch(row(41, 1500));
  await page.evaluate(() => window.Sozo.App.session.flush());
  await stored(41);
  assert.equal(await focusFid(page), 'profile-p1');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await page.waitForSelector('.pin-pad');
  await pressCode(page, 52);
  account.phone.watch(row(43, 700));
  await page.evaluate(() => window.Sozo.App.session.flush());
  await stored(43);
  assert.equal((await page.$$('.pin-dot.is-on')).length, 1);
  assert.deepEqual(log.errors.concat(log.consoleErrors), []);
});

test('leaving the choice open keeps the TV usable, and the top bar shows the lock', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321' }] });
  const { page } = await openApp({ account, init: signed(account) });
  await page.waitForSelector('.profile');
  await back(page);
  await page.waitForSelector('.home');
  assert.ok(await page.$('.who .icon'));
  await goTo(page, 'settings');
  assert.match((await text(page, '.settings-text'))[0], /No profile is open/);
});

test('a child\'s profile is filtered more strictly, also where a grown-up has just been', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Kid', isKids: true }] });
  const films = [card(1, { title: 'Sex Education' }), card(2, { title: 'Paper Boats', description: 'As an adult, he returns to his home town.' }), card(3, { title: 'Mommy XXX' })];
  const routes = {
    home: () => ({ body: { banner: [], sections: [{ key: 'a', label: 'Row', items: films }] } }),
    search: () => ({ body: { items: films, page: 1, totalPages: 1 } })
  };
  const { page, log } = await openApp({ account, init: signed(account), routes });
  await page.waitForSelector('.card');
  assert.deepEqual(await text(page, '.home .card-title'), ['Sex Education', 'Paper Boats']);
  await goTo(page, 'search');
  await page.waitForSelector('.key');
  for (const k of ['a', 'b']) await page.keyboard.press(k);
  await page.waitForSelector('.results .card');
  assert.deepEqual(await text(page, '.results .card-title'), ['Sex Education', 'Paper Boats']);
  await page.evaluate(() => window.Sozo.App.push('profiles', {}));
  await page.waitForSelector('.profile');
  await press(page, 'ArrowRight');
  await waitFid(page, 'profile-p2');
  await press(page, 'Enter');
  await page.waitForSelector('.search');
  assert.doesNotMatch(await page.evaluate(() => document.body.textContent), /Sex Education/);
  await goTo(page, 'home');
  await page.waitForSelector('.home .card');
  assert.deepEqual(await text(page, '.home .card-title'), ['Paper Boats']);
  assert.deepEqual(log.errors, []);
});

test('Back from the question who is watching does not get a child past the filter', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Kid', isKids: true }] });
  const films = [card(1, { title: 'Sex Education' }), card(2, { title: 'Paper Boats' })];
  const routes = { latest: () => ({ body: { provider: 'uzbeklar', items: films, page: 1, totalPages: 1 } }) };
  const { page, log } = await openApp({ account, init: signed(account), routes });
  await page.waitForSelector('.home .card');
  await goTo(page, 'categories');
  await page.waitForSelector('.chip');
  await page.evaluate(() => document.querySelector('.chip')._onOk());
  await page.waitForSelector('.listing .card');
  assert.deepEqual(await text(page, '.listing .card-title'), ['Sex Education', 'Paper Boats']);
  // Aziz gets a PIN on the phone, so this TV asks over the list that was drawn for him.
  account.profiles[0].pin = '4321';
  await page.evaluate(() => window.Sozo.App.session.account.loadProfiles(() => {}));
  await page.waitForSelector('.profile');
  await back(page);
  await page.waitForSelector('.listing .card');
  assert.deepEqual(await text(page, '.listing .card-title'), ['Paper Boats']);
  assert.deepEqual(log.errors, []);
});

test('a source that is down gives way to a working one under the question who is watching', async () => {
  const account = createAccount({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321' }, { name: 'Lola' }] });
  let answer = null;
  const asked = new Promise((r) => { answer = r; });
  const routes = {
    'providers/health': async () => { await asked; return { body: { sources: { uzbeklar: { ok: false }, idub: { ok: true } } } }; },
    home: (q) => ({ body: { banner: [], sections: [{ key: 'a', label: 'Row', items: [card(1, { provider: q.get('provider'), title: 'From ' + q.get('provider') })] }] } })
  };
  const { page, log } = await openApp({ account, init: signed(account), routes });
  await page.waitForSelector('.profile');
  await press(page, 'ArrowRight');
  await waitFocus(page, /Lola/);
  answer();
  await page.waitForFunction(() => !!window.Sozo.App.health);
  assert.match((await text(page, '.profile.is-focus'))[0], /Lola/, 'the question stays as it was');
  await press(page, 'Enter');
  await waitFocus(page, /From idub/);
  assert.equal(await page.evaluate(() => window.Sozo.App.router.depth()), 1);
  assert.deepEqual(log.errors, []);
});

test('signing out asks first, and takes the titles off the TV', async () => {
  const account = createAccount();
  account.phone.watch(row(41, 1500));
  const { page } = await openApp({ account, init: signed(account) });
  await page.waitForFunction(() => /Phone title 41/.test(document.body.textContent));
  await goTo(page, 'settings');
  await press(page, 'ArrowDown');
  await press(page, 'ArrowRight');
  await waitFid(page, 'sign-out');
  await press(page, 'Enter');
  await waitFocus(page, /Cancel/);
  await shot(page, 'account-sign-out');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await waitFocus(page, /^Sign in$/);
  assert.equal(account.sessions.size, 0);
  assert.equal(account.phone.history().length, 1);
  await goTo(page, 'mylist');
  await page.waitForSelector('.mylist-account');
  assert.doesNotMatch(await page.evaluate(() => document.body.textContent + JSON.stringify(localStorage)), /Phone title|refresh-/);
});

test('unlinked on the phone: the TV says so, and signs in again from there', async () => {
  const account = createAccount();
  const { page } = await openApp({ account, init: signed(account) });
  await waitFocus(page, /Title/);
  await sleep(300);
  account.phone.unlink();
  await page.evaluate(() => window.Sozo.App.session.flush());
  await page.waitForFunction(() => /You are signed out/.test(document.body.textContent));
  await press(page, 'Enter');
  await page.waitForSelector('.signin-code');
});

test('a code that ran out, a blocked account and no network each say what to do', async () => {
  const account = createAccount({ interval: 1 });
  account.outage = 503;
  const { page } = await openApp({ account });
  await waitFocus(page, /Title/);
  await page.evaluate(() => window.Sozo.App.push('signin', {}));
  await page.waitForSelector('.signin-problem');
  assert.equal(await focusFid(page), 'new-code');
  account.outage = null;
  await press(page, 'Enter');
  await page.waitForSelector('.signin-code');
  account.outage = true;
  await page.waitForFunction(() => /unsteady/.test(document.querySelector('.signin-wait').textContent), null, { timeout: 15000 });
  account.outage = 403;
  await page.waitForFunction(() => /blocked/.test(document.body.textContent), null, { timeout: 15000 });
});

test('the code is not asked about while another app is in front', async () => {
  const account = createAccount({ interval: 1 });
  const { page } = await openApp({ account });
  await waitFocus(page, /Title/);
  await page.evaluate(() => window.Sozo.App.push('signin', {}));
  await page.waitForSelector('.signin-code');
  await setHidden(page, true);
  await sleep(300);
  const n = account.log.length;
  await sleep(2500);
  assert.equal(account.log.length, n);
  account.phone.approve();
  await setHidden(page, false);
  await page.waitForSelector('.home');
});

test('the token is sent to the Sozo account API and to nothing else, catalogue included', async () => {
  const account = createAccount();
  add(account, 42);
  const seen = [];
  const { page, context, log } = await openApp({ account, init: signed(account), media: () => 'clip' });
  context.on('request', (r) => seen.push(r));
  await page.waitForFunction(() => /Title/.test(document.body.textContent));
  await page.evaluate((u) => window.Sozo.App.openDetail({ contentUrl: u, title: 'Film' }, 'uzbeklar'), url(2));
  await waitFocus(page, /Play/);
  await press(page, 'Enter');
  await sleep(1500);
  await page.evaluate(() => window.Sozo.App.session.flush());
  await sleep(500);
  assert.ok(account.log.some((r) => r.headers.authorization));
  for (const r of log.api) {
    if (r.url.includes('/api/auth/')) continue;
    assert.equal(r.headers.authorization, undefined, r.url);
    assert.equal(r.headers['x-sozo-profile'], undefined, r.url);
  }
  for (const r of seen) {
    const h = r.headers();
    if (!r.url().startsWith('https://apisozo.azamov.me/api/auth/')) assert.equal(h.authorization, undefined, r.url());
    assert.doesNotMatch(r.url(), /refresh-s|eyJ/);
  }
});

// The harness answers for the network, so the browser never asks for leave to send a token across origins.
// Here it does: the page is opened from a file, like on the TV, and the API is a real server on this machine
// that answers as sozo-backend's cors() does with CORS_ORIGIN unset.
test('a real browser lets a packaged page sign in and sync across origins', async () => {
  const account = createAccount({ interval: 1 });
  account.phone.watch(row(41, 1500));
  const preflights = [];
  const server = http.createServer((req, res) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    if (req.method === 'OPTIONS') {
      preflights.push([req.headers['access-control-request-method'], req.headers['access-control-request-headers']]);
      res.writeHead(204, { 'Access-Control-Allow-Methods': 'GET,HEAD,PUT,PATCH,POST,DELETE', Vary: 'Access-Control-Request-Headers', 'Access-Control-Allow-Headers': req.headers['access-control-request-headers'] || '' });
      res.end();
      return;
    }
    let body = '';
    req.on('data', (d) => { body += d; });
    req.on('end', () => {
      const out = account.handle({ method: req.method, path: req.url, headers: req.headers, body: body ? JSON.parse(body) : null });
      res.writeHead(out.status, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify(out.body));
    });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  const { page, context } = await openApp({
    init: `(function () { var open = XMLHttpRequest.prototype.open; XMLHttpRequest.prototype.open = function (m, u) {
      arguments[1] = u.replace('https://apisozo.azamov.me/api/auth/', 'http://127.0.0.1:${port}/auth/'); return open.apply(this, arguments); }; }());`
  });
  // Interception answers preflights by itself, so it ends once the catalogue has loaded.
  await waitFocus(page, /Title/);
  await context.unrouteAll({ behavior: 'ignoreErrors' });
  try {
    await page.evaluate(() => window.Sozo.App.push('signin', {}));
    await page.waitForSelector('.signin-code');
    account.phone.approve();
    await page.waitForFunction(() => /Phone title 41/.test(JSON.stringify(window.Sozo.App.store.continueList())), null, { timeout: 10000 });
    await page.evaluate(() => window.Sozo.App.store.toggleMyList({ provider: 'uzbeklar', url: 'https://uzbeklar.biz/7-t.html', title: 'X' }));
    for (let i = 0; i < 50 && !account.phone.favorites().length; i++) await sleep(100);
    assert.equal(account.phone.favorites().length, 1);
    await page.evaluate(() => window.Sozo.App.store.toggleMyList({ provider: 'uzbeklar', url: 'https://uzbeklar.biz/7-t.html', title: 'X' }));
    for (let i = 0; i < 50 && account.phone.favorites().length; i++) await sleep(100);
    assert.equal(account.phone.favorites().length, 0);
  } finally {
    server.closeAllConnections();
    server.close();
  }
  const asked = preflights.map((p) => p.join(' ')).join('\n');
  assert.match(asked, /^POST content-type$/m);
  assert.match(asked, /^DELETE authorization,content-type,x-sozo-profile$/m);
});
