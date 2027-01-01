'use strict';
// Runs the real page in current Chromium with a mocked API. This is not Chromium 53 and not a TV.
const test = require('node:test');
const assert = require('node:assert');
const { TV_UA, RELAY, tvService, savedSource, scripts, openApp, closeBrowser, focusText, press, pressCode, back, waitFocus, shot, range, card, pagedSeries, savedEpisode, sleep, setHidden, keyEvent, cursorState } = require('./harness.js');

test.after(closeBrowser);

const onHome = (page) => waitFocus(page, /Title 5000/);
const count = (page, sel) => page.evaluate((s) => document.querySelectorAll(s).length, sel);
const hasText = (page, text) => page.evaluate((t) => document.getElementById('app').textContent.includes(t), text);
const noErrors = (log) => assert.deepEqual(log.errors, []);

test('boots to Home on the default source, with focus on the hero', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  assert.equal(await page.evaluate(() => window.Sozo.App.provider.id), 'uzbeklar');
  assert.ok(await count(page, '.hero') >= 1);
  assert.ok(await count(page, '.row') >= 8);
  await shot(page, '01-home');
  noErrors(log);
  await context.close();
});

test('a hero without a banner shows its poster to the side, not stretched', async () => {
  const { page, context } = await openApp({
    routes: { home: () => ({ body: { provider: 'uzbeklar', banner: range(5000, 2), sections: [] } }) }
  });
  await onHome(page);
  await page.waitForSelector('.hero-poster');
  assert.equal(await count(page, '.hero-img'), 0);
  await context.close();
});

test('only GETs, only safe headers, never the adult opt-in, and no adult cards', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  assert.ok(log.api.length >= 2);
  for (const r of log.api) {
    assert.equal(r.method, 'GET');
    assert.equal(r.headers['x-sozo-adult'], undefined);
    assert.equal(r.headers.authorization, undefined);
    assert.equal(/nsfw/i.test(r.url), false);
  }
  assert.equal(await hasText(page, 'XXX'), false);
  assert.equal(await hasText(page, 'Adult'), false);
  await context.close();
});

test('no input element exists anywhere, so the TV keyboard cannot open', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await page.keyboard.press('ArrowUp');
  await page.keyboard.press('ArrowRight');
  await page.keyboard.press('Enter');
  await page.waitForSelector('.key');
  assert.equal(await count(page, 'input,textarea,select,[contenteditable]'), 0);
  await context.close();
});

test('arrows move focus along a row and between rows, and rows remember their place', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Title 0/);
  await press(page, 'ArrowRight', 3);
  await waitFocus(page, /Title 3/);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Title 100/);
  await press(page, 'ArrowUp');
  await waitFocus(page, /Title 3/);
  await press(page, 'ArrowUp');
  await waitFocus(page, /Title 5000/);
  await press(page, 'ArrowUp');
  await waitFocus(page, /Home/);
  await context.close();
});

test('rows scroll with transform, and the DOM stays bounded on a long walk', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowDown');
  await press(page, 'ArrowRight', 12);
  const t = await page.evaluate(() => {
    const track = window.Sozo.Nav.current().parentNode;
    return track.style.transform;
  });
  assert.match(t, /translate3d\(-\d+px/);
  assert.equal(await page.evaluate(() => document.scrollingElement.scrollTop + document.getElementById('app').scrollTop), 0);
  for (let i = 0; i < 7; i++) await press(page, 'ArrowDown');
  assert.ok(await count(page, '.card') < 120, 'too many cards in the DOM: ' + await count(page, '.card'));
  await page.waitForTimeout(300);
  const r = await page.evaluate(() => {
    const c = window.Sozo.Nav.current().getBoundingClientRect();
    return { top: c.top, bottom: c.bottom };
  });
  assert.ok(r.top >= 124 && r.bottom <= 1080, 'focused card clears the top bar and the screen edge: ' + JSON.stringify(r));
  noErrors(log);
  await context.close();
});

test('fast key repeat never loses focus', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  const seen = await page.evaluate(async () => {
    const codes = [40, 39, 39, 39, 40, 40, 37, 38, 39, 39, 40, 40, 40, 40, 39, 38, 38, 38, 38, 38, 38, 37, 37, 37, 37, 40, 40, 40];
    let lost = 0;
    for (let round = 0; round < 12; round++) {
      for (const c of codes) {
        const e = new KeyboardEvent('keydown', { bubbles: true, cancelable: true });
        Object.defineProperty(e, 'keyCode', { get: () => c });
        document.dispatchEvent(e);
        const cur = window.Sozo.Nav.current();
        if (!cur || !document.documentElement.contains(cur) || !cur.classList.contains('is-focus')) lost++;
        await new Promise((r) => setTimeout(r, 12));
      }
    }
    return { lost, focused: document.querySelectorAll('.is-focus').length };
  });
  assert.equal(seen.lost, 0);
  assert.equal(seen.focused, 1, 'exactly one focused element');
  noErrors(log);
  await context.close();
});

test('End of a row stops, it does not jump to another row', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowLeft');
  await waitFocus(page, /Title 5000/);
  await press(page, 'ArrowRight', 3);
  await waitFocus(page, /Title 5003/);
  await press(page, 'ArrowRight');
  await waitFocus(page, /Title 5003/);
  await context.close();
});

test('Back on Home asks to exit; Stay keeps focus and Exit calls the platform', async () => {
  const { page, context } = await openApp({
    init: () => { window.webOS = { platformBack: () => { window.__exited = true; } }; }
  });
  await onHome(page);
  await back(page);
  assert.equal(await count(page, '.dialog'), 1);
  await waitFocus(page, /Stay/);
  await shot(page, '02-exit');
  await press(page, 'Enter');
  assert.equal(await count(page, '.dialog'), 0);
  await waitFocus(page, /Title 5000/);
  assert.equal(await page.evaluate(() => !!window.__exited), false);
  await back(page);
  await back(page);
  assert.equal(await count(page, '.dialog'), 0, 'Back closes the dialog');
  await back(page);
  await press(page, 'ArrowRight');
  await waitFocus(page, /Exit/);
  await press(page, 'Enter');
  assert.equal(await page.evaluate(() => window.__exited), true);
  await context.close();
});

test('a dialog traps focus and the pointer', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await back(page);
  await press(page, 'ArrowDown');
  await press(page, 'ArrowUp');
  await waitFocus(page, /Stay/);
  await page.mouse.move(200, 900);
  await page.mouse.click(200, 900);
  assert.equal(await count(page, '.dialog'), 1);
  await context.close();
});

test('detail shows the facts and Back returns to the same card', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowDown');
  await press(page, 'ArrowRight', 2);
  await waitFocus(page, /Title 2/);
  await press(page, 'Enter');
  await waitFocus(page, /Play/);
  for (const text of ['Detail of 2-t.html', 'Long description', 'A Director', 'Actor One', 'Drama, Comedy', '2024', '102 min']) {
    assert.ok(await hasText(page, text), text);
  }
  assert.equal(await hasText(page, 'null'), false);
  assert.ok(await count(page, '.fc') > 3);
  await shot(page, '03-detail-film');
  await back(page);
  await waitFocus(page, /Title 2/);
  noErrors(log);
  await context.close();
});

