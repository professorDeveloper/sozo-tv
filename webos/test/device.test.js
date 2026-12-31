'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { Device, Relabel, Api } = require('./helper.js');
const { workerKit, xhrOver } = require('./device-host.js');

const BASE = 'https://api.test/api';
const FETCH = 'http://127.0.0.1:4321/ab12/f';
const flush = () => new Promise((r) => setTimeout(r, 20));
const live = (id, version) => ({ id, name: id, mode: 'client', extractor: { name: id, version: version || 1, scope: 'all', url: '/extractors/' + id } });

// scripts: source per provider id. site(req) answers what a script asks for: {status, data, headers} or null.
async function tv(o) {
  const log = [];
  let bridge = null;
  let changed = 0;
  const relay = Relabel.create({ isWebOS: o.isWebOS !== false, Bridge: function () { bridge = this; this.call = () => {}; }, onChange: () => device.relayChanged() });
  const kit = workerKit();
  const Worker = o.Worker ? o.Worker(kit.Worker) : kit.Worker;
  const xhr = xhrOver(async (url, method, body) => {
    if (url === FETCH) {
      const r = o.site ? await o.site(JSON.parse(body)) : null;
      return { body: JSON.stringify(r || { status: 0, error: 'network' }) };
    }
    const name = url.replace(BASE + '/extractors/', '');
    if (name === 'runtime') return { body: 'const Runtime = { twice: (n) => (n ?? 0) * 2 };' };
    return o.scripts[name] ? { body: o.scripts[name] } : { status: 404, body: '{}' };
  }, log);
  const timers = [];
  const device = Device.create({
    relay, base: BASE, Worker, Blob: kit.Blob, URL: kit.URL, xhr, onChange: () => { changed++; },
    setTimeout: (f, t) => (t >= 1000 ? timers.push({ f, t }) - 1 : setTimeout(f, t)),
    clearTimeout: (id) => { if (timers[id]) timers[id].cleared = true; else clearTimeout(id); }
  });
  const answer = (ok) => bridge.onservicecallback(JSON.stringify(ok === false ? { returnValue: false } : { returnValue: true, port: 4321, token: 'ab12' }));
  relay.start();
  if (o.start !== false) {
    answer();
    device.start();
    await new Promise((r) => device.whenKnown(r));
  }
  const server = [];
  const reply = (name) => function () {
    const args = [...arguments];
    const cb = args.pop();
    server.push(name + ' ' + args.join(' '));
    const r = (o.server || {})[name];
    setImmediate(() => (r === undefined ? cb({ kind: 'http', status: 503, code: null, retryAfter: null, reason: 'Source answered HTTP 403' }) : cb(null, r)));
    return { abort() {} };
  };
  const api = device.wrap({ home: reply('home'), list: reply('list'), categories: reply('categories'), search: reply('search'), detail: reply('detail'), episodes: reply('episodes'), media: reply('media'), genres: reply('genres') });
  const ask = (fn, ...args) => new Promise((resolve) => { api[fn](...args, (err, data) => resolve({ err: err || null, data })); });
  return {
    device, api, ask, log, server, kit, answer, relay, timers,
    changed: () => changed,
    fire: (t) => timers.filter((x) => !x.cleared && !x.ran && x.t === t).forEach((x) => { x.ran = true; x.f(); })
  };
}

const VIDEO = '{ videoSources: [{ quality: "1080p", videoUrl: "https://cdn.test/m.m3u8", type: "hls" }] }';

test('a VixSrc film resolves on the TV, and the server is not asked', async () => {
  const t = await tv({
    scripts: { vidapi: `const Provider = { async resolveMedia(ref, o) { const r = await dartFetch({ url: "https://site.test/" + ref, headers: { Referer: "https://site.test/" } }); return { videoSources: [{ videoUrl: r.data.link, type: "hls", quality: o.lang }] }; } };` },
    site: (req) => ({ status: 200, headers: { 'content-type': 'application/json; charset=utf-8' }, data: JSON.stringify({ link: 'https://cdn.test/' + req.url.split('/').pop() + '.m3u8' }) })
  });
  t.device.offer([live('vidapi', 2)]);
  const { err, data } = await t.ask('media', 'vidapi', 'tt1', 'dub');
  assert.equal(err, null);
  assert.deepEqual(data.videoSources, [{ videoUrl: 'https://cdn.test/tt1.m3u8', type: 'hls', quality: 'dub' }]);
  assert.deepEqual(t.server, []);
  assert.deepEqual(t.log.map((l) => l.method + ' ' + l.url), ['GET ' + BASE + '/extractors/vidapi', 'GET ' + BASE + '/extractors/runtime', 'POST ' + FETCH]);
  await t.ask('media', 'vidapi', 'tt2', 'sub');
  assert.equal(t.log.filter((l) => l.method === 'GET').length, 2, 'the script is loaded once');
  t.device.offer([live('vidapi', 3)]);
  await t.ask('media', 'vidapi', 'tt3', 'sub');
  assert.equal(t.log.filter((l) => /vidapi$/.test(l.url)).length, 2, 'a new version is loaded again');
});

