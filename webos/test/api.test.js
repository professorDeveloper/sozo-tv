'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { Api, I18n, fixture } = require('./helper.js');

function harness(script) {
  const calls = [];
  const timers = [];
  let online = true;
  function FakeXhr() {
    this.headers = {};
    calls.push(this);
  }
  FakeXhr.prototype.open = function (m, url) { this.method = m; this.url = url; };
  FakeXhr.prototype.setRequestHeader = function (k, v) { this.headers[k] = v; };
  FakeXhr.prototype.abort = function () { this.aborted = true; };
  FakeXhr.prototype.getAllResponseHeaders = function () { return this.rawHeaders || ''; };
  FakeXhr.prototype.send = function () {
    const step = script[calls.length - 1];
    if (!step) return;
    if (step.hang) return;
    if (step.error) { this.onerror(); return; }
    this.status = step.status || 200;
    this.responseText = step.text !== undefined ? step.text : JSON.stringify(step.body || {});
    this.rawHeaders = step.retryAfter !== undefined ? 'content-type: x\r\nRetry-After: ' + step.retryAfter + '\r\n' : 'content-type: x\r\n';
    this.onload();
  };
  const api = Api.create({
    xhr: () => new FakeXhr(),
    setTimeout: (f, t) => { timers.push({ f, t }); return timers.length - 1; },
    clearTimeout: (id) => { if (timers[id]) timers[id].cleared = true; },
    isOnline: () => online
  });
  return {
    api, calls, timers,
    setOnline: (v) => { online = v; },
    flush: (limit = 10) => {
      for (let i = 0; i < limit; i++) {
        const t = timers.find((x) => !x.cleared && !x.ran && x.t < 30000);
        if (!t) return;
        t.ran = true;
        t.f();
      }
    },
    fireTimeout: () => {
      const t = timers.find((x) => !x.cleared && !x.ran && x.t >= 30000);
      if (t) { t.ran = true; t.f(); }
    }
  };
}

const get = (h) => new Promise((resolve) => h.api.home('uzbeklar', (err, data) => resolve({ err, data })));

test('builds GET urls under /contents with only safe headers', async () => {
  const h = harness([{ body: { ok: 1 } }]);
  const { data } = await get(h);
  assert.deepEqual(data, { ok: 1 });
  assert.equal(h.calls[0].method, 'GET');
  assert.equal(h.calls[0].url, 'https://apisozo.azamov.me/api/contents/home?provider=uzbeklar');
  assert.deepEqual(Object.keys(h.calls[0].headers).sort(), ['Accept', 'Accept-Language']);
});

test('the adult opt-in can never be sent', () => {
  const url = Api.buildUrl('b', 'home', { provider: 'p', nsfw: 1, NSFW: 1, adult: 1 });
  assert.equal(url, 'b/contents/home?provider=p');
  const src = require('fs').readFileSync(require('path').join(__dirname, '..', 'js', 'lib', 'api.js'), 'utf8');
  assert.equal(/x-sozo-adult/i.test(src), false);
});

test('query values are encoded', () => {
  assert.equal(Api.buildUrl('b', 'search', { q: 'a b&c=д', page: 1, none: null }), 'b/contents/search?q=a%20b%26c%3D%D0%B4&page=1');
});

test('Retry-After parsing', () => {
  assert.equal(Api.parseRetryAfter('3'), 3);
  assert.equal(Api.parseRetryAfter(' 10 '), 10);
  assert.equal(Api.parseRetryAfter(null), null);
  assert.equal(Api.parseRetryAfter('soon'), null);
  assert.equal(Api.parseRetryAfter('Thu, 05 Nov 2026 06:44:29 GMT', Date.parse('Thu, 05 Nov 2026 06:44:19 GMT')), 10);
});

test('retry policy', () => {
  const http = (status, code, retryAfter = null) => ({ kind: 'http', status, code: code || null, retryAfter });
  assert.equal(Api.retryDelay({ kind: 'offline' }), null);
  assert.equal(Api.retryDelay({ kind: 'network' }), 800);
  assert.equal(Api.retryDelay({ kind: 'timeout' }), 800);
  assert.equal(Api.retryDelay({ kind: 'badData' }), 800);
  assert.equal(Api.retryDelay(http(429, null, 0)), 500);
  assert.equal(Api.retryDelay(http(429, null, 3)), 3000);
  assert.equal(Api.retryDelay(http(429, null, 5)), 5000);
  assert.equal(Api.retryDelay(http(429, null, 6)), null);
  assert.equal(Api.retryDelay(http(503, null, 10)), null);
  assert.equal(Api.retryDelay(http(503)), 3000, 'header hidden by CORS');
  assert.equal(Api.retryDelay(http(503, 'SOURCE_REGION_LOCKED')), null);
  assert.equal(Api.retryDelay(http(503, 'ROUTE_TIMEOUT')), null);
  assert.equal(Api.retryDelay(http(502)), 1000);
  assert.equal(Api.retryDelay(http(404)), null);
  assert.equal(Api.retryDelay(http(400)), null);
  assert.equal(Api.retryDelay(http(409, 'SOURCE_RUNS_ON_DEVICE')), null);
});

