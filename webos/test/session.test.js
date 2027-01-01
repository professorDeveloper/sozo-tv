'use strict';
// Whole TVs against the fake account in fake-account.js: storage, session, sync and lists together.
const test = require('node:test');
const assert = require('node:assert');
const { Filter, Store, Session, Account, Sync, Library, Model, memoryStorage } = require('./helper.js');
const { createAccount, fakeXhr, fakeClock, historyKey } = require('./fake-account.js');

const MIN = 60000;
const film = (n) => ({ provider: 'uzbeklar', url: 'https://uzbeklar.biz/' + n + '.html', title: 'Film ' + n, thumbnail: 'https://img.test/' + n + '.jpg' });
const phoneRow = (n, pos, extra) => Object.assign({ provider: 'uzbeklar', contentUrl: film(n).url, title: 'Film ' + n, positionMs: pos * 1000, durationMs: 6000000 }, extra);
const episodes = (n, from) => Array.from({ length: n }, (x, i) => ({ episode: i + (from || 1), label: 'Episode ' + (i + (from || 1)), mediaRef: 'ref' + (i + (from || 1)), season: 1 }));

function world(options) {
  const clock = fakeClock();
  const account = createAccount(Object.assign({ now: clock.now }, options));
  return { clock, account, tv: (storage, skew) => tv(clock, account, storage, skew || 0) };
}

// One television. It can be switched off and on again over the same storage.
function tv(clock, account, storage, skew) {
  const st = storage || memoryStorage();
  const store = Store.create(st);
  const heard = [];
  const now = () => clock.now() + skew;
  const session = Session.create({
    store, onChange: (why) => {
      heard.push(why);
      if (why === 'signedIn') session.account.loadProfiles(() => {});
    },
    xhr: fakeXhr(account, clock), setTimeout: clock.setTimeout, clearTimeout: clock.clearTimeout, now
  });
  const realNow = Date.now;
  const at = (fn) => { Date.now = now; try { return fn(); } finally { Date.now = realNow; } };
  const me = {
    st, store, session, heard, account: session.account,
    signIn() {
      let state = null;
      const pair = session.account.pair('LG TV', (s) => { state = s; });
      clock.tick(1000);
      assert.equal(state.phase, 'code');
      account.phone.approve(state.code);
      clock.tick(5000);
      pair.stop();
      return me;
    },
    watch(n, position, more) {
      at(() => store.saveProgress(Object.assign({}, film(n), { position, duration: 6000 }, more)));
      return me;
    },
    watchEpisode(n, list, i, position, duration) {
      return me.watch(n, position, { isSerial: true, duration: duration || 1500, episode: list[i], place: Model.episodePlaces(list)[i] });
    },
    settle() { session.flush(); clock.tick(5000); return me; },
    titles: () => store.continueList().map((e) => e.title),
    list: () => store.myList().map((e) => e.title)
  };
  session.start();
  clock.tick(1000);
  return me;
}

test('signing in with the code brings the phone\'s history and list, with the right places', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 1200));
  w.account.phone.add({ provider: 'uzbeklar', contentUrl: film(2).url, title: 'Film 2' });
  const t = w.tv().signIn();
  assert.equal(t.account.state(), 'ready');
  assert.equal(t.account.user().name, 'Aziz');
  assert.deepEqual(t.titles(), ['Film 1']);
  assert.equal(t.store.progress('uzbeklar', film(1).url).position, 1200);
  assert.deepEqual(t.list(), ['Film 2']);
});