test('when the TV cannot resolve a film the server is asked, and of two failures the script\'s reason is kept', async () => {
  const scripts = { vidapi: 'var Provider = { resolveMedia: function () { return Promise.reject(new Error("SOURCE_REFUSED: VixSrc refused this network. Try another source.")); } };' };
  const saved = await tv({ scripts, server: { media: { videoSources: [{ videoUrl: 'https://cdn.test/s.m3u8' }] } } });
  saved.device.offer([live('vidapi')]);
  assert.equal((await saved.ask('media', 'vidapi', 'r', 'sub')).data.videoSources[0].videoUrl, 'https://cdn.test/s.m3u8');
  assert.deepEqual(saved.server, ['media vidapi r sub']);
  const both = await tv({ scripts });
  both.device.offer([live('vidapi')]);
  const { err } = await both.ask('media', 'vidapi', 'r', 'sub');
  assert.deepEqual(err, { kind: 'device', reason: 'VixSrc refused this network. Try another source.' });
  assert.equal(Api.errorKey(err), 'err.source');
});

test('with no answer from any site it is a connection failure, not the script\'s guess', async () => {
  const t = await tv({ scripts: { vidapi: 'var Provider = { resolveMedia: function () { return dartFetch({ url: "https://site.test/" }).then(function (r) { throw new Error("This title is not on this source yet, status " + r.status); }); } };' } });
  t.device.offer([live('vidapi')]);
  const { err } = await t.ask('media', 'vidapi', 'r', 'sub');
  assert.equal(err.reason, 'Source answered HTTP 403', 'the server did answer');
  const direct = await new Promise((r) => t.device.call(live('vidapi').extractor, 'resolveMedia', ['r', {}], (e) => r(e)));
  assert.deepEqual(direct, { kind: 'network' });
});

test('a device source gets its lists, search, title and episodes from its script, and the server stands in', async () => {
  const t = await tv({ scripts: { rutube: `var Provider = {
    getHome: function () { return Promise.resolve({ sections: [{ key: "a", label: "Row", items: [{ title: "T" }] }] }); },
    getCategoryList: function () { return Promise.resolve([{ slug: "row-0", label: "Row" }]); },
    getCategory: function (slug, page) { return Promise.resolve({ items: page > 1 ? [] : [{ title: slug }], page: page, totalPages: 1 }); },
    search: function (q, page) { return Promise.resolve({ items: [{ title: q + page }] }); },
    getDetail: function (url) { return Promise.resolve({ title: url }); },
    getEpisodes: function (url, o) { return Promise.resolve({ isSerial: true, episodes: [{ episode: o.page }] }); },
    resolveMedia: function () { return Promise.resolve(${VIDEO}); } };` } });
  t.device.offer([live('rutube')]);
  assert.equal((await t.ask('home', 'rutube')).data.sections[0].label, 'Row');
  assert.deepEqual((await t.ask('categories', 'rutube')).data, { items: [{ slug: 'row-0', label: 'Row' }] });
  assert.equal((await t.ask('list', 'category/row%2F1', 'rutube', 1)).data.items[0].title, 'row/1');
  assert.deepEqual((await t.ask('list', 'category/row-0', 'rutube', 2)).data.items, [], 'an empty second page is the end, not a failure');
  assert.equal((await t.ask('search', 'rutube', 'дюна', 1)).data.items[0].title, 'дюна1');
  assert.equal((await t.ask('detail', 'rutube', 'https://a.test/1')).data.title, 'https://a.test/1');
  assert.equal((await t.ask('episodes', 'rutube', 'u', 1)).data.episodes[0].episode, 1);
  assert.equal((await t.ask('media', 'rutube', 'r', 'sub')).data.videoSources.length, 1);
  assert.deepEqual(t.server, []);
  const empty = await tv({ scripts: { rutube: 'var Provider = { getHome: function () { return Promise.resolve({ sections: [] }); } };' }, server: { home: { sections: [{ label: 'From the server' }] } } });
  empty.device.offer([live('rutube')]);
  assert.equal((await empty.ask('home', 'rutube')).data.sections[0].label, 'From the server');
});

