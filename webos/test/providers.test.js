'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { Providers, Platform, fixture } = require('./helper.js');

const ON_DEVICE = ['anidub', 'animaunt', 'animeindo', 'arte', 'artede', 'artees', 'dreamcast', 'kanald', 'multsinfo', 'rutube', 'showtv'];
const FROM_SERVER = ['anikage', 'anilibria', 'animeav1', 'animevost', 'cinestream', 'idub', 'livetvindia', 'rareanimes', 'sportstv', 'supercartoons', 'tioanime', 'uzbeklar', 'worldlivetv', 'yummyanime'];
const ids = (list) => list.map((p) => p.id).sort();
const engine = (level) => (needs) => level >= needs;

test('allowlist is exactly the approved ids', () => {
  assert.deepEqual(ids(Providers.list), ON_DEVICE.concat(FROM_SERVER, 'vidapi').sort());
});

test('a source that needs its script shows only on a TV that can run it, and the others show everywhere', () => {
  const items = fixture('providers').items;
  assert.deepEqual(ids(Providers.visible(items, null, engine(2020))), ON_DEVICE.concat(FROM_SERVER, 'vidapi').sort());
  assert.deepEqual(ids(Providers.visible(items, null, engine(2018))), ON_DEVICE.concat(FROM_SERVER, 'vidapi').sort(), 'webOS 5');
  assert.deepEqual(ids(Providers.visible(items, null, engine(5))), ON_DEVICE.concat(FROM_SERVER).sort(), 'webOS 4');
  assert.deepEqual(ids(Providers.visible(items, null, engine(0))), FROM_SERVER, 'no relay, or no Worker');
  assert.deepEqual(ids(Providers.visible(items, null)), FROM_SERVER);
  const bare = items.map((p) => Object.assign({}, p, { extractor: undefined }));
  assert.deepEqual(ids(Providers.visible(bare, null, engine(2020))), FROM_SERVER, 'the API no longer ships the scripts');
});

test('excluded providers cannot appear even if the API returns them', () => {
  const items = ['thenkiri', 'internetarchive', 'peertube', 'wikimedia', 'musictv', 'hanime', 'uzbeklar'].map((id) => ({ id, name: id, mode: 'server' }));
  assert.deepEqual(Providers.visible(items, null).map((p) => p.id), ['uzbeklar']);
});

test('nsfw, browseOnly, missing providers, and client mode of a source without its script here stay hidden', () => {
  const v = Providers.visible([
    { id: 'uzbeklar', mode: 'server', nsfw: true },
    { id: 'idub', mode: 'hybrid', browseOnly: true },
    { id: 'anilibria', mode: 'client' },
    { id: 'animevost', mode: 'server', name: 'AnimeVost' }
  ], null);
  assert.deepEqual(v.map((p) => p.id), ['animevost']);
  assert.deepEqual(Providers.visible(null, null), []);
});

test('health: down sorts last but stays, unchecked and missing read as unknown', () => {
  const items = fixture('providers').items;
  const v = Providers.visible(items, { sources: { uzbeklar: { ok: false }, idub: { ok: true, unchecked: 'device' }, vidapi: { ok: true } } }, engine(2020));
  assert.equal(v.length, Providers.list.length);
  assert.equal(v[v.length - 1].id, 'uzbeklar');
  assert.equal(v[v.length - 1].health, 'down');
  assert.equal(v.find((p) => p.id === 'idub').health, 'unknown');
  assert.equal(v.find((p) => p.id === 'vidapi').health, 'ok');
  assert.equal(v.find((p) => p.id === 'anilibria').health, 'unknown');
});

test('pick prefers the saved provider, then the default, then the first', () => {
  const v = [{ id: 'vidapi' }, { id: 'uzbeklar' }];
  assert.equal(Providers.pick(v, 'vidapi').id, 'vidapi');
  assert.equal(Providers.pick(v, 'gone').id, 'uzbeklar');
  assert.equal(Providers.pick([{ id: 'idub' }], null).id, 'idub');
  assert.equal(Providers.pick([], null), null);
  const down = [{ id: 'idub', health: 'unknown' }, { id: 'uzbeklar', health: 'down' }];
  assert.equal(Providers.pick(down, null).id, 'idub', 'a default that is down gives way');
  assert.equal(Providers.pick(down, 'uzbeklar').id, 'uzbeklar', 'a choice does not');
  assert.equal(Providers.pick(down.slice(1), null).id, 'uzbeklar');
});

test('vidapi keeps search, view-all and related off', () => {
  const p = Providers.byId('vidapi');
  assert.deepEqual([p.search, p.viewAll, p.related], [false, false, false]);
});

test('exit uses the first available route and never throws', () => {
  let called = '';
  assert.equal(Platform.exit({ webOS: { platformBack: () => { called = 'w'; } } }), 'webOS');
  assert.equal(called, 'w');
  assert.equal(Platform.exit({ PalmSystem: { platformBack: () => {} } }), 'PalmSystem');
  assert.equal(Platform.exit({ close: () => {} }), 'close');
  assert.equal(Platform.exit({}), 'none');
  assert.equal(Platform.exit({ webOS: { platformBack: () => { throw new Error('x'); } }, close: () => {} }), 'close');
  assert.equal(Platform.isWebOS('Mozilla/5.0 (Web0S; Linux/SmartTV)'), true);
  assert.equal(Platform.isWebOS('Mozilla/5.0 Chrome/120'), false);
});

test('a relayHeaders provider goes through the relay, and to hls.js only if it cannot show without the relay', () => {
  const relayed = Providers.list.filter((p) => p.relayHeaders === true);
  assert.deepEqual(ids(relayed), ON_DEVICE.concat('anikage', 'animeav1', 'cinestream', 'rareanimes', 'tioanime', 'yummyanime').sort());
  assert.deepEqual(ids(Providers.list.filter((p) => p.mkv === true)), ['cinestream']);
  for (const p of relayed) {
    assert.equal(p.relabel, true, p.id);
    assert.equal(p.hlsjs, !!p.device, p.id);
  }
});