test('error table from the contract', () => {
  const cases = [
    [{ kind: 'offline' }, 'err.offline'], [{ kind: 'timeout' }, 'err.timeout'], [{ kind: 'network' }, 'err.network'], [{ kind: 'badData' }, 'err.badData'],
    [{ kind: 'adult' }, 'err.notAvailable'],
    [{ kind: 'http', status: 400 }, 'err.request'], [{ kind: 'http', status: 404 }, 'err.notFound'],
    [{ kind: 'http', status: 409, code: 'SOURCE_RUNS_ON_DEVICE' }, 'err.device'], [{ kind: 'http', status: 426, code: 'APP_UPDATE_REQUIRED' }, 'err.device'],
    [{ kind: 'http', status: 428 }, 'err.device'], [{ kind: 'http', status: 410, code: 'SOURCE_REMOVED' }, 'err.gone'],
    [{ kind: 'http', status: 429 }, 'err.rate'], [{ kind: 'http', status: 451, code: 'GEO_BLOCKED' }, 'err.region'],
    [{ kind: 'http', status: 503, code: 'SOURCE_REGION_LOCKED' }, 'err.region'], [{ kind: 'http', status: 503 }, 'err.unavailable'],
    [{ kind: 'http', status: 418 }, 'err.generic'], [null, 'err.generic']
  ];
  for (const [err, key] of cases) assert.equal(Api.errorKey(err), key);
});

test('a source\'s own reason is read as one plain sentence', () => {
  const cases = [
    ['vidsrcbuzz: source answered HTTP 403', 'Source answered HTTP 403'],
    ['SOURCE_REFUSED: VixSrc refused this device or network. Try another source.', 'VixSrc refused this device or network. Try another source.'],
    ['<b>Blocked</b> in your country,\n see https://a.test/why?x=1', 'Blocked in your country, see'],
    ['VSMOV: the API answered 502', 'VSMOV: the API answered 502']
  ];
  for (const [raw, text] of cases) assert.equal(Api.reasonText(raw), text);
  const long = Api.reasonText('word '.repeat(100));
  assert.ok(long.length <= 181 && /word\u2026$/.test(long), long);
});

test('what explains nothing to a viewer is not shown as a reason', () => {
  for (const raw of [undefined, null, 5, ['a sentence in a list'], '', 'x', 'Hech narsa topilmadi', 'Video topilmadi', 'Internal server error', 'Not Found.', 'SOURCE_NO_PLAYER', 'invalid mediaRef given', 'anilibria: not found /anime/releases/0', 'bad url: https://a.test/',
    'vidapi: the source refuses this server; it plays when the app resolves it on the device', 'anidub: http 503 https://a.test/x',
    'Cannot read properties of undefined (reading \'src\')', 'list.map is not a function', 'Unexpected token < in JSON at position 0', 'SOURCE_AGE_GATE: this title needs an 18+ confirmation']) {
    assert.equal(Api.reasonText(raw), '', String(raw));
  }
});

test('a server failure carries the reason, and the message changes with it', () => {
  const at = (status, message, code) => Api.httpError(status, JSON.stringify({ message, code }));
  const refused = at(503, 'vidsrcbuzz: source answered HTTP 403');
  assert.equal(refused.reason, 'Source answered HTTP 403');
  assert.equal(Api.errorKey(refused), 'err.source');
  assert.equal(Api.errorKey(at(503, 'Service Unavailable')), 'err.unavailable');
  assert.equal(at(400, 'search query must be at least 2 chars').reason, '', 'about the request, not the source');
  assert.equal(at(429, 'slow down, please').reason, '');
  const slow = at(503, "Upstream so'rov juda uzoq davom etdi, qaytadan urinib ko'ring", 'ROUTE_TIMEOUT');
  assert.equal(slow.reason, '', 'the API\'s own time limit, in Uzbek for everyone');
  assert.equal(Api.errorKey(slow), 'err.unavailable');
  assert.equal(at(503, 'vidapi is busy, try again', 'PROVIDER_BUSY').reason, '');
  assert.equal(at(451, 'This source is closed in your region', 'GEO_BLOCKED').reason, 'This source is closed in your region');
  assert.equal(Api.httpError(502, '<html>').reason, '');
});

test('network failure retries once, then reports', async () => {
  const h = harness([{ error: true }, { error: true }, { body: {} }]);
  const p = get(h);
  h.flush();
  const { err } = await p;
  assert.equal(err.kind, 'network');
  assert.equal(h.calls.length, 2);
});

