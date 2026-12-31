'use strict';
// Skipping what the source marked, and subtitles found online.
const test = require('node:test');
const assert = require('node:assert');
const { openApp, closeBrowser, pressCode, press, back, waitFocus, shot, card, sleep } = require('./harness.js');

test.after(closeBrowser);

const KEY = { ok: 13, left: 37, right: 39, up: 38, down: 40 };
const SRC = { quality: 'a', videoUrl: 'https://cdn.test/a.mp4', type: 'mp4' };
const SRT = (text) => '1\n00:00:00,000 --> 00:01:00,000\n' + text + '\n';
const FILM = { title: 'Inception', year: 2010 };

function routes(isSerial, media, extra) {
  const episodes = [1, 2].map((i) => ({ episode: i, label: 'Episode ' + i, mediaRef: 'ref' + i, season: 1 }));
  return Object.assign({
    home: () => ({ body: { provider: 'uzbeklar', banner: [], sections: [{ key: 'a', label: 'Row', items: [card(100, FILM)] }] } }),
    detail: (q) => ({ body: Object.assign({ provider: 'uzbeklar', contentUrl: q.get('url'), isSerial }, FILM) }),
    episodes: (q) => ({ body: Object.assign({ provider: 'uzbeklar', contentUrl: q.get('url'), isSerial, episodes, page: 1, totalPages: 1 }, isSerial ? {} : media('')) }),
    media: (q) => ({ body: media(q.get('ref')) })
  }, extra);
}

async function play(page) {
  await waitFocus(page, /Inception/);
  await press(page, 'Enter');
  await waitFocus(page, /Play|Resume/);
  await press(page, 'Enter');
  await playing(page, 0.3);
}
const playing = (page, min) => page.waitForFunction((m) => { const v = document.querySelector('video'); return v && !v.paused && v.currentTime > m; }, min, { timeout: 12000 });
const at = (page) => page.evaluate(() => document.querySelector('video').currentTime);
const seek = (page, t) => page.evaluate((x) => { document.querySelector('video').currentTime = x; }, t);
const shown = (page, sel) => page.evaluate((s) => { const e = document.querySelector(s); return !!e && e.offsetWidth > 0; }, sel);
const cue = (page, text) => page.waitForFunction((t) => { const e = document.querySelector('.pl-subs-text'); return e && e.textContent === t; }, text, { timeout: 8000 });

test('skip intro: OK jumps over it, the credits lead to the next episode, and an unmarked part offers nothing', async () => {
  const media = () => ({ videoSources: [SRC], skip: { intro: { start: 2, end: 20 }, outro: { start: 40, end: 60 } } });
  const { page, log, context } = await openApp({ routes: routes(true, media), media: () => 'clip' });
  await play(page);
  assert.equal(await shown(page, '.pl-skip'), false);
  await page.waitForFunction(() => (window.Sozo.Nav.current() || {}).textContent === 'Skip intro', null, { timeout: 8000 });
  await shot(page, 'skip-intro');
  await pressCode(page, KEY.ok);
  await playing(page, 20);
  assert.ok(await at(page) < 24);
  assert.equal(await shown(page, '.pl-skip'), false);
  assert.equal(await page.evaluate(() => document.querySelector('.player').classList.contains('controls-on')), false, 'the picture stays free');
  await seek(page, 41);
  await page.waitForFunction(() => (window.Sozo.Nav.current() || {}).textContent === 'Skip credits', null, { timeout: 8000 });
  await pressCode(page, KEY.ok);
  await waitFocus(page, /Play now/);
  assert.deepEqual(log.errors, []);
  await context.close();
});

test('skip intro: the offer goes by itself, OK pauses again, and it waits above the bar with the controls', async () => {
  const media = () => ({ videoSources: [SRC], skip: { intro: { start: 0, end: 55 } } });
  const { page, context } = await openApp({ routes: routes(false, media), media: () => 'clip', init: '' });
  await page.evaluate(() => { window.Sozo.Playback.TIMES.skipOffer = 1500; });
  await play(page);
  await page.waitForFunction(() => { const e = document.querySelector('.pl-skip'); return e.offsetWidth > 0; });
  await page.waitForFunction(() => { const e = document.querySelector('.pl-skip'); return e.offsetWidth === 0; }, null, { timeout: 8000 });
  await pressCode(page, KEY.ok);
  assert.equal(await page.evaluate(() => document.querySelector('video').paused), true);
  assert.equal(await shown(page, '.pl-skip'), true);
  assert.equal(await page.evaluate(() => window.Sozo.Nav.current()._fid), 'seek');
  await shot(page, 'skip-with-controls');
  await pressCode(page, KEY.up);
  await waitFocus(page, /Skip intro/);
  await pressCode(page, KEY.down);
  assert.equal(await page.evaluate(() => window.Sozo.Nav.current()._fid), 'seek');
  // Left and Right still move through the picture.
  await pressCode(page, KEY.right);
  await sleep(700);
  assert.ok(await at(page) > 5);
  await context.close();
});