test('sources without a script, and lists of a source that only plays on the device, come from the server', async () => {
  const t = await tv({ scripts: { vidapi: 'var Provider = {};', idub: 'var Provider = {};' }, server: { home: { sections: [] }, media: { videoSources: [1] }, search: { items: [] } } });
  t.device.offer([live('vidapi'), live('idub')]);
  await t.ask('home', 'vidapi');
  await t.ask('media', 'idub', 'r', 'sub');
  await t.ask('search', 'uzbeklar', 'q', 1);
  assert.deepEqual(t.server, ['home vidapi', 'media idub r sub', 'search uzbeklar q 1']);
  assert.equal(t.log.length, 0, 'no script was loaded');
});

test('a script has no network, page or storage of its own', async () => {
  const names = ['fetch', 'XMLHttpRequest', 'WebSocket', 'EventSource', 'importScripts', 'Worker', 'indexedDB', 'caches', 'PalmServiceBridge', 'document', 'localStorage'];
  const t = await tv({
    Worker: (W) => class extends W {
      constructor(u) { super(u); for (const n of names.slice(0, 8)) this.scope[n] = () => 'open'; }
    },
    scripts: { vidapi: 'var Provider = { resolveMedia: function (list) { return Promise.resolve({ videoSources: [1], open: list.split(",").filter(function (n) { return typeof self[n] !== "undefined"; }) }); } };' }
  });
  t.device.offer([live('vidapi')]);
  assert.deepEqual((await t.ask('media', 'vidapi', names.join(','), 'sub')).data.open, []);
});

test('a script that never answers is stopped, and the next film gets a fresh one', async () => {
  const t = await tv({ scripts: { vidapi: `var Provider = { resolveMedia: function (ref) { return ref === "hang" ? new Promise(function () {}) : Promise.resolve(${VIDEO}); } };` } });
  t.device.offer([live('vidapi')]);
  const hung = t.ask('media', 'vidapi', 'hang', 'sub');
  await flush();
  assert.equal(t.kit.alive.size, 1);
  t.fire(Device.CALL_TIMEOUT);
  assert.equal(t.kit.alive.size, 0, 'the Worker is gone');
  assert.equal((await hung).err.kind, 'http', 'the server was asked next');
  assert.equal((await t.ask('media', 'vidapi', 'ok', 'sub')).data.videoSources.length, 1);
});

test('leaving a title drops its answer', async () => {
  const t = await tv({ scripts: { vidapi: `var Provider = { resolveMedia: function () { return Promise.resolve(${VIDEO}); } };` } });
  t.device.offer([live('vidapi')]);
  let called = 0;
  t.api.media('vidapi', 'r', 'sub', () => { called++; }).abort();
  await flush();
  assert.equal(called, 0);
  assert.deepEqual(t.server, []);
});

test('leaving a screen drops the pages its script was still waiting for, but not another screen\'s', async () => {
  const t = await tv({
    scripts: { rutube: `var Provider = {
      getHome: function () { return Promise.all([1, 2, 3].map(function (n) { return dartFetch({ url: 'https://slow.test/' + n }); })); },
      search: function (q) { return dartFetch({ url: 'https://quick.test/' + q }).then(function () { return { items: [] }; }); } };` },
    site: (req) => (/slow/.test(req.url) ? new Promise(() => {}) : { status: 200, headers: {}, data: '' })
  });
  t.device.offer([live('rutube')]);
  const aborted = () => t.log.filter((l) => l.method === 'ABORT').length;
  const one = t.api.home('rutube', () => assert.fail('left'));
  const two = t.api.home('rutube', () => assert.fail('left'));
  await flush();
  one.abort();
  assert.equal(aborted(), 0, 'the other screen still waits');
  two.abort();
  assert.equal(aborted(), 6);
  assert.equal(t.kit.alive.size, 0);
  const typed = t.api.search('rutube', 'du', 1, () => assert.fail('left'));
  typed.abort();
  assert.deepEqual((await t.ask('search', 'rutube', 'dune', 1)).data, { items: [] });
  assert.deepEqual(t.log.filter((l) => /quick/.test(l.body)).map((l) => JSON.parse(l.body).url), ['https://quick.test/dune'], 'a search given up before the script was ready never runs');
});