test('series: seasons switch episodes, and Play reaches the player with a clear request', async () => {
  const { page, log, context } = await openApp({
    init: () => {
      window.__captured = [];
      document.addEventListener('DOMContentLoaded', () => {
        window.Sozo.Player.play = (r) => { window.__captured.push(r); };
      });
    }
  });
  await onHome(page);
  await press(page, 'Enter');
  await waitFocus(page, /Play episode 1/);
  await shot(page, '04-detail-series');
  await press(page, 'ArrowDown');
  await waitFocus(page, /Season 1/);
  await press(page, 'ArrowRight');
  await waitFocus(page, /Season 2/);
  await press(page, 'Enter');
  await press(page, 'ArrowDown');
  await waitFocus(page, /Episode 1/);
  assert.equal(await page.evaluate(() => window.Sozo.Nav.current().parentNode.childNodes.length), 4, 'season 2 has 4 episodes');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  const req = await page.evaluate(() => window.__captured[0]);
  assert.equal(req.provider, 'uzbeklar');
  assert.equal(req.episode.mediaRef, 'uzbeklar:s2e2');
  assert.equal(req.envelope, null);
  assert.equal(req.isSerial, true);
  await waitFocus(page, /Episode 2/);
  noErrors(log);
  await context.close();
});

test('a film passes its envelope to the player and skips /media', async () => {
  const { page, log, context } = await openApp({
    init: () => {
      window.__captured = [];
      document.addEventListener('DOMContentLoaded', () => {
        window.Sozo.Player.play = (r) => { window.__captured.push(r); };
      });
    }
  });
  await onHome(page);
  await press(page, 'ArrowDown');
  await press(page, 'Enter');
  await waitFocus(page, /Play/);
  await press(page, 'Enter');
  const req = await page.evaluate(() => window.__captured[0]);
  assert.equal(req.isSerial, false);
  assert.equal(req.envelope.videoSources[0].videoUrl, 'https://cdn.test/a.mp4');
  assert.equal(req.episode, null);
  assert.equal(log.api.some((r) => r.url.includes('/media')), false);
  await context.close();
});

test('an adult detail page shows Not available and offers no Play', async () => {
  const { page, context } = await openApp({
    routes: { home: () => ({ body: { provider: 'uzbeklar', banner: [], sections: [{ key: 'a', label: 'A', items: [card(8888, { contentUrl: 'https://uzbeklar.biz/8888-t.html' })] }] } }) }
  });
  await waitFocus(page, /Title 8888/);
  await press(page, 'Enter');
  await waitFocus(page, /Back/);
  assert.ok(await hasText(page, 'Not available'));
  assert.equal(await hasText(page, 'Secret'), false);
  assert.equal(await hasText(page, 'Play'), false);
  await press(page, 'Enter');
  await waitFocus(page, /Title 8888/);
  await context.close();
});

test('My List: add from detail, shows on the tab, and survives reload', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowDown');
  await press(page, 'Enter');
  await waitFocus(page, /Play/);
  await press(page, 'ArrowRight');
  await waitFocus(page, /Add to My List/);
  await press(page, 'Enter');
  await waitFocus(page, /In My List/);
  await back(page);
  await page.waitForTimeout(100);
  await press(page, 'ArrowUp', 2);
  await waitFocus(page, /Home/);
  await press(page, 'ArrowRight', 3);
  await waitFocus(page, /My List/);
  await press(page, 'Enter');
  await waitFocus(page, /Detail of 0-t.html/);
  await shot(page, '05-mylist');
  await page.reload();
  await onHome(page);
  assert.equal(await page.evaluate(() => window.Sozo.App.store.myList().length), 1);
  await context.close();
});

test('My List empty state does not trap focus', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowUp');
  await press(page, 'ArrowRight', 3);
  await press(page, 'Enter');
  await page.waitForSelector('.mylist');
  await waitFocus(page, /My List/);
  assert.ok(await hasText(page, 'Your list is empty'));
  await press(page, 'ArrowLeft');
  await waitFocus(page, /Categories/);
  await back(page);
  await onHome(page);
  await context.close();
});

test('Continue Watching appears from saved progress and resumes', async () => {
  const { page, context } = await openApp({
    init: () => {
      localStorage.setItem('sozo.v1.continue', JSON.stringify([{ provider: 'uzbeklar', url: 'https://uzbeklar.biz/77-t.html', title: 'Half watched', thumbnail: '', year: '2020', isSerial: false, position: 600, duration: 1200 }]));
    }
  });
  await onHome(page);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Half watched/);
  assert.equal(await count(page, '.card-progress'), 1);
  await press(page, 'Enter');
  await waitFocus(page, /Resume from 10:00/);
  await context.close();
});

test('corrupt localStorage does not stop the app', async () => {
  const { page, log, context } = await openApp({
    init: () => {
      localStorage.setItem('sozo.v1.continue', '{oops');
      localStorage.setItem('sozo.v1.mylist', '[1,2');
      localStorage.setItem('sozo.v1.settings', 'nope');
    }
  });
  await onHome(page);
  noErrors(log);
  await context.close();
});

test('blocked localStorage does not stop the app', async () => {
  const { page, log, context } = await openApp({
    init: () => { Object.defineProperty(window, 'localStorage', { get() { throw new Error('denied'); } }); }
  });
  await onHome(page);
  noErrors(log);
  await context.close();
});

test('Home left open for hours takes in the new titles, and the viewer stays on the same card', async () => {
  let asked = 0;
  let list = [1, 2, 3, 4].map((n) => card(n));
  let down = false;
  const { page, log, context } = await openApp({
    init: 'var now = Date.now; window.__later = 0; Date.now = function () { return now.call(Date) + window.__later; };',
    routes: { home: () => { asked++; return down ? { status: 502, body: {} } : { body: { banner: [], sections: [{ key: 'a', label: 'New', items: list }] } }; } }
  });
  await waitFocus(page, /Title 1/);
  await press(page, 'ArrowRight', 2);
  await waitFocus(page, /Title 3/);
  list = [9, 1, 2, 3, 4].map((n) => card(n));
  const nextDay = async () => { await setHidden(page, true); await page.evaluate(() => { window.__later += 5 * 3600000; }); await setHidden(page, false); };
  await setHidden(page, true);
  await setHidden(page, false);
  await sleep(200);
  assert.equal(asked, 1, 'a short look at another app asks for nothing');
  down = true;
  await nextDay();
  await sleep(300);
  assert.equal(asked, 2);
  await waitFocus(page, /Title 3/);
  down = false;
  await nextDay();
  await page.waitForFunction(() => /Title 9/.test(document.body.textContent));
  await waitFocus(page, /Title 3/);
  // Also when the hours went by on a film's own screen.
  await press(page, 'Enter');
  await page.waitForSelector('.detail');
  list = [10, 9, 1, 2, 3, 4].map((n) => card(n));
  await page.evaluate(() => { window.__later += 5 * 3600000; });
  await back(page);
  await page.waitForFunction(() => /Title 10/.test(document.body.textContent));
  await waitFocus(page, /Title 3/);
  noErrors(log);
  await context.close();
});