test('what was watched and kept here before signing in joins the account once, and nothing is doubled', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 300));
  w.account.phone.add({ provider: 'uzbeklar', contentUrl: film(5).url, title: 'Film 5' });
  const t = w.tv();
  w.clock.tick(MIN);
  t.watch(1, 900);
  w.clock.tick(1000);
  t.watch(2, 600);
  [film(4), film(5), film(6)].forEach((f) => t.store.toggleMyList(f));
  t.signIn();
  w.clock.tick(10000);
  assert.deepEqual(w.account.phone.history().map((r) => [r.contentUrl, r.positionMs]), [[film(2).url, 600000], [film(1).url, 900000]]);
  assert.deepEqual(w.account.phone.favorites().map((f) => f.title), ['Film 6', 'Film 4', 'Film 5']);
  assert.deepEqual(t.titles(), ['Film 2', 'Film 1']);
  assert.deepEqual(t.list(), ['Film 6', 'Film 4', 'Film 5']);
  const again = w.tv(t.st);
  w.clock.tick(10000);
  assert.deepEqual(again.titles(), ['Film 2', 'Film 1']);
  assert.equal(w.account.phone.history().length, 2);
  assert.equal(w.account.phone.favorites().length, 3);
});

test('an older place kept on this TV does not overwrite a newer one from the phone', () => {
  const w = world();
  const t = w.tv().watch(1, 100);
  w.clock.tick(MIN);
  w.account.phone.watch(phoneRow(1, 4000));
  t.signIn();
  assert.equal(t.store.progress('uzbeklar', film(1).url).position, 4000);
  assert.equal(w.account.phone.history()[0].positionMs, 4000000);
});

test('both ways: the TV reads what the phone does next, and the phone what the TV does', () => {
  const w = world();
  const t = w.tv().signIn();
  t.watch(1, 700).settle();
  assert.equal(w.account.phone.history()[0].positionMs, 700000);
  assert.equal(w.account.phone.history()[0].extra, null, 'an extra field hides the row on the phone');
  w.clock.tick(MIN);
  w.account.phone.watch(phoneRow(1, 900));
  t.settle();
  assert.equal(t.store.progress('uzbeklar', film(1).url).position, 900);
  t.store.toggleMyList(film(3));
  w.clock.tick(5000);
  assert.deepEqual(w.account.phone.favorites().map((f) => f.title), ['Film 3']);
  t.store.toggleMyList(film(3));
  w.clock.tick(5000);
  assert.deepEqual(w.account.phone.favorites(), []);
});

test('offline edits wait, survive a restart and go out when the network returns', () => {
  const w = world();
  const t = w.tv().signIn();
  w.account.outage = true;
  t.watch(1, 700);
  t.store.toggleMyList(film(2));
  w.clock.tick(10000);
  assert.deepEqual(t.titles(), ['Film 1']);
  const later = w.tv(t.st);
  assert.deepEqual(later.titles(), ['Film 1']);
  assert.deepEqual(later.list(), ['Film 2']);
  w.account.outage = null;
  w.clock.tick(5 * MIN);
  assert.equal(w.account.phone.history().length, 1);
  assert.deepEqual(w.account.phone.favorites().map((f) => f.title), ['Film 2']);
});

test('a film finished on the TV leaves Continue watching on the phone, and one removed there leaves the TV', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 1200));
  w.account.phone.watch(phoneRow(2, 1200));
  const t = w.tv().signIn();
  t.watch(1, 5990).settle();
  const row = w.account.phone.history().find((r) => r.contentUrl === film(1).url);
  assert.ok(row.positionMs / row.durationMs >= 0.95);
  assert.deepEqual(t.titles(), ['Film 2']);
  w.clock.tick(MIN);
  w.account.phone.remove(historyKey(phoneRow(2)));
  t.settle();
  assert.deepEqual(t.titles(), []);
});

test('a removal made while the TV was off is noticed when it starts again', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 1200));
  w.account.phone.watch(phoneRow(2, 1200));
  const t = w.tv().signIn();
  w.clock.tick(MIN);
  w.account.phone.remove(historyKey(phoneRow(1)));
  w.account.phone.history('p1');
  const later = w.tv(t.st);
  w.clock.tick(5000);
  assert.deepEqual(later.titles(), ['Film 2']);
});

