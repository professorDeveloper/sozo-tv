'use strict';
// The account by remote alone, in the three languages: layout audit, then screenshots for looking at by eye.
const test = require('node:test');
const assert = require('node:assert');
const { openApp, closeBrowser, card, shot } = require('../browser/harness.js');
const { createAccount } = require('../fake-account.js');
const { K, key, keys, sleep, travelTo, invariants, waitFocus, focusInfo, auditLayout } = require('./lib.js');

test.after(closeBrowser);

const fidIs = (fid) => new Function('return function () { const l = document.querySelectorAll(".fc"); for (let i = 0; i < l.length; i++) if (l[i]._fid === ' + JSON.stringify(fid) + ' && l[i].offsetWidth) return l[i]; return null; };')();
const HOUSE = [{ name: 'Aziz', isDefault: true, color: '#1e88e5' }, { name: 'Muhammadyusuf Abdurahmonov', color: '#8e24aa', pin: '2580' }, { name: 'Lola', color: '#ffd54f' }, { name: 'Bolajon', isKids: true, color: '#66bb6a' }];

async function toTab(page, name) {
  for (let i = 0; i < 12; i++) {
    if (await page.evaluate(() => window.Sozo.App.topbar.el.contains(window.Sozo.Nav.current()))) break;
    await key(page, K.up, 150);
  }
  await travelTo(page, fidIs('tab-' + name));
  await key(page, K.ok, 250);
}

for (const locale of ['en-US', 'uz-UZ', 'ru-RU']) {
  const lang = locale.slice(0, 2);
  test('sign in, choose who watches, PIN, sign out by remote: ' + lang, { timeout: 120000 }, async () => {
    const account = createAccount({ interval: 1, profiles: HOUSE });
    for (let i = 0; i < 3; i++) account.phone.watch({ provider: 'uzbeklar', contentUrl: card(41 + i).contentUrl, title: 'Phone title ' + (41 + i), positionMs: 1500000, durationMs: 6000000 }, 'p2');
    account.phone.add({ provider: 'uzbeklar', contentUrl: card(50).contentUrl, title: 'Kept title' }, 'p2');
    account.phone.add({ provider: 'asilmedia', contentUrl: 'https://asilmedia.test/1', title: 'Phone only' }, 'p2');
    const { page, log, context } = await openApp({ account, locale, media: () => 'clip' });
    async function check(name) {
      await sleep(350);
      assert.deepEqual(await invariants(page), [], name + ' invariants');
      assert.deepEqual(await auditLayout(page), [], name + ' layout');
      await shot(page, 'acc-' + lang + '-' + name);
    }
    await waitFocus(page, /Title 5000/);
    await toTab(page, 'mylist');
    await check('mylist-guest');
    await toTab(page, 'settings');
    await check('settings-guest');
    await key(page, K.down);
    assert.equal((await focusInfo(page)).fid, 'account');
    await key(page, K.ok);
    await page.waitForSelector('.signin-code');
    await check('signin');
    account.phone.approve();
    await page.waitForSelector('.profile', { timeout: 15000 });
    await check('profiles');
    await key(page, K.right);
    await key(page, K.ok);
    await page.waitForSelector('.pin-pad');
    await check('pin');
    // 2 5 8 0 is one column down the middle of the pad.
    await key(page, K.right);
    await key(page, K.ok);
    for (let i = 0; i < 3; i++) { await key(page, K.down); await key(page, K.ok); }
    assert.equal((await focusInfo(page)).fid, 'pin-open');
    await check('pin-full');
    await key(page, K.ok);
    await page.waitForSelector('.settings');
    await check('settings-signed-in');
    await toTab(page, 'mylist');
    await page.waitForFunction(() => /Kept title/.test(document.body.textContent), null, { timeout: 8000 });
    await check('mylist');
    await toTab(page, 'home');
    await page.waitForFunction(() => /Phone title 43/.test(document.body.textContent), null, { timeout: 8000 });
    await keys(page, K.up, 3, 150);
    await travelTo(page, fidIs('tab-who'));
    await check('home-who');
    await key(page, K.ok);
    await page.waitForSelector('.profile');
    await key(page, K.back, 300);
    await toTab(page, 'settings');
    await key(page, K.down);
    await travelTo(page, fidIs('sign-out'));
    await key(page, K.ok, 300);
    await check('sign-out');
    await key(page, K.right);
    await key(page, K.ok, 400);
    await page.waitForFunction(() => window.Sozo.App.session.account.state() === 'guest', null, { timeout: 8000 });
    await sleep(300);
    assert.deepEqual(await invariants(page), []);
    assert.equal(account.sessions.size, 0);
    assert.deepEqual(log.errors.concat(log.consoleErrors), []);
    await context.close();
  });
}