test('source picker lists only allowed sources, marks health, remembers the choice', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowUp');
  await page.evaluate(() => window.Sozo.Nav.focus(window.Sozo.App.topbar.el.querySelector('.source-chip')));
  await press(page, 'Enter');
  await page.waitForSelector('.source-card');
  await waitFocus(page, /Uzbeklar/);
  const names = await page.evaluate(() => Array.from(document.querySelectorAll('.source-card .source-name')).map((n) => n.textContent));
  assert.equal(names.length, 14, 'off a TV, only the sources the API opens itself');
  assert.equal(names.some((n) => /thenkiri|Peertube|Internet Archive|nyaa/i.test(n)), false);
  assert.ok(/AnimeVost/.test(names[names.length - 1]), 'a down source sorts last');
  assert.ok(await hasText(page, 'May be unavailable'));
  assert.ok(await hasText(page, 'Status unknown'));
  assert.ok(await hasText(page, 'Working'));
  await shot(page, '06-sources');
  await press(page, 'ArrowRight');
  await waitFocus(page, /IDUB/);
  await press(page, 'Enter');
  await page.waitForFunction(() => window.Sozo.App.provider.id === 'idub');
  await page.reload();
  await page.waitForFunction(() => window.Sozo.App && window.Sozo.App.provider && window.Sozo.App.provider.id === 'idub');
  await context.close();
});

test('the list of sources does not wait for the health check, which marks it in place', async () => {
  let slow = null;
  const wait = () => new Promise((r) => { slow = r; });
  const answer = { body: { sources: { uzbeklar: { ok: true }, idub: { ok: false } } } };
  const { page, log, context } = await openApp({ routes: { 'providers/health': async () => { await wait(); return answer; } } });
  await onHome(page);
  await page.evaluate(() => window.Sozo.App.push('sources', {}));
  await page.waitForSelector('.source-card', { timeout: 3000 });
  assert.equal(await count(page, '.source-card .health-unknown'), await count(page, '.source-card'));
  await shot(page, '06b-sources-unchecked');
  await press(page, 'ArrowRight');
  await waitFocus(page, /IDUB/);
  const order = () => page.evaluate(() => Array.from(document.querySelectorAll('.source-card')).map((n) => n.querySelector('.source-name').textContent));
  const before = await order();
  slow();
  await page.waitForSelector('.source-card.is-down');
  assert.match(await focusText(page), /IDUB.*May be unavailable/);
  assert.equal(await count(page, '.source-card .health-ok'), 1);
  assert.deepEqual(await order(), before);
  noErrors(log);
  await context.close();
});

test('webOS: a poster the TV cannot load itself comes through its relay, and only then', async () => {
  const { page, log, context } = await openApp({ userAgent: TV_UA, init: tvService(0), brokenImages: (u) => u.startsWith('https://img.test/1') });
  await onHome(page);
  await page.evaluate(() => {
    const box = document.createElement('div');
    box.id = 'box';
    document.body.appendChild(box);
    ['1.jpg', '2.jpg'].forEach((n) => box.appendChild(window.Sozo.Dom.lazyImage('https://img.test/' + n, 'x', 0)));
  });
  await page.waitForFunction(() => document.querySelectorAll('#box img.x:not(.is-loading)').length === 2);
  assert.deepEqual(await page.evaluate(() => Array.from(document.querySelectorAll('#box img')).map((i) => i.src)), [RELAY + 'p?u=' + encodeURIComponent('https://img.test/1.jpg'), 'https://img.test/2.jpg']);
  noErrors(log);
  await context.close();
});

test('a poster that fails everywhere leaves its placeholder, with no end of tries', async () => {
  const { page, log, context } = await openApp({ userAgent: TV_UA, init: tvService(0), brokenImages: true });
  await onHome(page);
  await page.waitForFunction(() => window.Sozo.App.relabel.ready());
  await page.evaluate(() => { document.body.appendChild(Object.assign(document.createElement('div'), { id: 'box' })).appendChild(window.Sozo.Dom.lazyImage('https://img.test/zz.jpg', 'x', 0)); });
  await page.waitForFunction(() => !document.querySelector('#box img'));
  assert.equal(log.external.filter((u) => u.includes('zz.jpg')).length, 2);
  noErrors(log);
  await context.close();
});

test('a provider the API no longer offers falls back to the default', async () => {
  const { page, context } = await openApp({
    init: () => { localStorage.setItem('sozo.v1.settings', JSON.stringify({ provider: 'thenkiri' })); }
  });
  await onHome(page);
  assert.equal(await page.evaluate(() => window.Sozo.App.provider.id), 'uzbeklar');
  await context.close();
});

test('content arriving under the exit dialog waits, and takes focus when it closes', async () => {
  const { page, context } = await openApp({
    routes: { home: async () => { await sleep(1200); return { body: { provider: 'uzbeklar', banner: [], sections: [{ key: 'a', label: 'Row', items: range(1, 5) }] } }; } }
  });
  await page.waitForSelector('.tab, .topbar');
  await back(page);
  await waitFocus(page, /Stay/);
  await page.waitForSelector('.row .card', { timeout: 5000 });
  await sleep(200);
  assert.equal(await focusText(page), 'Stay');
  assert.equal(await count(page, '.dialog .is-focus'), 1);
  await shot(page, '02b-exit-over-late-home');
  await press(page, 'Enter');
  assert.equal(await count(page, '.dialog'), 0);
  await waitFocus(page, /Title 1/);
  await context.close();
});

test('Back during boot: the dialog keeps focus after providers and Home arrive', async () => {
  const { page, context } = await openApp({
    routes: { providers: async () => { await sleep(1000); return { body: require('./harness.js').fixture('providers') }; } }
  });
  await back(page);
  await waitFocus(page, /Stay/);
  await page.waitForSelector('.row .card', { timeout: 6000 });
  await sleep(200);
  assert.equal(await count(page, '.dialog .is-focus'), 1);
  assert.equal(await focusText(page), 'Stay');
  await press(page, 'ArrowRight');
  await waitFocus(page, /Exit/);
  await context.close();
});

const openSeries = async (page) => {
  await waitFocus(page, /Title 100|Saved series/);
  await press(page, 'Enter');
};
const screenEpisodes = (page) => page.evaluate(() => window.Sozo.App.screen.capture().episodes.length);

test('Play waits for a saved episode on a later page, then resumes it, and the place survives', async () => {
  const routes = pagedSeries(250, 100, async (p) => { if (p > 1) await sleep(900); });
  const { page, log, context } = await openApp({
    routes, media: () => 'clip',
    init: new Function("localStorage.setItem('sozo.v1.continue', " + JSON.stringify(savedEpisode(250, 20)) + ')')
  });
  await openSeries(page);
  await waitFocus(page, /Loading/);
  await shot(page, '05b-play-loading');
  await press(page, 'Enter');
  assert.equal(log.api.some((r) => r.url.includes('/media')), false, 'no fallback to episode 1');
  await page.waitForFunction(() => window.Sozo.Player.isOpen(), null, { timeout: 8000 });
  await page.waitForFunction(() => { const v = document.querySelector('video'); return v && v.currentSrc.includes('ref250.mp4'); }, null, { timeout: 8000 });
  await page.waitForFunction(() => document.querySelector('video').currentTime >= 19, null, { timeout: 8000 });
  await back(page);
  const e = await page.evaluate(() => window.Sozo.App.store.continueList()[0]);
  assert.equal(e.episode.mediaRef, 'ref250');
  await waitFocus(page, /Resume episode 250/);
  noErrors(log);
  await context.close();
});