test('clearing the history here clears it on the account, and it does not come back', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 1200));
  const t = w.tv().signIn();
  t.watch(2, 300);
  w.clock.tick(1000);
  t.store.clearHistory();
  assert.deepEqual(t.titles(), []);
  w.clock.tick(10000);
  assert.deepEqual(w.account.phone.history(), []);
  t.settle();
  assert.deepEqual(t.titles(), []);
  w.clock.tick(MIN);
  w.account.phone.watch(phoneRow(1, 50));
  t.settle();
  assert.deepEqual(t.titles(), ['Film 1'], 'watched again after the clearing');
});

test('one episode is one row for the phone and the TV, also when two seasons both start at 1', () => {
  const w = world();
  const list = episodes(3).concat(episodes(3).map((e) => Object.assign({}, e, { season: 2, mediaRef: 's2' + e.mediaRef })));
  w.account.phone.watch(phoneRow(1, 60, { isSerial: true, episodeNumber: 5, episodeIndex: 4, episodeLabel: 'Episode 2', durationMs: 1500000 }));
  const t = w.tv().signIn();
  const target = Model.resumeTarget(list, t.store.progress('uzbeklar', film(1).url));
  assert.equal(target.episode.mediaRef, 's2ref2');
  assert.equal(target.position, 60);
  w.clock.tick(MIN);
  t.watchEpisode(1, list, 4, 500).settle();
  assert.equal(w.account.phone.history().length, 1);
  assert.equal(w.account.phone.history()[0].positionMs, 500000);
  t.watchEpisode(1, list, 5, 20).settle();
  assert.deepEqual(w.account.phone.history().map((r) => [r.episodeNumber, r.episodeIndex]), [[6, 5], [5, 4]]);
  assert.equal(t.titles().length, 1, 'a series is one card');
  assert.equal(Model.resumeTarget(list, t.store.progress('uzbeklar', film(1).url)).episode.mediaRef, 's2ref3');
});

test('an episode finished on the phone continues with the next one here, and a finished series leaves', () => {
  const w = world();
  const list = episodes(3);
  const row = (n, pos, extra) => phoneRow(1, pos, Object.assign({ isSerial: true, episodeNumber: n, episodeIndex: n - 1, episodeLabel: 'Episode ' + n, durationMs: 1500000 }, extra));
  w.account.phone.watch(row(1, 1490));
  const t = w.tv().signIn();
  let target = Model.resumeTarget(list, t.store.progress('uzbeklar', film(1).url));
  assert.deepEqual([target.episode.episode, target.position, target.resume], [2, 0, true]);
  w.clock.tick(MIN);
  w.account.phone.watch(row(2, 0, { durationMs: 0 }));
  t.settle();
  target = Model.resumeTarget(list, t.store.progress('uzbeklar', film(1).url));
  assert.deepEqual([target.episode.episode, target.resume], [2, true], 'the phone filed it as next to watch');
  w.clock.tick(MIN);
  t.watchEpisode(1, list, 2, 1500);
  assert.equal(Model.seriesDone(list, t.store.progress('uzbeklar', film(1).url)), true);
  t.store.finishSeries('uzbeklar', film(1).url);
  t.settle();
  assert.deepEqual(t.titles(), []);
  assert.deepEqual(w.account.phone.history()[0].extra, { finale: true });
  assert.equal(w.account.phone.history().length, 3, 'finishing is not deleting');
});

test('a place saved by an older version in a later season never lands on another episode of the phone', () => {
  const w = world();
  const t = w.tv().watch(1, 300, { isSerial: true, duration: 1500, episode: { mediaRef: 's2ref2', season: 2, episode: 2, label: 'Episode 2' } });
  t.signIn();
  w.clock.tick(10000);
  assert.deepEqual(w.account.phone.history(), []);
  assert.deepEqual(t.titles(), ['Film 1'], 'it still continues on this TV');
  const list = episodes(3).concat(episodes(3).map((e) => Object.assign({}, e, { season: 2, mediaRef: 's2' + e.mediaRef })));
  t.watchEpisode(1, list, 4, 400).settle();
  assert.deepEqual(w.account.phone.history().map((r) => r.episodeNumber), [5]);
  assert.equal(t.titles().length, 1);
});

