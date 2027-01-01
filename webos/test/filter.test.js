'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { Filter, fixture } = require('./helper.js');
const { HARMLESS, ADULT, KIDS_TOO, FAMILY } = require('./fixtures/adult-table.js');

const hidden = ([title, description]) => Filter.isAdultCard({ title, description, contentUrl: 'u' });
const asKid = (fn) => { Filter.kidsWhen(() => true); try { fn(); } finally { Filter.kidsWhen(() => false); } };

test('blocks the adult titles measured on production', () => {
  for (const t of ['MILF Juggs 2 (2021) +18 XXX', 'Mommy XXX', 'X.X.X: Uncensored', 'Erotic Ghost Story 1990', 'Monica Sex', 'Music Box Sexy (CZ)', 'Хентай', 'эротика', 'секс', 'kattalar uchun', '18+ only']) {
    assert.equal(Filter.isAdultText(t), true, t);
  }
});

test('lets ordinary titles through, and does not match years', () => {
  for (const t of ['Muhabbat gipotezasi', "A Dog's Perfect Christmas", 'Аой Ашито 2', 'Blade Runner 2049', 'Top 18 Goals', 'Sussex Gardens', 'Essex']) {
    assert.equal(Filter.isAdultText(t), false, t);
  }
});

test('text that only reads as adult after cleaning is caught, in the form it would be shown', () => {
  for (const t of ['18&nbsp;+', 'P&#111;rn Star', '&#72;entai Girls', 'Эро&#1090;ика', '18<b>+</b>', 'Kattalar  uchun', 'kattalar\u00a0uchun', 'H<b>en</b>tai']) {
    assert.equal(Filter.isAdultText(t), true, t);
  }
  assert.deepEqual(Filter.cards([{ title: 'P&#111;rn Star', contentUrl: 'u' }], 'a'), []);
  assert.equal(Filter.isAdultDetail({ title: 'x', description: '&#72;entai' }), true);
});

test('Russian and Uzbek age wording and compounds are caught', () => {
  for (const t of ['Только для взрослых', 'Контент для  взрослых', 'только взрослым', 'взрослое кино', '18 лет', '18 yosh', '18 yoshdan', 'softporn', 'ХХХ', 'Фильм ххх 2', 'катталар учун']) {
    assert.equal(Filter.isAdultText(t), true, t);
  }
});

test('ordinary Russian about growing up stays: measured on live anilibria and animevost pages', () => {
  for (const t of ['Повзрослев, он покинул родные края', 'непростой путь взросления', 'готовят подростков ко взрослой жизни', 'Лестница во взрослую жизнь', 'меняются, взрослеют', 'Мне 2018 лет', 'Top 18 Goals', 'Хроники 2018 yosh']) {
    assert.equal(Filter.isAdultText(t), false, t);
  }
});

test('null and odd values are safe', () => {
  for (const v of [null, undefined, 0, 12, true, {}, []]) assert.equal(Filter.isAdultText(v), false);
});

test('cards drop adult, foreign and url-less cards and duplicates', () => {
  const list = [
    { provider: 'a', title: 'Good', contentUrl: 'u1' },
    { provider: 'a', title: 'Good again', contentUrl: 'u1' },
    { provider: 'a', title: 'Bad XXX', contentUrl: 'u2' },
    { provider: 'b', title: 'Foreign', contentUrl: 'u3' },
    { provider: 'a', title: 'No url' },
    { provider: 'a', slug: 'only-slug' },
    { provider: 'a', title: 'Clean', description: 'Erotic thriller', contentUrl: 'u4' },
    { provider: 'a', title: 'Genre', genres: ['Hentai'], contentUrl: 'u5' },
    { provider: 'a', title: 'Alt', altTitles: ['Porn thing'], contentUrl: 'u6' },
    { provider: 'a', title: 'Cat', category: 'adult', contentUrl: 'u7' },
    { provider: 'a', title: 'Url', contentUrl: 'https://x/watch/sexy-film' },
    null, 7
  ];
  const urls = Filter.cards(list, 'a').map((c) => c.contentUrl || c.slug);
  assert.deepEqual(urls, ['u1', 'only-slug']);
});