test('a failed page with the saved episode on it never starts episode 1', async () => {
  let down = true;
  const routes = pagedSeries(250, 100, async (p) => (p === 2 && down ? { status: 404, body: { message: 'x' } } : null));
  const { page, log, context } = await openApp({
    routes, media: () => 'clip',
    init: new Function("localStorage.setItem('sozo.v1.continue', " + JSON.stringify(savedEpisode(150, 20)) + ')')
  });
  await openSeries(page);
  await page.waitForSelector('.detail-pages .btn');
  await waitFocus(page, /Try again/);
  await shot(page, '05c-play-retry');
  await press(page, 'Enter');
  await page.waitForSelector('.detail-pages .btn');
  assert.equal(await page.evaluate(() => window.Sozo.Player.isOpen()), false);
  assert.equal(log.api.some((r) => r.url.includes('/media')), false);
  down = false;
  await waitFocus(page, /Try again/);
  await press(page, 'Enter');
  await page.waitForFunction(() => window.Sozo.Player.isOpen(), null, { timeout: 8000 });
  await page.waitForFunction(() => { const v = document.querySelector('video'); return v && v.currentSrc.includes('ref150.mp4'); }, null, { timeout: 8000 });
  await context.close();
});

test('a finished episode at the end of a loaded page waits for the next page', async () => {
  const routes = pagedSeries(150, 100, async (p) => { if (p > 1) await sleep(500); });
  const { page, context } = await openApp({
    routes, init: new Function("localStorage.setItem('sozo.v1.continue', " + JSON.stringify(savedEpisode(100, 0, true)) + ')')
  });
  await openSeries(page);
  await waitFocus(page, /Loading/);
  await waitFocus(page, /Resume episode 101/);
  await context.close();
});

test('with nothing saved, Play is ready at once while later pages load', async () => {
  const routes = pagedSeries(250, 100, async (p) => { if (p > 1) await sleep(1500); });
  const { page, context } = await openApp({ routes });
  await openSeries(page);
  await waitFocus(page, /Play episode 1/);
  await context.close();
});

test('leaving a series mid-load picks the remaining pages up on return', async () => {
  const seen = [];
  const routes = pagedSeries(250, 100, async (p) => { seen.push(p); if (p === 2) await sleep(700); });
  const { page, log, context } = await openApp({ routes });
  await openSeries(page);
  await waitFocus(page, /Play episode 1/);
  await page.evaluate(() => window.Sozo.App.openDetail({ provider: 'uzbeklar', title: 'Other', contentUrl: 'https://uzbeklar.biz/200-t.html', slug: 't200' }, 'uzbeklar'));
  await waitFocus(page, /Play/);
  await back(page);
  await waitFocus(page, /Play episode 1/);
  await page.waitForFunction(() => window.Sozo.App.screen.capture().episodes.length === 250, null, { timeout: 6000 });
  assert.ok(seen.includes(3));
  noErrors(log);
  await context.close();
});

test('a later page that fails shows Retry after the list, and Retry carries on from there', async () => {
  let down = true;
  const seen = [];
  const routes = pagedSeries(250, 100, async (p) => {
    seen.push(p);
    return p === 2 && down ? { status: 404, body: { message: 'x' } } : null;
  });
  const { page, log, context } = await openApp({ routes });
  await openSeries(page);
  await page.waitForSelector('.detail-pages .btn');
  assert.equal(await hasText(page, 'Could not load the episodes'), true);
  assert.equal(await screenEpisodes(page), 100);
  assert.equal(seen.includes(3), false);
  await waitFocus(page, /Play episode 1/);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Episode 1/);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Try again/);
  await shot(page, '05d-pages-retry');
  down = false;
  await press(page, 'Enter');
  await waitFocus(page, /Episode 1/);
  await page.waitForFunction(() => window.Sozo.App.screen.capture().episodes.length === 250, null, { timeout: 6000 });
  assert.equal(await count(page, '.detail-pages .btn'), 0);
  noErrors(log);
  await context.close();
});

test('a later page bringing a new season keeps focus where the viewer is', async () => {
  const ep = (i, season) => ({ episode: i, label: 'Episode ' + i, mediaRef: 'ref' + i, season });
  const routes = pagedSeries(1, 1, async (p) => {
    if (p === 2) await sleep(1200);
    const list = [];
    for (let i = 1; i <= 20; i++) list.push(ep(i + (p - 1) * 20, p));
    return { body: { provider: 'uzbeklar', isSerial: true, episodes: list, page: p, totalPages: 2 } };
  });
  const { page, context } = await openApp({ routes });
  await openSeries(page);
  await waitFocus(page, /Play episode 1/);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Episode 1/);
  await press(page, 'ArrowRight', 3);
  await waitFocus(page, /Episode 4/);
  await page.waitForSelector('.season-chips');
  await waitFocus(page, /Episode 4/);
  assert.equal(await count(page, '.season-chips .is-selected'), 1);
  assert.match(await page.textContent('.season-chips .is-selected'), /Season 1/);
  await context.close();
});

test('coming back to Search: nothing found stays nothing found, and an unfinished search runs again', async () => {
  let hang = false;
  const { page, log, context } = await openApp({
    routes: { search: async (q) => {
      if (hang) await sleep(30000);
      return { body: { provider: 'uzbeklar', query: q.get('q'), items: [], page: 1, totalPages: 1 } };
    } }
  });
  await onHome(page);
  await openSearch(page);
  await press(page, 'Enter');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await page.waitForFunction(() => /Nothing found/.test(document.querySelector('.results').textContent), null, { timeout: 5000 });
  const leave = async () => {
    await press(page, 'ArrowUp');
    await waitFocus(page, /Search/);
    await press(page, 'ArrowLeft');
    await press(page, 'Enter');
    await onHome(page);
    await openSearch(page);
  };
  await leave();
  assert.equal(await page.textContent('.query'), 'ab');
  assert.match(await page.textContent('.results'), /Nothing found/);
  const before = log.api.filter((r) => r.url.includes('/search')).length;
  assert.equal(before, 1, 'no repeat request');
  hang = true;
  await page.evaluate(() => window.Sozo.Nav.focus(document.querySelectorAll('.key')[2]));
  await press(page, 'Enter');
  await page.waitForFunction(() => /\babc?\b/.test(document.querySelector('.query').textContent));
  await sleep(800);
  hang = false;
  await leave();
  await page.waitForFunction(() => /Nothing found/.test(document.querySelector('.results').textContent), null, { timeout: 5000 });
  assert.equal(await hasText(page, 'Type at least'), false);
  await context.close();
});

test('the current source leaving the live list drops every screen that holds its cards', async () => {
  let gone = false;
  const fixtureProviders = require('./harness.js').fixture('providers');
  const { page, log, context } = await openApp({
    routes: {
      providers: () => {
        if (!gone) return { body: fixtureProviders };
        return { body: Object.assign({}, fixtureProviders, { items: fixtureProviders.items.filter((p) => p.id !== 'uzbeklar') }) };
      }
    }
  });
  await onHome(page);
  await openSearch(page);
  await press(page, 'Enter');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await page.waitForSelector('.results .card');
  gone = true;
  await page.evaluate(() => window.Sozo.App.push('sources', {}));
  await page.waitForSelector('.source-card');
  const now = await page.evaluate(() => window.Sozo.App.provider.id);
  assert.notEqual(now, 'uzbeklar');
  assert.deepEqual(await page.evaluate(() => window.Sozo.App.router.names()), ['home', 'sources'], 'the viewer stays on the list');
  await back(page);
  await page.waitForFunction(() => window.Sozo.App.router.names().join() === 'home');
  await page.evaluate(() => window.Sozo.App.tab('search'));
  await page.waitForSelector('.key, .search');
  assert.equal(await count(page, '.results .card'), 0, 'no card of the old source');
  noErrors(log);
  await context.close();
});