test('rows this TV cannot open are not shown, and stay on the account', () => {
  const w = world();
  w.account.phone.watch({ provider: 'some-phone-source', contentUrl: 'https://x.test/1', title: 'Phone only', positionMs: 5000, durationMs: 9000 });
  w.account.phone.watch({ provider: 'uzbeklar', contentUrl: 'https://uzbeklar.biz/m', title: 'A manga', extra: { mediaType: 'manga' } });
  w.account.phone.watch({ provider: 'cs:Plugin', contentUrl: 'https://x.test/2', title: 'Plugin' });
  w.account.phone.add({ provider: 'some-phone-source', contentUrl: 'https://x.test/1', title: 'Phone only' });
  w.account.phone.add({ provider: 'uzbeklar', contentUrl: film(1).url, title: 'Film 1' });
  const t = w.tv().signIn();
  assert.deepEqual(t.titles(), []);
  assert.deepEqual(t.list(), ['Film 1']);
  assert.equal(t.session.hiddenInList(), 1);
  t.store.clearHistory();
  t.store.clearMyList();
  w.clock.tick(10000);
  assert.equal(w.account.phone.history().length, 3);
  assert.deepEqual(w.account.phone.favorites().map((f) => f.title), ['Phone only']);
});

test('signing out takes the account\'s titles off the TV and ends the session on the server', () => {
  const w = world();
  w.account.phone.watch(phoneRow(1, 1200));
  const t = w.tv().signIn();
  t.watch(2, 500);
  let left = null;
  t.session.signOut(false, (n) => { left = n; });
  w.clock.tick(5000);
  assert.equal(left, 0);
  assert.equal(w.account.phone.history().length, 2, 'the last place went out first');
  assert.equal(t.account.state(), 'guest');
  assert.deepEqual(t.titles(), []);
  assert.equal(w.account.sessions.size, 0);
  assert.equal(/Film|refresh-|Aziz/.test(JSON.stringify(t.st.data)), false, 'nothing of the account is left in storage');
});

test('signing out with no network says how much would be lost, and only goes on when told to', () => {
  const w = world();
  const t = w.tv().signIn();
  w.account.outage = true;
  t.watch(1, 500);
  let left = null;
  t.session.signOut(false, (n) => { left = n; });
  w.clock.tick(20000);
  assert.equal(left, 1);
  assert.equal(t.account.state(), 'ready');
  t.session.signOut(true, (n) => { left = n; });
  assert.equal(left, 0);
  assert.equal(t.account.state(), 'guest');
});

test('another account on the same TV gets nothing of the first one', () => {
  const w = world();
  const t = w.tv().signIn();
  w.account.outage = true;
  t.watch(1, 500);
  w.clock.tick(5000);
  // The household unlinks the TV on the phone: the next renewal is refused, with a change still unsent.
  w.account.outage = null;
  w.account.phone.unlink();
  t.session.flush();
  w.clock.tick(5000);
  assert.equal(t.account.state(), 'guest');
  assert.ok(t.heard.includes('expired'));
  assert.deepEqual(t.titles(), [], 'and it is not shown to a guest');
  const other = createAccount({ now: w.clock.now });
  other.user._id = 'u2';
  const t2 = tv(w.clock, other, t.st, 0).signIn();
  w.clock.tick(10000);
  assert.deepEqual(other.phone.history(), []);
  assert.deepEqual(t2.titles(), []);
  assert.equal(JSON.stringify(t.st.data).includes('Film 1'), false);
});

test('the same person signing in again after the TV was unlinked gets the unsent change through', () => {
  const w = world();
  const t = w.tv().signIn();
  w.account.outage = true;
  t.watch(1, 500);
  w.clock.tick(5000);
  w.account.outage = null;
  w.account.phone.unlink();
  t.session.flush();
  w.clock.tick(5000);
  t.signIn();
  w.clock.tick(5000);
  assert.deepEqual(t.titles(), ['Film 1']);
  assert.equal(w.account.phone.history().length, 1);
});