test('a retry can succeed', async () => {
  const h = harness([{ status: 502, text: '<html>' }, { body: { fine: true } }]);
  const p = get(h);
  h.flush();
  const { err, data } = await p;
  assert.equal(err, null);
  assert.equal(data.fine, true);
});

test('429 honours a readable Retry-After', async () => {
  const h = harness([{ status: 429, retryAfter: 2, body: { message: 'x' } }, { body: {} }]);
  const p = get(h);
  assert.ok(h.timers.some((t) => t.t === 2000));
  h.flush();
  await p;
  assert.equal(h.calls.length, 2);
});

test('long Retry-After stops and surfaces the wait', async () => {
  const h = harness([{ status: 503, retryAfter: 60, body: { message: 'x' } }]);
  const { err } = await get(h);
  assert.equal(err.retryAfter, 60);
  assert.equal(h.calls.length, 1);
});

test('backend error code and status are parsed; 404 does not retry', async () => {
  const h = harness([{ status: 409, body: { message: 'yo', code: 'SOURCE_RUNS_ON_DEVICE' } }]);
  const { err } = await get(h);
  assert.equal(err.code, 'SOURCE_RUNS_ON_DEVICE');
  assert.equal(h.calls.length, 1);
  assert.equal(Api.httpError(404, JSON.stringify(fixture('err_detail'))).status, 404);
  assert.equal(Api.httpError(500, '<html>').code, null);
});

test('HTML on a 200 is bad data, not a crash', async () => {
  const h = harness([{ text: '<html>challenge</html>' }, { text: 'null' }]);
  const p = get(h);
  h.flush();
  const { err } = await p;
  assert.equal(err.kind, 'badData');
});

test('a hung request times out, aborts and retries once', async () => {
  const h = harness([{ hang: true }, { hang: true }]);
  const p = get(h);
  assert.ok(h.timers.some((t) => t.t === Api.TIMEOUT));
  h.fireTimeout();
  assert.equal(h.calls[0].aborted, true);
  h.flush();
  assert.equal(h.calls.length, 2);
  h.fireTimeout();
  const { err } = await p;
  assert.equal(err.kind, 'timeout');
});

test('a failed source list is not blamed on a source', async () => {
  const h = harness([{ status: 410, body: { message: 'The list moved to another address' } }]);
  const { err } = await new Promise((r) => h.api.providers((err) => r({ err })));
  assert.deepEqual([err.status, err.reason], [410, '']);
});

test('media uses the long timeout', () => {
  const h = harness([{ hang: true }]);
  h.api.media('anilibria', 'ref', 'sub', () => {});
  assert.ok(h.timers.some((t) => t.t === Api.MEDIA_TIMEOUT));
  assert.match(h.calls[0].url, /\/contents\/media\?provider=anilibria&ref=ref&lang=sub$/);
});

test('media with an error string and no sources is a failure, with the string as its reason', async () => {
  const h = harness([{ body: { error: 'idub: this film was taken down', videoSources: [] } }]);
  const { err } = await new Promise((r) => h.api.media('a', 'b', 'c', (err, data) => r({ err, data })));
  assert.equal(err.status, 503);
  assert.equal(err.reason, 'This film was taken down');
});

test('offline fails fast without touching the network', async () => {
  const h = harness([]);
  h.setOnline(false);
  const p = get(h);
  h.flush();
  const { err } = await p;
  assert.equal(err.kind, 'offline');
  assert.equal(h.calls.length, 0);
});

test('abort silences the callback and cancels a pending retry', () => {
  const h = harness([{ error: true }]);
  let called = false;
  const handle = h.api.home('x', () => { called = true; });
  handle.abort();
  h.flush();
  assert.equal(called, false);
  assert.equal(h.calls.length, 1);
});

test('detail retries with the slash toggled when empty, and keeps the good answer', async () => {
  const h = harness([{ body: { title: '' } }, { body: { title: 'Found' } }]);
  const { data } = await new Promise((r) => h.api.detail('p', 'https://a/b', (err, data) => r({ err, data })));
  assert.equal(data.title, 'Found');
  assert.match(h.calls[1].url, /url=https%3A%2F%2Fa%2Fb%2F/);
});

test('detail reports the first error when the toggled url also fails', async () => {
  const h = harness([{ status: 404, body: { message: 'x' } }, { status: 400, body: { message: 'y' } }]);
  const { err } = await new Promise((r) => h.api.detail('p', 'https://a/b', (err, data) => r({ err, data })));
  assert.equal(err.status, 404);
});

test('a coded failure does not toggle, and a live ref has nothing to toggle', async () => {
  const h = harness([{ status: 409, body: { code: 'SOURCE_RUNS_ON_DEVICE' } }]);
  await new Promise((r) => h.api.detail('p', 'https://a/b', r));
  assert.equal(h.calls.length, 1);
  const h2 = harness([{ status: 404, body: {} }]);
  await new Promise((r) => h2.api.detail('worldlivetv', 'worldlivetv:x', r));
  assert.equal(h2.calls.length, 1);
});