test('few Workers stay alive, and a broken or missing script is an error, not a wait', async () => {
  const good = `var Provider = { resolveMedia: function () { return Promise.resolve(${VIDEO}); } };`;
  const t = await tv({ scripts: { a: good, b: good, c: good, broken: 'var = ;', empty: 'var x = 1;' } });
  const run = (name) => new Promise((r) => t.device.call({ name, version: 1, url: '/extractors/' + name }, 'resolveMedia', ['r', {}], (e, v) => r(e || v)));
  for (const n of ['a', 'b', 'c']) assert.equal((await run(n)).videoSources.length, 1);
  assert.equal(t.kit.alive.size, 2);
  assert.equal((await run('broken')).kind, 'device');
  assert.deepEqual(await run('empty'), { kind: 'device', reason: '' });
  assert.equal((await run('missing')).status, 404);
  assert.equal((await run('../contents/home')).kind, 'device', 'only the API\'s own scripts are ever loaded');
  assert.equal(t.log.some((l) => /contents/.test(l.url)), false);
});

test('the engine is asked what it can run, newest syntax first', async () => {
  // A Worker of an older engine: syntax past the given level does not parse.
  const older = (reject) => (W) => class extends W {
    constructor(u) { super(u); if (reject.test(this.sourceOf(u))) { this.fails = true; } }
    sourceOf(u) { return kitText(u); }
    set onerror(f) { this._onerror = f; if (f && this.fails) setImmediate(() => { this.dead = true; f({}); }); }
    get onerror() { return this._onerror; }
  };
  let kitText = () => '';
  const level = async (reject, Missing) => {
    const kit = workerKit();
    const texts = new Map();
    const URLs = { createObjectURL: (b) => { const u = kit.URL.createObjectURL(b); texts.set(u, b.text); return u; }, revokeObjectURL: kit.URL.revokeObjectURL };
    kitText = (u) => texts.get(u);
    const d = Device.create({ relay: { ready: () => true }, Worker: Missing ? null : reject ? older(reject)(kit.Worker) : kit.Worker, Blob: kit.Blob, URL: URLs });
    return new Promise((r) => d.probe(r)).then((l) => { assert.equal(d.able(2018), l >= 2018); assert.equal(d.able(5), l >= 5); return l; });
  };
  assert.equal(await level(null), 2020);
  assert.equal(await level(/\?\?/), 2018, 'webOS 5');
  assert.equal(await level(/\?\?|async/), 5, 'webOS 4');
  assert.equal(await level(/./), 0);
  assert.equal(typeof global.Worker, 'undefined');
  assert.equal(await level(null, true), 0, 'no Worker at all');
});

test('the first list waits for the relay and the engine, but not for ever, and later news is passed on', async () => {
  const t = await tv({ scripts: {}, start: false });
  let known = 0;
  t.device.whenKnown(() => { known++; });
  t.device.start();
  await flush();
  assert.equal(known, 0, 'the relay has not answered');
  t.answer();
  assert.equal(known, 1);
  assert.equal(t.device.able(2020), true);
  t.answer(false);
  assert.equal(t.device.able(5), false, 'without the relay nothing can run');
  assert.equal(t.changed(), 2);

  const slow = await tv({ scripts: {}, start: false });
  slow.device.whenKnown(() => { known++; });
  slow.device.start();
  await flush();
  slow.fire(Device.KNOWN_WAIT);
  assert.equal(known, 2, 'a silent relay does not hold up the app');
  slow.answer();
  assert.equal(slow.changed(), 1);
  assert.equal(slow.device.able(2020), true);
});

test('off a TV nothing is started and nothing is waited for', async () => {
  const t = await tv({ scripts: {}, start: false, isWebOS: false });
  t.device.start();
  let known = false;
  t.device.whenKnown(() => { known = true; });
  assert.equal(known, true);
  assert.equal(t.kit.alive.size, 0);
  assert.equal(t.device.able(5), false);
});