test('profiles keep apart, and an answer for the profile left behind is dropped', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Lola' }] });
  w.account.phone.watch(phoneRow(1, 1200), 'p1');
  w.account.phone.watch(phoneRow(2, 1200), 'p2');
  const t = w.tv().signIn();
  assert.equal(t.account.state(), 'choose', 'two profiles: the viewer says who is watching');
  assert.deepEqual(t.titles(), []);
  const [aziz, lola] = t.account.profiles();
  t.account.choose(aziz, null, () => {});
  t.account.choose(lola, null, () => {});
  w.clock.tick(5000);
  assert.deepEqual(t.titles(), ['Film 2']);
  t.watch(3, 100).settle();
  assert.equal(w.account.phone.history('p2').length, 2);
  assert.equal(w.account.phone.history('p1').length, 1);
  t.account.choose(aziz, null, () => {});
  w.clock.tick(5000);
  assert.deepEqual(t.titles(), ['Film 1']);
  const later = w.tv(t.st);
  assert.equal(later.account.profile().name, 'Aziz', 'the last one opens by itself');
});

test('a profile with a PIN stays closed until the PIN is right, and closes again with the TV', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321' }] });
  w.account.phone.watch(phoneRow(1, 1200));
  const t = w.tv().signIn();
  assert.equal(t.account.state(), 'choose');
  const p = t.account.profiles()[0];
  let err;
  t.account.choose(p, '0000', (e) => { err = e; });
  w.clock.tick(1000);
  assert.equal(err.code, 'PIN_INVALID');
  assert.deepEqual(t.titles(), []);
  t.account.choose(p, '4321', (e) => { err = e; });
  w.clock.tick(5000);
  assert.equal(err, null);
  assert.deepEqual(t.titles(), ['Film 1']);
  const later = w.tv(t.st);
  assert.equal(later.account.state(), 'choose');
  assert.deepEqual(later.titles(), []);
});

test('what guests watched does not go into a child\'s profile, and waits for the next one', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Kid', isKids: true }] });
  const t = w.tv().watch(1, 500).signIn();
  const [aziz, kid] = t.account.profiles();
  t.account.choose(kid, null, () => {});
  w.clock.tick(5000);
  assert.deepEqual(t.titles(), []);
  assert.deepEqual(w.account.phone.history('p2'), []);
  t.account.choose(aziz, null, () => {});
  w.clock.tick(5000);
  assert.deepEqual(t.titles(), ['Film 1']);
  assert.equal(w.account.phone.history('p1').length, 1);
});

test('what is watched with nobody chosen goes to nobody', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321' }, { name: 'Lola' }] });
  const t = w.tv();
  t.watch(1, 600);
  t.signIn();
  assert.equal(t.account.state(), 'choose');
  t.watch(2, 900);
  t.watch(3, 900);
  t.store.toggleMyList(film(4));
  assert.deepEqual(t.titles(), ['Film 3', 'Film 2'], 'until then it works as anywhere');
  assert.equal(t.store.inMyList('uzbeklar', film(4).url), true);
  t.account.choose(t.account.profiles()[1], null, () => {});
  t.settle();
  assert.deepEqual(t.titles(), ['Film 1'], 'only what was there before signing in');
  assert.deepEqual(t.list(), []);
  assert.deepEqual(w.account.phone.history('p2').map((r) => r.title), ['Film 1']);
});

test('with nobody chosen a household with a child is filtered for the child', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true, pin: '4321' }, { name: 'Kid', isKids: true }] });
  const t = w.tv().signIn();
  assert.equal(Filter.isKids(), true);
  t.account.choose(t.account.profiles()[0], '4321', () => {});
  w.clock.tick(5000);
  assert.equal(t.account.state(), 'ready');
  assert.equal(Filter.isKids(), false);
  t.account.choose(t.account.profiles()[1], null, () => {});
  assert.equal(Filter.isKids(), true);
  t.session.signOut(true, () => {});
  assert.equal(Filter.isKids(), false);
});