const openSearch = async (page) => {
  await press(page, 'ArrowUp');
  await press(page, 'ArrowRight');
  await waitFocus(page, /Search/);
  await press(page, 'Enter');
  await page.waitForSelector('.key');
};

test('search types by remote, debounces, filters, and returns focus', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  await openSearch(page);
  await waitFocus(page, /^a$/);
  await press(page, 'Enter');
  assert.equal(await page.textContent('.query'), 'a');
  await press(page, 'ArrowRight');
  await waitFocus(page, /^b$/);
  await press(page, 'Enter');
  await press(page, 'Enter');
  assert.equal(log.api.filter((r) => r.url.includes('/search')).length, 0, 'still debounced');
  await page.waitForSelector('.results .card');
  assert.equal(log.api.filter((r) => r.url.includes('/search')).length, 1);
  assert.match(log.api.find((r) => r.url.includes('/search')).url, /q=abb/);
  assert.equal(await hasText(page, 'Hidden'), false);
  await shot(page, '07-search');
  for (let i = 0; i < 7; i++) await press(page, 'ArrowRight');
  await waitFocus(page, /Title 3000/);
  await press(page, 'ArrowLeft');
  assert.ok((await focusText(page)).length <= 2, 'back on the keyboard');
  noErrors(log);
  await context.close();
});

test('keyboard switches to Cyrillic and back, backspace edits the query', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await openSearch(page);
  for (let i = 0; i < 6; i++) await press(page, 'ArrowDown');
  await waitFocus(page, /АБВ/);
  await press(page, 'Enter');
  await waitFocus(page, /ABC/);
  assert.ok(await hasText(page, 'ж'));
  await shot(page, '08-search-cyrillic');
  await press(page, 'ArrowUp', 7);
  await page.evaluate(() => { const k = window.Sozo.Nav.current(); return k; });
  await press(page, 'ArrowUp');
  const lastKeys = await page.evaluate(() => {
    const keys = document.querySelectorAll('.key');
    window.Sozo.Nav.focus(keys[0]);
    return keys.length;
  });
  assert.ok(lastKeys > 40);
  await press(page, 'Enter');
  assert.equal(await page.textContent('.query'), 'а');
  await page.evaluate(() => {
    const keys = document.querySelectorAll('.key');
    window.Sozo.Nav.focus(keys[keys.length - 1]);
  });
  await press(page, 'Enter');
  assert.equal(await page.textContent('.query'), 'Type to search');
  await context.close();
});

test('a source without search says so and offers another source', async () => {
  const { page, context } = await openApp({ userAgent: TV_UA, init: tvService(0, savedSource('vidapi')) });
  await page.waitForFunction(() => window.Sozo.App && window.Sozo.App.provider);
  await page.waitForSelector('.row');
  await page.waitForTimeout(100);
  await press(page, 'ArrowUp');
  await waitFocus(page, /Home/);
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await page.waitForSelector('.status');
  assert.ok(await hasText(page, 'Search is not available'));
  await press(page, 'ArrowDown');
  await waitFocus(page, /Change source/);
  assert.equal(await count(page, '.key'), 0);
  await context.close();
});

test('vidapi shows no related row and no view-all card', async () => {
  const { page, context } = await openApp({ userAgent: TV_UA, init: tvService(0, savedSource('vidapi')) });
  await page.waitForSelector('.row');
  assert.equal(await count(page, '.card-more'), 0);
  await context.close();
});

test('view all pages through the grid and loads more near the end', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  await press(page, 'ArrowDown');
  await page.evaluate(() => {
    const col = window.Sozo.Nav.groupOf(window.Sozo.Nav.current());
    col.index = col.items.length - 1;
    col._window();
    window.Sozo.Nav.focus(col.nodes[col.index]);
  });
  await waitFocus(page, /View all/);
  await press(page, 'Enter');
  await waitFocus(page, /Title 7000/);
  assert.ok(await hasText(page, 'Row 0'));
  await shot(page, '09-listing');
  for (let i = 0; i < 3; i++) await press(page, 'ArrowDown');
  await page.waitForFunction(() => document.querySelectorAll('.col-grid').length === 1 && window.Sozo.Nav.groupOf(window.Sozo.Nav.current()).items.length === 48);
  assert.ok(log.api.some((r) => /category\/cat0\?provider=uzbeklar&page=2/.test(r.url)));
  noErrors(log);
  await context.close();
});

test('a failed next page keeps the grid and offers Retry that works', async () => {
  let fail = true;
  const { page, context } = await openApp({
    routes: {
      latest: (q) => {
        const p = Number(q.get('page'));
        if (p === 2 && fail) return { status: 404, body: { message: 'x' } };
        return { body: { provider: 'uzbeklar', items: range(6000 + (p - 1) * 24, 24), page: p, totalPages: 2 } };
      }
    }
  });
  await onHome(page);
  await press(page, 'ArrowUp');
  await press(page, 'ArrowRight', 2);
  await press(page, 'Enter');
  await waitFocus(page, /Categories|Latest/);
  await page.waitForSelector('.chip');
  await page.evaluate(() => {
    const chip = document.querySelector('.chip');
    window.Sozo.Nav.focus(chip);
  });
  await shot(page, '10-categories');
  await press(page, 'Enter');
  await waitFocus(page, /Title 6000/);
  for (let i = 0; i < 3; i++) await press(page, 'ArrowDown');
  await page.waitForSelector('.listing-footer .btn');
  assert.equal(await count(page, '.col-grid .card') > 0, true);
  fail = false;
  await page.evaluate(() => window.Sozo.Nav.focus(document.querySelector('.listing-footer .btn')));
  await press(page, 'Enter');
  await page.waitForFunction(() => window.Sozo.Nav.groupOf(window.Sozo.Nav.current()).items.length === 48);
  assert.equal(await count(page, '.listing-footer .btn'), 0);
  await context.close();
});

test('Home failure shows a friendly screen, never the backend text, and Retry works', async () => {
  let fail = true;
  const { page, context } = await openApp({
    routes: {
      home: () => (fail
        ? { status: 503, body: { message: 'Video topilmadi', code: 'SOURCE_REGION_LOCKED' } }
        : { body: { provider: 'uzbeklar', banner: range(5000, 2), sections: [] } })
    }
  });
  await waitFocus(page, /Try again/);
  assert.ok(await hasText(page, 'Not available in this region'));
  assert.equal(await hasText(page, 'topilmadi'), false);
  await shot(page, '11-error');
  fail = false;
  await press(page, 'Enter');
  await waitFocus(page, /Title 5000/);
  await context.close();
});

test('an error screen still lets the viewer leave', async () => {
  const { page, context } = await openApp({
    routes: { home: () => ({ status: 409, body: { code: 'SOURCE_RUNS_ON_DEVICE' } }) }
  });
  await waitFocus(page, /Try again/);
  assert.ok(await hasText(page, 'Not available on this TV'));
  await press(page, 'ArrowRight');
  await waitFocus(page, /Change source/);
  await press(page, 'ArrowUp');
  await waitFocus(page, /Home/);
  await context.close();
});