const CINEMETA = JSON.stringify({ metas: [{ id: 'tt9', name: 'Inception Wars', releaseInfo: '2016' }, { id: 'tt1', name: 'Inception', releaseInfo: '2010' }] });
const FOUND = (q) => ({ body: { items: [
  { language: 'eng', label: 'English', file: 'https://subs.test/en-' + (q.get('episode') || 0) }, { language: 'fra', label: 'French', file: 'https://subs.test/fr' },
  { language: 'rus', label: 'Russian', file: 'https://subs.test/ru-' + (q.get('episode') || 0) }
] } });

async function openSubtitles(page) {
  await pressCode(page, KEY.up);
  await page.evaluate(() => window.Sozo.Nav.focus(Array.from(document.querySelectorAll('.pl-buttons .fc')).find((e) => e._fid === 'subtitles')));
  await pressCode(page, KEY.ok);
}

test('subtitles from the internet: found by title and year, chosen by remote, kept for the next episode', async () => {
  const media = () => ({ videoSources: [SRC] });
  const { page, log, context } = await openApp({
    routes: routes(true, media, { subtitles: FOUND }),
    media: (u) => (u.includes('cinemeta') ? { text: CINEMETA } : u.includes('subs.test') ? { text: SRT('Line of ' + u.split('/').pop()) } : 'clip')
  });
  await play(page);
  assert.equal(log.external.some((u) => /cinemeta/.test(u)), false, 'nobody is asked before the viewer wants it');
  await openSubtitles(page);
  await waitFocus(page, /Off/);
  await pressCode(page, KEY.down);
  await waitFocus(page, /Find online/);
  await pressCode(page, KEY.ok);
  await waitFocus(page, /^English$/);
  assert.equal(await page.evaluate(() => document.querySelector('.pl-panel-message').textContent), 'Inception');
  await shot(page, 'subtitles-online');
  const asked = log.api.filter((r) => /contents\/subtitles/.test(r.url)).map((r) => new URL(r.url).search);
  assert.deepEqual(asked, ['?id=tt1&type=tv&season=1&episode=1&want=en']);
  await pressCode(page, KEY.down);
  await pressCode(page, KEY.down);
  await waitFocus(page, /^Russian$/);
  await pressCode(page, KEY.ok);
  await cue(page, 'Line of ru-1');
  await waitFocus(page, /Subtitles/);
  await pressCode(page, KEY.left);
  await waitFocus(page, /Next/);
  await pressCode(page, KEY.ok);
  await cue(page, 'Line of ru-2');
  assert.deepEqual(log.errors, []);
  await context.close();
});

test('subtitles from the internet: nothing found and no answer are said, and Back leads to the film', async () => {
  let fail = true;
  const media = () => ({ videoSources: [SRC] });
  const { page, log, context } = await openApp({
    routes: routes(false, media, { subtitles: () => ({ body: { items: [] } }) }), locale: 'uz-UZ',
    media: (u) => (u.includes('cinemeta') ? (fail ? { text: 'no', status: 404 } : { text: CINEMETA }) : 'clip')
  });
  await waitFocus(page, /Inception/);
  await press(page, 'Enter');
  await waitFocus(page, /Ko'rish/);
  await press(page, 'Enter');
  await playing(page, 0.3);
  await openSubtitles(page);
  await pressCode(page, KEY.down);
  await waitFocus(page, /Internetdan topish/);
  await pressCode(page, KEY.ok);
  await page.waitForFunction(() => /Qidirib bo'lmadi/.test(document.querySelector('.pl-panel').textContent));
  await waitFocus(page, /Qayta/);
  fail = false;
  await pressCode(page, KEY.ok);
  await page.waitForFunction(() => /subtitr topilmadi/.test(document.querySelector('.pl-panel').textContent));
  await back(page);
  assert.equal(await shown(page, '.pl-panel'), false);
  assert.equal(await page.evaluate(() => window.Sozo.Player.isOpen()), true);
  assert.deepEqual(log.errors, []);
  await context.close();
});