test('a profile removed on the phone, or given a PIN there, closes on the TV', () => {
  const w = world({ profiles: [{ name: 'Aziz', isDefault: true }, { name: 'Lola' }] });
  const t = w.tv().signIn();
  t.account.choose(t.account.profiles()[1], null, () => {});
  w.clock.tick(5000);
  w.account.profiles.splice(1, 1);
  t.settle();
  assert.equal(t.account.state(), 'choose');
  t.account.loadProfiles(() => {});
  w.clock.tick(5000);
  assert.equal(t.account.profile().name, 'Aziz', 'the only one left opens');
  w.account.profiles[0].pin = '1111';
  const later = w.tv(t.st);
  w.clock.tick(1000);
  assert.equal(later.account.state(), 'choose');
});

test('a TV whose clock is hours off neither loses to the phone nor drowns it', () => {
  for (const skew of [-5 * 60 * MIN, 5 * 60 * MIN]) {
    const w = world();
    const t = w.tv(null, skew);
    t.watch(2, 100);
    w.clock.tick(MIN);
    w.account.phone.watch(phoneRow(1, 1000));
    t.signIn();
    w.clock.tick(MIN);
    t.watch(1, 2000).settle();
    assert.equal(w.account.phone.history()[0].positionMs, 2000000);
    w.clock.tick(MIN);
    w.account.phone.watch(phoneRow(1, 3000));
    t.settle();
    assert.equal(t.store.progress('uzbeklar', film(1).url).position, 3000);
    assert.deepEqual(t.titles(), ['Film 1', 'Film 2']);
    const drift = Math.abs(Date.parse(w.account.phone.history()[1].watchedAt) - w.clock.now());
    assert.ok(drift < 10 * MIN, 'watched ' + drift / MIN + ' min away from the real time');
  }
});

test('a full list on the account is not pushed over by a guest\'s titles, which wait on the TV', () => {
  const w = world();
  for (let i = 0; i < 199; i++) w.account.phone.add({ provider: 'uzbeklar', contentUrl: film(1000 + i).url, title: 'Old ' + i });
  const t = w.tv();
  t.store.toggleMyList(film(1));
  t.store.toggleMyList(film(2));
  t.signIn();
  w.clock.tick(3 * MIN);
  const titles = w.account.phone.favorites().map((f) => f.title);
  assert.equal(titles.length, 200);
  assert.ok(titles.includes('Old 0'), 'the oldest title is still there');
  assert.ok(titles.includes('Film 1'));
  assert.ok(t.list().includes('Film 2'));
});

test('a link with and without its last slash is one title', () => {
  const w = world();
  w.account.phone.add({ provider: 'uzbeklar', contentUrl: film(1).url + '/', title: 'Film 1' });
  w.account.phone.watch(Object.assign(phoneRow(1, 100), { contentUrl: film(1).url + '/' }));
  const t = w.tv().signIn();
  assert.equal(t.store.inMyList('uzbeklar', film(1).url), true);
  t.watch(1, 200).settle();
  assert.equal(w.account.phone.history().length, 1);
  t.store.toggleMyList(film(1));
  w.clock.tick(5000);
  assert.deepEqual(w.account.phone.favorites(), []);
});

test('changing your mind while the first change is on its way ends as you left it', () => {
  const w = world();
  const t = w.tv().signIn();
  t.store.toggleMyList(film(1));
  // Far enough for the request to have left, not for its answer.
  w.clock.tick(1500 + 90);
  while (!w.account.log.some((r) => r.method === 'POST' && r.path === '/auth/favorites')) w.clock.tick(5);
  t.store.toggleMyList(film(1));
  assert.deepEqual(t.list(), []);
  w.clock.tick(10000);
  assert.deepEqual(w.account.phone.favorites(), []);
  assert.deepEqual(t.list(), []);
});