test('503 without a readable Retry-After retries once on its own', async () => {
  let calls = 0;
  const { page, context } = await openApp({
    routes: {
      home: () => {
        calls++;
        if (calls === 1) return { status: 503, headers: { 'retry-after': '3' }, body: { message: 'busy' } };
        return { body: { provider: 'uzbeklar', banner: range(5000, 2), sections: [] } };
      }
    }
  });
  await waitFocus(page, /Title 5000/);
  assert.equal(calls, 2);
  await context.close();
});

test('boot failure shows Retry, and nothing is shown from the shipped list alone', async () => {
  let fail = true;
  const { fixture } = require('./harness.js');
  const { page, context } = await openApp({
    routes: { providers: () => (fail ? { status: 400, body: { message: 'no' } } : { body: fixture('providers') }) }
  });
  await waitFocus(page, /Try again/);
  assert.equal(await page.evaluate(() => window.Sozo.App.providers.length), 0);
  fail = false;
  await press(page, 'Enter');
  await waitFocus(page, /Title 5000/);
  await context.close();
});

test('going offline shows a banner and a working retry', async () => {
  let down = false;
  const { page, context } = await openApp({
    routes: { detail: () => (down ? { abort: true } : { body: { provider: 'uzbeklar', title: 'Fine', contentUrl: 'x', isSerial: false } }) }
  });
  await onHome(page);
  down = true;
  await context.setOffline(true);
  await page.evaluate(() => window.dispatchEvent(new Event('offline')));
  assert.equal(await page.evaluate(() => document.getElementById('offline').style.display), '');
  await press(page, 'ArrowDown');
  await press(page, 'Enter');
  await waitFocus(page, /Try again/);
  assert.ok(await hasText(page, 'No internet connection'));
  down = false;
  await context.setOffline(false);
  await page.evaluate(() => window.dispatchEvent(new Event('online')));
  await page.waitForFunction(() => document.getElementById('offline').style.display === 'none');
  await waitFocus(page, /Play|Add to My List/);
  await context.close();
});

test('Magic Remote: hover moves focus, click activates, wheel scrolls', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  const box = await page.evaluate(() => {
    const r = document.querySelector('.row .card').getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2, title: document.querySelector('.row .card').textContent };
  });
  await page.mouse.move(box.x, box.y);
  await page.waitForTimeout(80);
  assert.equal(await focusText(page), box.title);
  assert.equal(await count(page, '.is-focus'), 1);
  await page.mouse.wheel(0, 100);
  await page.waitForTimeout(250);
  assert.notEqual(await focusText(page), box.title);
  await page.mouse.wheel(0, -100);
  await page.waitForTimeout(250);
  assert.equal(await focusText(page), box.title);
  await page.mouse.move(box.x + 1, box.y);
  await page.mouse.down();
  await page.mouse.up();
  await waitFocus(page, /Play|Add to My List/);
  await context.close();
});

test('one press that delivers key and click opens one screen, not two', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await page.evaluate(() => {
    const el = window.Sozo.Nav.current();
    const e = new KeyboardEvent('keydown', { bubbles: true, cancelable: true });
    Object.defineProperty(e, 'keyCode', { get: () => 13 });
    document.dispatchEvent(e);
    el.dispatchEvent(new MouseEvent('click', { bubbles: true }));
  });
  await page.waitForFunction(() => window.Sozo.App.router.depth() >= 2);
  assert.deepEqual(await page.evaluate(() => window.Sozo.App.router.names()), ['home', 'detail']);
  await context.close();
});

test('a mousemove that did not move, or from a hidden pointer, leaves focus alone', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  const box = await page.evaluate(() => {
    const r = document.querySelector('.row .card').getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  });
  await page.mouse.move(box.x, box.y);
  await page.waitForTimeout(80);
  const first = await focusText(page);
  await press(page, 'ArrowRight');
  const second = await focusText(page);
  assert.notEqual(second, first);
  const fake = (x, y) => page.evaluate(([cx, cy]) => {
    document.elementFromPoint(cx, cy).dispatchEvent(new MouseEvent('mousemove', { bubbles: true, clientX: cx, clientY: cy }));
  }, [x, y]);
  await fake(box.x, box.y);
  assert.equal(await focusText(page), second, 'same coordinates');
  await cursorState(page, false);
  await fake(box.x + 2, box.y + 2);
  assert.equal(await focusText(page), second, 'hidden pointer');
  await cursorState(page, true);
  await fake(box.x + 4, box.y + 4);
  assert.notEqual(await focusText(page), second, 'a real move still takes focus');
  await context.close();
});

test('pointer showing: a press acts where the pointer is, not on the focus', async () => {
  const { page, context } = await openApp({ routes: pagedSeries(2, 2) });
  await waitFocus(page, /Title 100/);
  await cursorState(page, true);
  await keyEvent(page, 'keydown', 13);
  await page.mouse.click(1000, 1060);
  await keyEvent(page, 'keyup', 13);
  await sleep(700);
  assert.deepEqual(await page.evaluate(() => window.Sozo.App.router.names()), ['home'], 'a click on nothing does nothing');
  await context.close();
});

test('state unknown: a long press acts once on the key, and its late click is dropped', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await keyEvent(page, 'keydown', 13);
  await page.waitForFunction(() => window.Sozo.App.router.depth() === 2);
  await waitFocus(page, /Play|Add to My List/);
  await sleep(500);
  await keyEvent(page, 'keyup', 13);
  await page.evaluate(() => window.Sozo.Nav.current().click());
  await sleep(200);
  assert.equal(await page.evaluate(() => window.Sozo.Player.isOpen()), false);
  assert.deepEqual(await page.evaluate(() => window.Sozo.App.router.names()), ['home', 'detail']);
  await context.close();
});

test('cursorStateChange hides and shows the pointer state', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await page.evaluate(() => document.dispatchEvent(new CustomEvent('cursorStateChange', { detail: { visibility: false } })));
  assert.equal(await count(page, '#app.pointer-hidden'), 1);
  await page.evaluate(() => document.dispatchEvent(new CustomEvent('cursorStateChange', { detail: { visibility: true } })));
  assert.equal(await count(page, '#app.pointer-hidden'), 0);
  await context.close();
});

test('broken images leave the titled placeholder, and no error escapes', async () => {
  const { page, log, context } = await openApp({ brokenImages: true });
  await onHome(page);
  await page.waitForTimeout(400);
  assert.equal(await count(page, '.card-frame img'), 0, 'failed images are removed');
  assert.ok(await count(page, '.card-ph-title') > 0);
  await shot(page, '12-broken-images');
  noErrors(log);
  await context.close();
});

