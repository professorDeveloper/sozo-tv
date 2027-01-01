(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // Reduces risk only: an adult film with an innocent title gets through. The server sorts by certification and
  // its title rules are the model for these (adultFilter in sozo-backend), but what a source's script finds on the
  // TV never passes it. Chromium 53 has no lookbehind, so what may not stand before a word is matched with it.

  // Whether a child may be watching. Sozo.Session knows.
  var kids = function () { return false; };

  // One expression out of several. AGES and WHO stand for what is put in their place.
  function oneOf(parts, flags, ages) {
    return new RegExp(parts.map(function (p) { return p.source; }).join('|').replace(/AGES/g, ages || '').replace(/WHO/g, WHO), flags);
  }

  var WHO = 'girls?|wom[ae]n|ladies|lady|babes?|models?|nurses?|teachers?|maids?|secretar(?:y|ies)|wife|wives|housewi(?:fe|ves)';

  // Ordinary uses of the words below. They are taken out before the text is looked at.
  var HARMLESS = oneOf([
    /\b(?:wrestlemania|bowl|olympiad|games)\s+xxx\b|\bxxx(?=\s+(?:summer|winter|olympi))/,
    /\bxxx\W{1,3}(?=(?:the\s+)?(?:return\s+of\s+xander|state\s+of\s+the\s+union|next\s+level|2002))/,
    /\byoung[\s-]+adults?\b|\b(?:same|opposite)[\s-]sex\b|\bnaked\s+mole\b/,
    /\bfor\s+adults\s+(?:and|&)\s+(?:kids|children)\b|\bchildren\s+and\s+for\s+adults\b/,
    /дет(?:ей|ям)[,\s]+(?:и|так\s+и|а\s+также)\s+для\s+взрослых|для\s+взрослых\s*(?:,|и)\s*(?:для\s+)?(?:дет|малыш)/,
    /не\s+для\s+взрослых|гол(?:ый|ого|ом|ому|ым)\s+корол[а-яё]+/,
    /bola[a-z']*\s+(?:va|ham|hamda|uchun)\s[^.!?]{0,15}kattalar\s+uchun|бола[а-яёўқғҳ]*\s+(?:ва|ҳам|ҳамда|учун)\s[^.!?]{0,15}катталар\s+учун/
  ], 'gi');

  // The same for cartoons and tales made for grown-ups, which a child does not get.
  var GROWN_UP = oneOf([
    /\badults?[\s-]+(?:anim\w*|cartoons?|swim)\b|\b(?:the|an?|my|his|her|last|billionaire)\s+playboys?\b/,
    /(?:мульт|аниме|анимац|сказк|комикс)[а-яё]*(?:\s+[а-яё]+){0,2}\s+для\s+взрослых|взросл[а-яё]+\s+(?:мульт|анимац)[а-яё]*/,
    /kattalar\s+uchun\s+(?:\w+\s+)?(?:mult|ertak|anim)[a-z']*|катталар\s+учун\s+(?:мульт|эртак|аним)[а-яё]*/
  ], 'gi');

  // Said of adult entries only, wherever they stand.
  var WORDS = [
    /hentai|softcore|\bx-rated\b|\brated\s+x\b|\bgang\s?bangs?\b|\bbrazzers\b|\br-?18\b|(?:^|[^а-яё])хентай/,
    /\badults?[\s-]+only\b|\bonly\s+for\s+adults\b|\badult\s+(?:films?|movies?|videos?|content|entertainment|cinema|channels?|sites?)\b(?!\s+(?:star|actor|actress|director|producer|industry))/,
    /только\s+(?:для\s+)?взрослы[хм]|(?:фильм|кино|видео|ролик|контент|сайт|канал)[а-яё]*\s+(?:только\s+)?для\s+взрослых/,
    /взросл(?:ый|ое|ого|ые|ых)\s+(?:контент|кино|видео|фильм)|kattalar\s+uchun|катталар\s+учун/
  ];

  // An age by itself is a mark, as in "18+" and "(18 лет)". In a story it is somebody's age, unless the sentence
  // is about who may watch.
  var MARKS = [
    /(?:^|[^0-9])(?:AGES)\s*\+|\+\s*(?:AGES)(?![0-9])/,
    /^[^0-9a-zа-яё]*(?:(?:от|с|до|старше)\s+)?(?:AGES)\s*(?:лет|года|yosh(?:dan|gacha)?|ёш(?:дан|гача)?)[^0-9a-zа-яё]*$/,
    /\(\s*(?:AGES)\s*(?:лет|yosh|ёш)\s*\)|(?:AGES)\s*лет\s+и\s+старше/,
    /(?:просмотр|возрастн)[^.!?]{0,40}\s(?:AGES)\s*(?:-?ти\s*)?лет|(?:для|только|строго|зрител[а-яё]*|\sлиц(?:ам)?)\s+(?:[а-яё]+\s+)?(?:старше|от|с|после)\s+(?:AGES)\s*лет/,
    /(?:запре|не\s+рекоменд|не\s+допуск)[^.!?]{0,40}\sдо\s+(?:AGES)|до\s+(?:AGES)\s*(?:-?ти\s*)?лет[^.!?]{0,40}(?:запре|не\s+рекоменд|не\s+допуск|нельзя)/,
    /(?:AGES)\s*yosh(?:dan)?\s+(?:(?:katta|oshgan)(?:lar[a-z]*|\s+tomosha[a-z]*|(?![\sa-z]))|yuqori)/,
    /(?:AGES)\s*yosh(?:gacha|ga\s+to'lma)[^.!?]*(?:mumkin\s+emas|ta'?qiqla|man\s+et|ruxsat|tavsiya)/,
    /(?:AGES)\s*ёш(?:дан)?\s+(?:(?:катта|ошган)(?:лар[а-яў]*|\s+томоша[а-я]*|(?![\sа-яё]))|юқори)/,
    /(?:AGES)\s*ёш(?:гача|га\s+тўлма)[^.!?]*(?:мумкин\s+эмас|тақиқла|ман\s+эт|рухсат|тавсия)/,
    /\b(?:AGES)\s*(?:years?\s+)?(?:and|or|&)\s*(?:over|older|above|up)\b|\bover[\s-]?(?:AGES)s\b/,
    /\b(?:viewers?|audiences?|persons?|people)\s+(?:aged\s+|over\s+)+(?:AGES)\b|\bmust\s+be\s+(?:at\s+least\s+|over\s+)?(?:AGES)\b/
  ];

  var PORN = /(?:^|[^a-z])(?:soft|hard)?-?porn(?:o[a-z]*|s|stars?)?(?![a-z])|(?:^|[^а-яё])(?:софт|хард)?-?порно/;
  var EROTIC = /(?:^|[^a-z])[eé]r[oó]ti[a-z]|(?:^|[^а-яё])эрот/;

  // What a title calls itself. "Sex", "naked" and "голые" say nothing alone: "Monica Sex" and "Naked Girls" are
  // adult, "Sex Education", "The Opposite Sex" and "The Naked Gun" are not.
  var TITLE = oneOf([PORN, EROTIC].concat(WORDS, MARKS, [
    /\bmilfs?\b|\buncensored\b|\bplayboy\b|\bplaymen\b|\becchi\b|(?:^|[^а-яё])(?:извращ|этти(?![а-яё]))/,
    /^(?:for\s+)?adults?$|для\s+взрослых|^(?:sexy?|seks|секс)$/,
    /\b(?:hot|hard|wild|anal|oral|group|amateur|dirty|kinky|hardcore)\s+sex\b|\bsexual\s+(?:fantas|pleasure|adventure)/,
    /\b(?:sexy?|seks)[\s-]+(?:WHO|part(?:y|ies)|games?|videos?|videolar\w*|clips?|films?|movies?|kino\w*|scenes?|org(?:y|ies)|slaves?|toys?|chat|cams?|massage|shop|[0-9]+)\b/,
    /\b(?:naked|nude)\s+(?:WHO|beach(?:es)?|photos?|videos?|party|news|attraction)\b|\b(?:nudes|nudists?)\b|yalang'och\s+(?:qiz|ayol|juvon|xonim)/,
    /(?:^|[^а-яё])(?:горяч|группов|жарк|ж[её]стк|анальн|оральн|домашн|частн)[а-яё]*\s+секс|(?:^|[^а-яё])секс[\s-]*(?:видео|вечерин|игр|рабын|шоп|чат|фильм|клуб|массаж|орги)/,
    /(?:^|[^а-яё])(?:голы[ех]|обнаж[её]нн[а-яё]+|сексуальн[а-яё]+)\s+(?:девуш|девчон|женщин|красот|модел|медс[её]ст|домохоз)/
  ]), 'i', '18|21');

  // The film "xXx" and the series "xxxHOLiC" are not this.
  var XXX = /(?:^|[^A-Za-z0-9])(?:XXX|xxx|X\.X\.X\.?)(?![A-Za-z0-9])|[A-Za-z0-9]\s+Xxx(?![A-Za-z0-9])|(?:^|[^А-Яа-яЁё])(?:ХХХ|Ххх|ххх)(?![А-Яа-яЁё])/;

  // "Monica Sex" and "Music Box Sexy (CZ)": said last, after a name.
  var LAST = /(?:^|[\s:])([a-z0-9'-]+)\s+(?:sexy?|seks)(?:\s*[(\[].*)?$/i;
  var NOT_A_NAME = /^(?:about|of|than|the|an?|and|or|not|no|for|without|with|in|on|to|like|have|having|is|are|be|too|so|very|feel|my|your|our|second|third|first|weaker|fair|fairer|stronger|safe|good|bad|better|modern|talk|talking|va|emas|haqida)$/i;

  // A genre or a category says what its titles are, so the bare words count.
  var TAG = oneOf([PORN, EROTIC].concat(WORDS, MARKS, [
    /\badults?\b|\bsexy?\b|\bseks|\bnud(?:e|ity)\b|\bxxx\b|\bmilf\b|uncensored|playboy|(?:^|[^а-яё])(?:секс|ххх)|для\s+взрослых|взросл(?:ое|ый)\s/
  ]), 'i', '18|21');

  // A description tells a story, and many ordinary films are about the subject. Only what names the film itself
  // counts: "erotic drama", not "a porn star" or "her sex life".
  var DESCRIPTION = oneOf(WORDS.concat(MARKS, [
    /(?:^|[^a-z])(?:soft|hard)(?:core)?[\s-]?porn|(?:^|[^a-z])porno\s+kino/,
    /\bporn(?:o|ographic)?\s+(?:films?|movies?|videos?|parod(?:y|ies)|scenes?)\b(?!\s+(?:star|actor|actress|director|producer|industry))/,
    /(?:^|[^a-z])(?:erotica\b|erotik|erotic\s+(?:films?|movies?|drama|comedy|thriller|horror|romance|stor(?:y|ies)|series|scenes?|anthology|adventures?)\b)/,
    /(?:^|[^а-яё])(?:эротика|эротическ[а-яё]+\s+(?:фильм|кино|драм|комеди|триллер|мелодрам|ужас|истори|сериал|сцен|приключени))/,
    /(?:^|[^а-яё])(?:софт|хард)?-?порно(?:фильм|кино|видео|ролик|пароди)?(?![а-яё])/
  ]), 'i', '18|21');

  // From a child the subject is kept as well, wherever it stands.
  var CHILD = oneOf([PORN, EROTIC].concat(MARKS, [
    /\bsex(?:y|ual\w*)?\b|\bseks|(?:^|[^а-яё])секс|\b(?:naked|nude|nudity|nudist|topless)\b|(?:^|[^а-яё])(?:гол(?:ый|ая|ые|ых)|обнаж[её]нн)|yalang'och/,
    /\bfor\s+adults\b|\badults?[\s-]+(?:\w+[\s-]+)?(?:anim\w*|cartoons?|swim|humou?r|jokes|comedy|themes?|films?|movies?|stars?)\b/,
    /для\s+взрослых|взросл[а-яё]+\s+(?:юмор|шутк|мульт|анимац)|kattalar\s+uchun|катталар\s+учун/,
    /\becchi\b|(?:^|[^а-яё])этти(?![а-яё])|\bplayboys?\b|\bfetish|извращ|\borg(?:y|ies)\b|(?:^|[^а-яё])орги[яией]/,
    /\bstrip[\s-]?(?:tease|clubs?|pers?)\b|striptiz|стриптиз|\bprostitut|проститут|fohisha|фоҳиша|\bnc-?17\b|\btv-?ma\b|\br-rated\b|\brated\s+r\b/
  ]), 'i', '16|17|18|21');

  function isTitle(s) {
    var last = LAST.exec(s);
    return TITLE.test(s) || XXX.test(s) || (!!last && !NOT_A_NAME.test(last[1]));
  }

  function isTag(s) { return TAG.test(s); }

  function isDescription(s) { return DESCRIPTION.test(s) || XXX.test(s); }

  function hit(raw, test) {
    var s = raw.replace(/[\u2018\u2019\u02bb\u02bc`\u00b4]/g, "'").replace(/\s+/g, ' ').replace(/^ | $/g, '').replace(/\bxXx\b/g, ' ').replace(HARMLESS, ' ');
    if (kids()) return CHILD.test(s) || test(s);
    return test(s.replace(GROWN_UP, ' '));
  }

  // Screens show text after Model.cleanText, so that form is tested too. So is one with tags removed
  // and no space left behind, for H<b>en</b>tai.
  function found(s, test) {
    if (hit(s, test)) return true;
    if (!/[<&]/.test(s)) return false;
    var clean = Sozo.Model.cleanText;
    return hit(clean(s), test) || hit(clean(s.replace(/<[^<>]*>/g, '')), test);
  }

  // value: text, a list, or an object that carries a name.
  function any(value, test) {
    if (typeof value === 'string') return !!value && found(value, test);
    if (!value || typeof value !== 'object') return false;
    if (Array.isArray(value)) return value.some(function (v) { return any(v, test); });
    return any(value.name, test) || any(value.label, test) || any(value.title, test) || any(value.slug, test);
  }

  function isAdultText(value) { return any(value, isTitle); }
  function isAdultTag(value) { return any(value, isTag); }
  function isAdultDescription(value) { return any(value, isDescription); }

  // The words of an address. Its last part is the title again, and a folder is a category.
  function isAdultUrl(url, title) {
    if (typeof url !== 'string' || !url) return false;
    var path = url.replace(/^[a-z]+:\/\/[^\/]*/i, '').replace(/[?#].*$/, '');
    try { path = decodeURIComponent(path); } catch (e) { path = String(path); }
    if (/\bxXx\b/.test(title || '')) path = path.replace(/\bxxx\b/gi, '');
    return path.split('/').some(function (part) {
      return any(part.replace(/\.[a-z0-9]{2,5}$/i, '').replace(/[-_+]+/g, ' ').replace(/^\s*\d+\s+(?=\D)/, ''), isTitle);
    });
  }

  function isAdultTitle(title, url) { return isAdultText(title) || isAdultUrl(url, title); }

  function isAdultCard(c) {
    if (!c) return true;
    return c.adultRated === true || isAdultTitle(c.title, c.contentUrl) || isAdultUrl(c.slug, c.title) || isAdultText(c.altTitles) ||
      isAdultTag(c.genres) || isAdultTag(c.category) || isAdultDescription(c.description);
  }

  function cards(list, providerId) {
    var out = [];
    var seen = {};
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
      var c = list[i];
      if (!c || typeof c !== 'object') continue;
      if (c.provider && providerId && c.provider !== providerId) continue;
      var url = c.contentUrl || c.slug;
      if (!url || typeof url !== 'string') continue;
      if (seen['$' + url]) continue;
      if (isAdultCard(c)) continue;
      seen['$' + url] = true;
      out.push(c);
    }
    return out;
  }

  function sections(list, providerId) {
    var out = [];
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
      var s = list[i];
      if (!s || isAdultTag(s.label) || isAdultTag(s.key)) continue;
      var items = cards(s.items, providerId);
      if (!items.length) continue;
      out.push({ key: String(s.key || i), label: s.label || '', viewAll: s.viewAll || null, items: items });
    }
    return out;
  }

  function labels(list) {
    var out = [];
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
      var it = list[i];
      if (!it || !it.slug || isAdultTag(it.label) || isAdultTag(it.slug)) continue;
      out.push(it);
    }
    return out;
  }

  function isAdultDetail(d) {
    return isAdultCard(d);
  }

  function episodes(list) {
    var out = [];
    if (!Array.isArray(list)) return out;
    for (var i = 0; i < list.length; i++) {
      var e = list[i];
      if (!e || isAdultText(e.label) || isAdultText(e.title) || isAdultDescription(e.overview)) continue;
      out.push(e);
    }
    return out;
  }

  var api = {
    kidsWhen: function (fn) { kids = fn; },
    isKids: function () { return kids(); },
    isAdultText: isAdultText, isAdultTitle: isAdultTitle, isAdultDescription: isAdultDescription, isAdultCard: isAdultCard, isAdultDetail: isAdultDetail,
    cards: cards, sections: sections, labels: labels, episodes: episodes
  };
  Sozo.Filter = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