test('an expired access token renews itself once for everything that waits, and the new pair is kept', () => {
  const w = world({ accessLife: 900 });
  const t = w.tv().signIn();
  w.clock.tick(20 * MIN);
  w.account.log.length = 0;
  t.settle();
  t.watch(1, 100).settle();
  assert.equal(w.account.log.filter((r) => r.path === '/auth/device/refresh').length, 1);
  assert.equal(w.account.phone.history().length, 1);
  const later = w.tv(t.st);
  w.clock.tick(5000);
  assert.equal(later.account.state(), 'ready');
});

test('an outage never signs the TV out, and its tries spread out', () => {
  const w = world();
  const t = w.tv().signIn();
  w.clock.tick(20 * MIN);
  w.account.outage = 503;
  w.account.log.length = 0;
  t.session.flush();
  w.clock.tick(60 * MIN);
  assert.equal(t.account.state(), 'ready');
  assert.ok(w.account.log.length > 5 && w.account.log.length < 25, w.account.log.length + ' requests in an hour');
  w.account.outage = null;
  w.clock.tick(6 * MIN);
  t.watch(1, 100).settle();
  assert.equal(w.account.phone.history().length, 1);
});

test('a 403 of something between the TV and Sozo signs nobody out, one of Sozo itself does', () => {
  const w = world();
  const t = w.tv().signIn();
  w.clock.tick(20 * MIN);
  w.account.outage = 403;
  t.session.flush();
  w.clock.tick(10 * MIN);
  assert.equal(t.account.state(), 'ready');
  w.account.outage = null;
  w.clock.tick(10 * MIN);
  t.watch(1, 100).settle();
  assert.equal(w.account.phone.history().length, 1);
  w.clock.tick(20 * MIN);
  w.account.outage = { status: 403, body: { message: 'x', code: 'ACCOUNT_BLOCKED' } };
  t.session.flush();
  w.clock.tick(5000);
  assert.equal(t.account.state(), 'guest');
});

test('the token goes to the Sozo API alone, and never into a url, a body or the log of the browser', () => {
  const w = world();
  const said = [];
  const real = {};
  for (const k of ['log', 'info', 'warn', 'error', 'debug']) { real[k] = console[k]; console[k] = (...a) => said.push(a); }
  try {
    const t = w.tv().signIn();
    t.watch(1, 100).settle();
    t.store.toggleMyList(film(2));
    w.clock.tick(5000);
    w.account.outage = 500;
    t.settle();
  } finally { Object.assign(console, real); }
  assert.deepEqual(said, []);
  for (const url of w.account.urls) assert.match(url, /^https:\/\/apisozo\.azamov\.me\/api\/auth\/[a-z0-9/-]+$/);
  for (const r of w.account.log) {
    const body = JSON.stringify(r.body);
    if (!/device\/(refresh|logout)$/.test(r.path)) assert.equal(/refresh-s/.test(body), false, r.path);
    assert.equal(/private@example/.test(body), false);
  }
});

test('storage keeps the name and the tokens of the account, not its e-mail or its lists twice', () => {
  const w = world();
  const t = w.tv().signIn();
  const saved = JSON.parse(t.st.data[Store.PREFIX + 'account']);
  assert.deepEqual(Object.keys(saved).sort(), ['access', 'profile', 'profiles', 'refresh', 'until', 'user']);
  assert.deepEqual(saved.user, { id: 'u1', name: 'Aziz' });
});

function pairing(w) {
  const states = [];
  const store = Store.create(memoryStorage());
  const heard = [];
  const account = Account.create({ store, onChange: (why) => heard.push(why), xhr: fakeXhr(w.account, w.clock), setTimeout: w.clock.setTimeout, clearTimeout: w.clock.clearTimeout, now: w.clock.now });
  const pair = account.pair('LG TV', (s) => states.push(s));
  w.clock.tick(1000);
  return { states, pair, account, heard, last: () => states[states.length - 1] };
}
const asks = (w) => w.account.log.filter((r) => r.path === '/auth/device/token').length;