test('sections drop adult labels and empty sections', () => {
  const out = Filter.sections([
    { key: 'a', label: 'Fine', items: [{ title: 'x', contentUrl: 'u' }] },
    { key: 'b', label: 'Adult', items: [{ title: 'y', contentUrl: 'v' }] },
    { key: 'c', label: 'Empty after filter', items: [{ title: 'XXX', contentUrl: 'w' }] }
  ], 'p');
  assert.deepEqual(out.map((s) => s.key), ['a']);
});

test('category labels and episodes are filtered', () => {
  assert.deepEqual(Filter.labels([{ slug: 'erotika', label: 'Erotic' }, { slug: 'drama', label: 'Drama' }, { label: 'noslug' }]).map((x) => x.slug), ['drama']);
  assert.equal(Filter.episodes([{ label: 'Ep 1' }, { label: 'Uncensored cut' }, { overview: 'порно' }]).length, 1);
});

test('real fixtures survive the filter', () => {
  const home = fixture('home_vidapi');
  assert.ok(Filter.sections(home.sections, 'vidapi').length > 0);
  assert.ok(Filter.cards(fixture('latest_uzbeklar').items, 'uzbeklar').length > 0);
  assert.equal(Filter.isAdultDetail(fixture('detail_anilibria')), false);
});

test('the table: ordinary titles and stories stay, adult ones go, in English, Russian and Uzbek', () => {
  assert.ok(HARMLESS.length >= 100 && ADULT.length >= 100);
  assert.deepEqual(HARMLESS.filter(hidden), [], 'hidden for nothing');
  assert.deepEqual(ADULT.filter((r) => !hidden(r)), [], 'adult and shown');
  assert.deepEqual(KIDS_TOO.filter(hidden), [], 'only a child does not get these');
});

test('the table for a child: stricter, and family films stay', () => asKid(() => {
  assert.deepEqual(ADULT.concat(KIDS_TOO).filter((r) => !hidden(r)), [], 'shown to a child');
  assert.deepEqual(FAMILY.filter(hidden), [], 'hidden from a child for nothing');
}));

test('a genre names its titles, so the bare word counts there', () => {
  for (const g of ['Adult', 'Sex', '18+', 'Эротика', 'Секс', 'Для взрослых', 'Kattalar uchun', { name: 'Erotic' }]) {
    assert.equal(Filter.isAdultCard({ title: 'x', genres: [g], contentUrl: 'u' }), true, JSON.stringify(g));
  }
  for (const g of ['Young Adult', 'Adult Animation', 'Мультфильмы для взрослых', 'Ecchi', 'Этти', 'Drama']) {
    assert.equal(Filter.isAdultCard({ title: 'x', genres: [g], contentUrl: 'u' }), false, g);
  }
  asKid(() => assert.equal(Filter.isAdultCard({ title: 'x', genres: ['Этти'], contentUrl: 'u' }), true));
});

test('an address is read as the title it holds', () => {
  for (const u of ['https://x.test/123-sex-education.html', 'https://x.test/film/the-naked-gun/', 'https://x.test/18-let-spustya', 'https://x.test/a?ref=xxx']) {
    assert.equal(Filter.isAdultTitle('x', u), false, u);
  }
  for (const u of ['https://x.test/erotika/123-film.html', 'https://x.test/12-mommy-xxx.html', 'https://x.test/watch/monica-sex', 'https://x.test/%D1%8D%D1%80%D0%BE%D1%82%D0%B8%D0%BA%D0%B0/1']) {
    assert.equal(Filter.isAdultTitle('x', u), true, u);
  }
  assert.equal(Filter.isAdultTitle('xXx', 'https://x.test/77-xxx.html'), false);
});

test('what the server marked as adult by its certificate goes too', () => {
  assert.equal(Filter.isAdultCard({ title: 'Quiet Night', contentUrl: 'u', adultRated: true }), true);
});

test('a long text is judged at once', () => {
  const at = Date.now();
  for (const piece of ['18 yoshga to\'lma ', 'для детей и ', 'bolalar va ', 'porn- ', 'до 18 лет ']) Filter.isAdultCard({ title: 'x', contentUrl: 'u', description: piece.repeat(5000) });
  assert.ok(Date.now() - at < 1000, (Date.now() - at) + ' ms');
});