test('episodes ask for page, size and sort', () => {
  const h = harness([{ body: {} }]);
  h.api.episodes('p', 'worldlivetv:x', 2, () => {});
  assert.match(h.calls[0].url, /page=2&size=100&sort=asc/);
});

test('subtitles: the title goes to the catalogue and nothing more, its id to the API', () => {
  const h = harness([
    { body: { metas: [{ id: 'tt1375666', name: 'Inception', releaseInfo: '2010' }] } },
    { body: { items: [{ language: 'eng', file: 'https://subs.test/1' }] } }
  ]);
  let got = null;
  h.api.subtitles({ title: 'Inception & co', year: 2010, season: null, episode: null }, 'uz', (err, res) => { got = [err, res]; });
  assert.equal(h.calls[0].url, 'https://v3-cinemeta.strem.io/catalog/movie/top/search=Inception%20%26%20co.json');
  // Any other header would make the browser ask the catalogue for leave first.
  assert.deepEqual(Object.keys(h.calls[0].headers).sort(), ['Accept', 'Accept-Language']);
  assert.equal(h.calls[1].url, Api.BASE + '/contents/subtitles?id=tt1375666&type=movie&want=uz');
  assert.equal(got[0], null);
  assert.equal(got[1].name, 'Inception');
  assert.equal(got[1].body.items.length, 1);
});

test('subtitles: an episode is asked for by season and number, an unknown title ends the search, and it can be dropped', () => {
  const h = harness([{ body: { metas: [{ id: 'tt7', name: 'Dark', releaseInfo: '2017-2020' }] } }, { body: { items: [] } }, { body: { metas: [] } }, { hang: true }]);
  h.api.subtitles({ title: 'Dark', year: 2017, season: 2, episode: 3 }, 'ru', () => {});
  assert.match(h.calls[0].url, /\/series\/top\/search=Dark\.json$/);
  assert.match(h.calls[1].url, /\?id=tt7&type=tv&season=2&episode=3&want=ru$/);
  let none = null;
  h.api.subtitles({ title: 'Qora hayot', year: 2023, season: null, episode: null }, 'uz', (err, res) => { none = res; });
  assert.deepEqual(none, { name: '', body: null });
  let called = false;
  h.api.subtitles({ title: 'Later', year: null, season: null, episode: null }, 'uz', () => { called = true; }).abort();
  assert.equal(h.calls[3].aborted, true);
  assert.equal(called, false);
});

test('reasons the sources are known to give are told in the viewer\'s language', () => {
  // As the providers and resolvers of sozo-backend word them.
  const said = {
    'why.refused': ['vidapi: the source handed back a playlist it then refused', 'vidapi: source answered HTTP 403', 'SOURCE_REFUSED: vidsrcbuzz refused this network (embed, HTTP 403). Try again or use another source.', 'VixSrc refused this device or network. Try another source.'],
    'why.down': ['anilibria is not responding right now', 'uzbeklar.biz is busy, try again shortly', 'anilibria: no API host answered', 'Kodik embed fetch failed: socket hang up', 'idub: tarmoq xatosi \u2014 read ECONNRESET', 'SOURCE_DOWN: vidsrcbuzz is down (embed, HTTP 502). Try another source.', 'vidapi: player answered HTTP 503'],
    'why.noVideo': ['This episode has no stream yet', 'This episode has no file', 'No playable source found on this page', 'idub: bu qism uchun oqim topilmadi', 'vidapi: playlist not found on the player page', 'SuperCartoons: no mp4 found', 'CineStream: no streams', 'Kodik: hech qanday havola ochilmadi'],
    'why.gone': ['Episode not found in this release', 'idub: kontent topilmadi', 'Live TV India: channel not found', 'This film was taken down by its owner.', 'vidapi: source answered HTTP 404'],
    'why.region': ['artede: the title is not shown in this country', 'SOURCE_REGION_LOCKED: animedia.uz is reachable only inside Uzbekistan; it runs on the device'],
    'why.expired': ['SOURCE_EXPIRED: vidsrcbuzz link expired (playlist, HTTP 403). Reopen the title.', 'Live TV India: this channel was saved from an older channel list and can no longer be matched \u2014 open Live TV and pick it again']
  };
  for (const key of Object.keys(said)) {
    for (const raw of said[key]) assert.equal(Api.reasonKey(Api.reasonText(raw)), key, raw);
    for (const lang of I18n.LANGS) assert.ok(I18n.STRINGS[lang][key], lang + ' ' + key);
  }
  assert.equal(Api.reasonKey('The site is closed for repairs until Monday'), null);
});