test('pairing: a code with its link, asked about every three seconds, gone from the air once left', () => {
  const w = world();
  const p = pairing(w);
  assert.deepEqual(p.states.map((s) => s.phase), ['loading', 'code']);
  assert.equal(p.last().url, 'https://sozo.azamov.me/link/' + p.last().code);
  w.clock.tick(30000);
  assert.ok(asks(w) >= 9 && asks(w) <= 10, asks(w) + ' in 30 s');
  p.pair.stop();
  const before = asks(w);
  w.clock.tick(MIN);
  assert.equal(asks(w), before);
  assert.equal(w.clock.pending(), 0);
});

test('pairing: an outage slows the asking down and is said, and the approval still arrives', () => {
  const w = world();
  const p = pairing(w);
  w.account.outage = true;
  w.clock.tick(2 * MIN);
  assert.equal(p.last().troubled, true);
  assert.ok(asks(w) < 10, asks(w) + ' in two minutes');
  w.account.outage = null;
  w.account.phone.approve();
  w.clock.tick(31000);
  assert.deepEqual(p.heard, ['signedIn']);
  assert.equal(p.account.state(), 'choose');
});

test('pairing: an unused code renews itself once, then waits for the viewer', () => {
  const w = world();
  const p = pairing(w);
  const first = p.last().code;
  w.clock.tick(11 * MIN);
  assert.notEqual(p.last().code, first);
  assert.equal(p.last().phase, 'code');
  w.clock.tick(11 * MIN);
  assert.equal(p.last().phase, 'expired');
  const before = asks(w);
  w.clock.tick(10 * MIN);
  assert.equal(asks(w), before, 'a TV left alone stops asking');
  p.pair.renew();
  w.clock.tick(1000);
  assert.equal(p.last().phase, 'code');
});

test('pairing: hidden behind another app it is silent, and asks at once on return', () => {
  const w = world();
  const p = pairing(w);
  p.pair.pause();
  const before = asks(w);
  w.clock.tick(MIN);
  assert.equal(asks(w), before);
  w.account.phone.approve();
  p.pair.resume();
  w.clock.tick(100);
  assert.deepEqual(p.heard, ['signedIn']);
});

test('pairing: approved in the moment the viewer leaves still signs in, because the tokens come once', () => {
  const w = world();
  const p = pairing(w);
  w.account.phone.approve();
  const before = asks(w);
  while (asks(w) === before) w.clock.tick(5);
  p.pair.stop();
  w.clock.tick(1000);
  assert.deepEqual(p.heard, ['signedIn']);
});

test('pairing: no code at all says why', () => {
  const w = world();
  w.account.outage = 503;
  const p = pairing(w);
  assert.equal(p.last().phase, 'failed');
  assert.equal(p.last().err.status, 503);
});

test('sync: too many requests waits out the minute, and an edit the account refuses is not repeated for ever', () => {
  const clock = fakeClock();
  const lib = Library.create({ blob: null, now: clock.now, save() {} });
  lib.toggleMyList(film(1));
  const log = [];
  let answer = () => null;
  const sync = Sync.create({
    library: lib, setTimeout: clock.setTimeout, clearTimeout: clock.clearTimeout,
    request(method, path, body, cb) {
      log.push(method + ' ' + path);
      const err = answer(method, path);
      cb(err, err ? undefined : { items: [], serverTime: new Date(clock.now()).toISOString() });
    }
  });
  answer = (m) => (m === 'GET' ? { kind: 'http', status: 429 } : null);
  sync.run();
  const n = log.length;
  clock.tick(60000);
  assert.equal(log.length, n);
  answer = (m, path) => (m === 'POST' && path === 'favorites' ? { kind: 'http', status: 400 } : null);
  clock.tick(10000);
  assert.equal(log.filter((x) => x === 'POST favorites').length, 1);
  assert.deepEqual(lib.myList(), []);
  sync.run();
  assert.equal(log.filter((x) => x === 'POST favorites').length, 1);
});