test('nothing but the mocked API and image hosts is contacted', async () => {
  const { page, log, context } = await openApp();
  await onHome(page);
  await page.waitForTimeout(300);
  for (const u of log.external) assert.match(u, /^https:\/\/img\.test\//);
  await context.close();
});

test('Settings changes the language at once and keeps it; TV language is the default', async () => {
  const { page, context } = await openApp({ locale: 'uz-UZ' });
  await waitFocus(page, /Title 5000/);
  assert.ok(await hasText(page, 'Bosh sahifa'));
  await press(page, 'ArrowUp');
  await press(page, 'ArrowRight', 4);
  await waitFocus(page, /Sozlamalar/);
  await press(page, 'Enter');
  await press(page, 'ArrowDown', 2);
  await shot(page, '13-settings');
  assert.match(await focusText(page), /Televizor tili|English|O'zbekcha|Русский/);
  await press(page, 'ArrowRight', 3);
  await waitFocus(page, /Русский/);
  await press(page, 'Enter');
  await waitFocus(page, /Русский/);
  assert.ok(await hasText(page, 'Настройки'));
  await page.reload();
  await waitFocus(page, /Title 5000/);
  assert.ok(await hasText(page, 'Главная'));
  await context.close();
});

test('Clear history asks first, then empties it', async () => {
  const { page, context } = await openApp({
    init: () => {
      if (!sessionStorage.getItem('seeded')) {
        sessionStorage.setItem('seeded', '1');
        localStorage.setItem('sozo.v1.continue', JSON.stringify([{ provider: 'uzbeklar', url: 'u', title: 'Half', position: 60, duration: 100 }]));
      }
    }
  });
  await onHome(page);
  await page.evaluate(() => window.Sozo.App.tab('settings'));
  await page.waitForSelector('.settings');
  await page.evaluate(() => {
    const list = document.querySelectorAll('.btn');
    for (let i = 0; i < list.length; i++) if (list[i]._fid === 'clear-history') window.Sozo.Nav.focus(list[i]);
  });
  await press(page, 'Enter');
  await waitFocus(page, /Cancel/);
  await press(page, 'Enter');
  assert.equal(await page.evaluate(() => window.Sozo.App.store.continueList().length), 1);
  await waitFocus(page, /Clear watch history/);
  await press(page, 'Enter');
  await waitFocus(page, /Cancel/);
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  assert.equal(await page.evaluate(() => window.Sozo.App.store.continueList().length), 0);
  await waitFocus(page, /Done/);
  await context.close();
});

test('tab state is kept when coming back', async () => {
  const { page, context } = await openApp();
  await onHome(page);
  await openSearch(page);
  await press(page, 'Enter');
  await press(page, 'ArrowRight');
  await press(page, 'Enter');
  await page.waitForSelector('.results .card');
  await press(page, 'ArrowUp');
  await waitFocus(page, /Search/);
  await press(page, 'ArrowLeft');
  await press(page, 'Enter');
  await onHome(page);
  await openSearch(page);
  assert.equal(await page.textContent('.query'), 'ab');
  assert.ok(await count(page, '.results .card') > 0);
  await context.close();
});

test('live source renders channels and opens without a poster row', async () => {
  const live = { provider: 'worldlivetv', banner: [{ provider: 'worldlivetv', title: 'Channel A', contentUrl: 'worldlivetv:a', thumbnail: 'https://img.test/a.png' }], sections: [{ key: 'row-0', label: 'News', viewAll: { type: 'category', slug: 'row-0' }, items: [{ provider: 'worldlivetv', title: 'Channel A', contentUrl: 'worldlivetv:a', thumbnail: 'https://img.test/a.png' }] }] };
  const { page, log, context } = await openApp({
    init: () => { localStorage.setItem('sozo.v1.settings', JSON.stringify({ provider: 'worldlivetv' })); },
    routes: {
      home: () => ({ body: live }),
      detail: () => ({ body: { provider: 'worldlivetv', title: 'Channel A', contentUrl: 'worldlivetv:a', isSerial: false } }),
      episodes: () => ({ body: { provider: 'worldlivetv', isSerial: false, episodes: [{ episode: 1, mediaRef: 'm', label: 'Live' }], videoSources: [{ videoUrl: 'https://l.test/a.m3u8', type: 'hls' }] } })
    }
  });
  await waitFocus(page, /Channel A/);
  assert.equal(await count(page, '.card-wide'), 1);
  assert.equal(await count(page, '.card-more'), 0, 'live has no view-all');
  assert.equal(await count(page, '.hero'), 0, 'logos are too small for a hero');
  await shot(page, '14-live');
  await press(page, 'Enter');
  await waitFocus(page, /Watch live/);
  assert.equal(await hasText(page, 'Add to My List'), false);
  noErrors(log);
  await context.close();
});

test('a smaller window scales the 1920 canvas and stays navigable', async () => {
  const { page, context } = await openApp();
  await page.setViewportSize({ width: 1280, height: 720 });
  await onHome(page);
  assert.match(await page.evaluate(() => document.getElementById('app').style.transform), /scale\(0\.66/);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Title 0/);
  await pressCode(page, 39);
  await waitFocus(page, /Title 1/);
  await context.close();
});

test('on a TV the source chosen last opens even when the relay answers late', async () => {
  const { page, log, context } = await openApp({ userAgent: TV_UA, init: tvService(900, savedSource('vidapi')) });
  await page.waitForSelector('.row');
  assert.equal(await page.evaluate(() => window.Sozo.App.provider.id), 'vidapi');
  noErrors(log);
  await context.close();
});

test('sources that need their script are hidden where it cannot run, and nothing waits for them', async () => {
  const seen = (page) => page.evaluate(() => window.Sozo.App.providers.map((p) => p.id));
  const tv = await openApp({ userAgent: TV_UA, init: tvService(0) });
  await onHome(tv.page);
  assert.ok((await seen(tv.page)).includes('vidapi') && (await seen(tv.page)).includes('rutube'));
  await tv.context.close();
  const old = await openApp({ userAgent: TV_UA, init: tvService(0, savedSource('vidapi') + 'delete window.Worker;') });
  await onHome(old.page);
  assert.equal(await old.page.evaluate(() => window.Sozo.App.provider.id), 'uzbeklar');
  assert.equal((await seen(old.page)).some((id) => id === 'vidapi' || id === 'rutube'), false);
  await old.context.close();
  const desktop = await openApp();
  await onHome(desktop.page);
  assert.equal((await seen(desktop.page)).some((id) => id === 'vidapi' || id === 'rutube'), false);
  await desktop.context.close();
});

test('a relay that comes up after the first screen adds its sources without moving the viewer', async () => {
  const { page, context } = await openApp({ userAgent: TV_UA, init: tvService(7500) });
  await waitFocus(page, /Title 5000/);
  const has = () => page.evaluate(() => window.Sozo.App.isVisible('vidapi'));
  assert.equal(await has(), false);
  await press(page, 'ArrowDown');
  await waitFocus(page, /Title 0/);
  await page.waitForFunction(() => window.Sozo.App.isVisible('vidapi'), null, { timeout: 8000 });
  await waitFocus(page, /Title 0/);
  await context.close();
});

test('a source chosen earlier opens after all when the relay is slow, unless the viewer is already busy', async () => {
  const at = (page) => page.evaluate(() => window.Sozo.App.provider.id);
  const idle = await openApp({ userAgent: TV_UA, init: tvService(7000, savedSource('vidapi')) });
  await waitFocus(idle.page, /Title 5000/);
  assert.equal(await at(idle.page), 'uzbeklar');
  await idle.page.waitForFunction(() => window.Sozo.App.provider.id === 'vidapi', null, { timeout: 8000 });
  await idle.page.waitForSelector('.home .row .card');
  noErrors(idle.log);
  await idle.context.close();
  const busy = await openApp({ userAgent: TV_UA, init: tvService(7000, savedSource('vidapi')) });
  await waitFocus(busy.page, /Title 5000/);
  await press(busy.page, 'Enter');
  await busy.page.waitForSelector('.detail-actions .btn-primary');
  await busy.page.waitForFunction(() => window.Sozo.App.isVisible('vidapi'), null, { timeout: 8000 });
  assert.equal(await at(busy.page), 'uzbeklar');
  assert.equal(await count(busy.page, '.detail'), 1);
  await busy.context.close();
});

test('a default source that is down gives way to a working one, but a chosen one stays', async () => {
  const down = {
    'providers/health': () => ({ body: { sources: { uzbeklar: { ok: false }, idub: { ok: true } } } }),
    home: (q) => ({ body: { banner: [], sections: [{ key: 'a', label: 'Row', items: [card(1, { provider: q.get('provider'), title: 'From ' + q.get('provider') })] }] } })
  };
  const fresh = await openApp({ routes: down });
  await waitFocus(fresh.page, /From idub/);
  assert.equal(await fresh.page.evaluate(() => window.Sozo.App.store.getSetting('provider', null)), null, 'nothing is chosen for the viewer');
  assert.equal(await fresh.page.evaluate(() => window.Sozo.App.router.depth()), 1);
  noErrors(fresh.log);
  await fresh.context.close();
  const chosen = await openApp({ routes: down, init: savedSource('uzbeklar') });
  await chosen.page.waitForFunction(() => !!window.Sozo.App.health);
  await waitFocus(chosen.page, /From uzbeklar/);
  assert.equal(await chosen.page.evaluate(() => window.Sozo.App.provider.id), 'uzbeklar');
  await chosen.context.close();
});

test('a device source fills Home, View all and Detail from its script, through the relay', async () => {
  const script = `var Provider = {
    getHome: function () { return dartFetch({ url: 'https://site.test/home', headers: { Referer: 'https://site.test/' } }).then(function (r) {
      return { sections: [{ key: 'row-0', label: 'From the script', viewAll: { type: 'category', slug: 'row-0' }, items: r.data.map(function (t, i) { return { provider: 'rutube', title: t, contentUrl: 'rutube:' + i, thumbnail: null }; }) }] }; }); },
    getCategory: function () { return Promise.resolve({ items: [{ provider: 'rutube', title: 'Listed', contentUrl: 'rutube:9' }], page: 1, totalPages: 1 }); },
    getDetail: function (u) { return Promise.resolve({ provider: 'rutube', title: 'Detail ' + u, contentUrl: u, isSerial: false, related: [] }); },
    getEpisodes: function (u) { return Promise.resolve({ isSerial: false, episodes: [{ episode: 1, label: 'Play', mediaRef: 'm' }] }); }
  };`;
  const { page, log, context } = await openApp({
    userAgent: TV_UA, init: tvService(0, savedSource('rutube')), routes: scripts({ rutube: script }),
    media: (u) => (u === RELAY + 'f' ? { text: JSON.stringify({ status: 200, url: 'https://site.test/home', headers: { 'content-type': 'application/json' }, data: '["First film","Bad XXX film","Second film"]' }) } : null)
  });
  await waitFocus(page, /First film/);
  assert.equal(await hasText(page, 'From the script'), true);
  assert.equal(await hasText(page, 'Bad XXX film'), false, 'the 18+ filter covers scripts too');
  await press(page, 'Enter');
  await waitFocus(page, /Play/);
  assert.equal(await hasText(page, 'Detail rutube:0'), true);
  assert.equal(log.api.some((r) => /contents\/(home|detail|episodes)/.test(r.url)), false, 'the server was not asked');
  assert.equal(log.external.some((u) => u.includes('site.test')), false, 'the page itself never calls the site');
  noErrors(log);
  await context.close();
});

test('a source script cannot reach the network by itself, however it looks for a way', async () => {
  const names = ['fetch', 'XMLHttpRequest', 'WebSocket', 'WebSocketStream', 'WebTransport', 'EventSource', 'importScripts', 'Worker', 'indexedDB', 'caches', 'BroadcastChannel'];
  const script = `var Provider = { resolveMedia: function (list) {
    var open = list.split(',').filter(function (n) {
      delete self[n];
      for (var o = self; o; o = Object.getPrototypeOf(o)) { var d = Object.getOwnPropertyDescriptor(o, n); if (d && (d.value || d.get)) return true; }
      return typeof self[n] !== 'undefined';
    });
    return Promise.resolve({ videoSources: [1], open: open });
  } };`;
  const { page, context } = await openApp({ userAgent: TV_UA, init: tvService(0), routes: scripts({ rutube: script }) });
  await onHome(page);
  assert.deepEqual(await page.evaluate((list) => new Promise((done) => window.Sozo.App.api.media('rutube', list, 'sub', (err, d) => done(err || d.open))), names.join(',')), []);
  await context.close();
});

test('a film the source has no video for says so, with its reason but never a bare code', async () => {
  const answer = (why) => ({ routes: { episodes: () => ({ body: { isSerial: false, videoSources: [], episodes: [], playable: false, playableReason: why } }) } });
  const coded = await openApp(answer('SOURCE_NO_PLAYER'));
  await onHome(coded.page);
  await press(coded.page, 'Enter');
  await coded.page.waitForSelector('.detail-inline:not(.detail-loading)', { timeout: 12000 });
  assert.equal(await coded.page.textContent('.detail-inline'), 'This source has no video for this title. Try another source.');
  await shot(coded.page, 'no-video');
  await coded.context.close();
  const told = await openApp(answer('tioanime: every mirror of this episode is gone'));
  await onHome(told.page);
  await press(told.page, 'Enter');
  await told.page.waitForSelector('.detail-inline .status-reason', { timeout: 12000 });
  assert.equal(await told.page.textContent('.status-reason'), 'The source said: Every mirror of this episode is gone');
  await told.context.close();
});

test('when a source answers with a reason, Home and the episode list show it', async () => {
  const home = await openApp({ routes: { home: () => ({ status: 502, body: { message: 'uzbeklar: the site is closed for repairs until Monday' } }) } });
  await home.page.waitForSelector('.status-error', { timeout: 12000 });
  assert.equal(await home.page.textContent('.status-reason'), 'The source said: The site is closed for repairs until Monday');
  assert.equal(await hasText(home.page, 'The source could not open this'), true);
  await shot(home.page, 'reason-home');
  await home.context.close();
  const list = await openApp({ locale: 'uz-UZ', routes: { episodes: () => ({ status: 502, body: { message: 'This film was taken down by its owner.' } }) } });
  await onHome(list.page);
  await press(list.page, 'Enter');
  await list.page.waitForSelector('.detail-inline .status-reason', { timeout: 12000 });
  assert.equal(await list.page.textContent('.status-reason'), "Bu endi manbada yo'q.");
  await shot(list.page, 'reason-episodes');
  await list.context.close();
  const plain = await openApp({ routes: { home: () => ({ status: 502, body: { message: 'Bad gateway' } }) } });
  await plain.page.waitForSelector('.status-error', { timeout: 12000 });
  assert.equal(await count(plain.page, '.status-reason'), 0);
  assert.equal(await hasText(plain.page, 'Temporarily unavailable'), true);
  await plain.context.close();
});
