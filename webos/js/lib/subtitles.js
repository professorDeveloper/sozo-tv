(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // Contract section 7: rendered by the app as an overlay, never as markup.

  var MAX_BYTES = 2 * 1024 * 1024;
  var MAX_CUES = 20000;

  var NAMES = {
    en: 'English', eng: 'English', ru: 'Russian', rus: 'Russian', uz: 'Uzbek', uzb: 'Uzbek',
    es: 'Spanish', spa: 'Spanish', fr: 'French', fre: 'French', fra: 'French', de: 'German', ger: 'German', deu: 'German',
    it: 'Italian', ita: 'Italian', pt: 'Portuguese', por: 'Portuguese', pob: 'Portuguese (Brazil)',
    tr: 'Turkish', tur: 'Turkish', ar: 'Arabic', ara: 'Arabic', hi: 'Hindi', hin: 'Hindi',
    ja: 'Japanese', jpn: 'Japanese', ko: 'Korean', kor: 'Korean', zh: 'Chinese', zho: 'Chinese', chi: 'Chinese',
    pl: 'Polish', pol: 'Polish', uk: 'Ukrainian', ukr: 'Ukrainian', nl: 'Dutch', dut: 'Dutch', nld: 'Dutch'
  };

  // Code, then the name in English, Uzbek and Russian. ALSO has the same languages in the same order.
  var LANGUAGES = [
    ['eng', 'English', 'Inglizcha', 'Английский'], ['rus', 'Russian', 'Ruscha', 'Русский'], ['uzb', 'Uzbek', "O'zbekcha", 'Узбекский'],
    ['spa', 'Spanish', 'Ispancha', 'Испанский'], ['fra', 'French', 'Fransuzcha', 'Французский'], ['deu', 'German', 'Nemischa', 'Немецкий'],
    ['ita', 'Italian', 'Italyancha', 'Итальянский'], ['por', 'Portuguese', 'Portugalcha', 'Португальский'],
    ['pob', 'Portuguese (Brazil)', 'Portugalcha (Braziliya)', 'Португальский (Бразилия)'], ['tur', 'Turkish', 'Turkcha', 'Турецкий'],
    ['ara', 'Arabic', 'Arabcha', 'Арабский'], ['hin', 'Hindi', 'Hindcha', 'Хинди'], ['jpn', 'Japanese', 'Yaponcha', 'Японский'],
    ['kor', 'Korean', 'Koreyscha', 'Корейский'], ['zho', 'Chinese', 'Xitoycha', 'Китайский'],
    ['zht', 'Chinese (Traditional)', "Xitoycha (an'anaviy)", 'Китайский (традиционный)'], ['zhe', 'Chinese (bilingual)', 'Xitoycha (ikki tilli)', 'Китайский (двуязычный)'],
    ['pol', 'Polish', 'Polyakcha', 'Польский'], ['ukr', 'Ukrainian', 'Ukraincha', 'Украинский'], ['nld', 'Dutch', 'Niderlandcha', 'Нидерландский'],
    ['kaz', 'Kazakh', 'Qozoqcha', 'Казахский'], ['aze', 'Azerbaijani', 'Ozarbayjoncha', 'Азербайджанский'], ['fas', 'Persian', 'Forscha', 'Персидский'],
    ['bel', 'Belarusian', 'Beloruscha', 'Белорусский'], ['ben', 'Bengali', 'Bengalcha', 'Бенгальский'], ['bos', 'Bosnian', 'Bosniyacha', 'Боснийский'],
    ['bul', 'Bulgarian', 'Bolgarcha', 'Болгарский'], ['cat', 'Catalan', 'Katalancha', 'Каталанский'], ['ces', 'Czech', 'Chexcha', 'Чешский'],
    ['dan', 'Danish', 'Datcha', 'Датский'], ['ell', 'Greek', 'Yunoncha', 'Греческий'], ['est', 'Estonian', 'Estoncha', 'Эстонский'],
    ['fin', 'Finnish', 'Fincha', 'Финский'], ['heb', 'Hebrew', 'Ivritcha', 'Иврит'], ['hrv', 'Croatian', 'Xorvatcha', 'Хорватский'],
    ['hun', 'Hungarian', 'Vengercha', 'Венгерский'], ['ind', 'Indonesian', 'Indonezcha', 'Индонезийский'], ['isl', 'Icelandic', 'Islandcha', 'Исландский'],
    ['kat', 'Georgian', 'Gruzincha', 'Грузинский'], ['lav', 'Latvian', 'Latishcha', 'Латышский'], ['lit', 'Lithuanian', 'Litvacha', 'Литовский'],
    ['mal', 'Malayalam', 'Malayalamcha', 'Малаялам'], ['mkd', 'Macedonian', 'Makedoncha', 'Македонский'], ['msa', 'Malay', 'Malaycha', 'Малайский'],
    ['nor', 'Norwegian', 'Norvegcha', 'Норвежский'], ['ron', 'Romanian', 'Rumincha', 'Румынский'], ['sin', 'Sinhala', 'Singalcha', 'Сингальский'],
    ['slk', 'Slovak', 'Slovakcha', 'Словацкий'], ['slv', 'Slovenian', 'Slovencha', 'Словенский'], ['sqi', 'Albanian', 'Albancha', 'Албанский'],
    ['srp', 'Serbian', 'Serbcha', 'Сербский'], ['swe', 'Swedish', 'Shvedcha', 'Шведский'], ['tam', 'Tamil', 'Tamilcha', 'Тамильский'],
    ['tha', 'Thai', 'Taycha', 'Тайский'], ['urd', 'Urdu', 'Urducha', 'Урду'], ['vie', 'Vietnamese', 'Vyetnamcha', 'Вьетнамский'],
    ['tgl', 'Filipino', 'Filippincha', 'Филиппинский'], ['tel', 'Telugu', 'Telugucha', 'Телугу'], ['kur', 'Kurdish', 'Kurdcha', 'Курдский'], ['mya', 'Burmese', 'Birmancha', 'Бирманский']
  ];

  var ALSO = {
    tr: 'İngilizce|Rusça|Özbekçe|İspanyolca|Fransızca|Almanca|İtalyanca|Portekizce|Portekizce (Brezilya)|Türkçe|Arapça|Hintçe|Japonca|Korece|Çince|Çince (geleneksel)|Çince (iki dilli)|Lehçe|Ukraynaca|Felemenkçe|Kazakça|Azerice|Farsça|Belarusça|Bengalce|Boşnakça|Bulgarca|Katalanca|Çekçe|Danca|Yunanca|Estonca|Fince|İbranice|Hırvatça|Macarca|Endonezce|İzlandaca|Gürcüce|Letonca|Litvanca|Malayalam|Makedonca|Malayca|Norveççe|Rumence|Seylanca|Slovakça|Slovence|Arnavutça|Sırpça|İsveççe|Tamilce|Tayca|Urduca|Vietnamca|Filipince|Telugu|Kürtçe|Birmanca',
    de: 'Englisch|Russisch|Usbekisch|Spanisch|Französisch|Deutsch|Italienisch|Portugiesisch|Portugiesisch (Brasilien)|Türkisch|Arabisch|Hindi|Japanisch|Koreanisch|Chinesisch|Chinesisch (traditionell)|Chinesisch (zweisprachig)|Polnisch|Ukrainisch|Niederländisch|Kasachisch|Aserbaidschanisch|Persisch|Belarussisch|Bengalisch|Bosnisch|Bulgarisch|Katalanisch|Tschechisch|Dänisch|Griechisch|Estnisch|Finnisch|Hebräisch|Kroatisch|Ungarisch|Indonesisch|Isländisch|Georgisch|Lettisch|Litauisch|Malayalam|Mazedonisch|Malaiisch|Norwegisch|Rumänisch|Singhalesisch|Slowakisch|Slowenisch|Albanisch|Serbisch|Schwedisch|Tamil|Thailändisch|Urdu|Vietnamesisch|Filipino|Telugu|Kurdisch|Birmanisch',
    es: 'Inglés|Ruso|Uzbeko|Español|Francés|Alemán|Italiano|Portugués|Portugués (Brasil)|Turco|Árabe|Hindi|Japonés|Coreano|Chino|Chino (tradicional)|Chino (bilingüe)|Polaco|Ucraniano|Neerlandés|Kazajo|Azerbaiyano|Persa|Bielorruso|Bengalí|Bosnio|Búlgaro|Catalán|Checo|Danés|Griego|Estonio|Finés|Hebreo|Croata|Húngaro|Indonesio|Islandés|Georgiano|Letón|Lituano|Malayálam|Macedonio|Malayo|Noruego|Rumano|Cingalés|Eslovaco|Esloveno|Albanés|Serbio|Sueco|Tamil|Tailandés|Urdu|Vietnamita|Filipino|Telugu|Kurdo|Birmano',
    fr: 'Anglais|Russe|Ouzbek|Espagnol|Français|Allemand|Italien|Portugais|Portugais (Brésil)|Turc|Arabe|Hindi|Japonais|Coréen|Chinois|Chinois (traditionnel)|Chinois (bilingue)|Polonais|Ukrainien|Néerlandais|Kazakh|Azerbaïdjanais|Persan|Biélorusse|Bengali|Bosniaque|Bulgare|Catalan|Tchèque|Danois|Grec|Estonien|Finnois|Hébreu|Croate|Hongrois|Indonésien|Islandais|Géorgien|Letton|Lituanien|Malayalam|Macédonien|Malais|Norvégien|Roumain|Cingalais|Slovaque|Slovène|Albanais|Serbe|Suédois|Tamoul|Thaï|Ourdou|Vietnamien|Filipino|Télougou|Kurde|Birman',
    pt: 'Inglês|Russo|Uzbeque|Espanhol|Francês|Alemão|Italiano|Português|Português (Brasil)|Turco|Árabe|Hindi|Japonês|Coreano|Chinês|Chinês (tradicional)|Chinês (bilíngue)|Polonês|Ucraniano|Holandês|Cazaque|Azerbaijano|Persa|Bielorrusso|Bengali|Bósnio|Búlgaro|Catalão|Tcheco|Dinamarquês|Grego|Estoniano|Finlandês|Hebraico|Croata|Húngaro|Indonésio|Islandês|Georgiano|Letão|Lituano|Malaiala|Macedônio|Malaio|Norueguês|Romeno|Cingalês|Eslovaco|Esloveno|Albanês|Sérvio|Sueco|Tâmil|Tailandês|Urdu|Vietnamita|Filipino|Télugo|Curdo|Birmanês',
    nl: 'Engels|Russisch|Oezbeeks|Spaans|Frans|Duits|Italiaans|Portugees|Portugees (Brazilië)|Turks|Arabisch|Hindi|Japans|Koreaans|Chinees|Chinees (traditioneel)|Chinees (tweetalig)|Pools|Oekraïens|Nederlands|Kazachs|Azerbeidzjaans|Perzisch|Belarussisch|Bengaals|Bosnisch|Bulgaars|Catalaans|Tsjechisch|Deens|Grieks|Estisch|Fins|Hebreeuws|Kroatisch|Hongaars|Indonesisch|IJslands|Georgisch|Lets|Litouws|Malayalam|Macedonisch|Maleis|Noors|Roemeens|Singalees|Slowaaks|Sloveens|Albanees|Servisch|Zweeds|Tamil|Thai|Urdu|Vietnamees|Filipijns|Telugu|Koerdisch|Birmaans',
    id: 'Inggris|Rusia|Uzbek|Spanyol|Prancis|Jerman|Italia|Portugis|Portugis (Brasil)|Turki|Arab|Hindi|Jepang|Korea|Tionghoa|Tionghoa (tradisional)|Tionghoa (dwibahasa)|Polski|Ukraina|Belanda|Kazakh|Azerbaijani|Persia|Belarusia|Bengali|Bosnia|Bulgaria|Katalan|Ceko|Dansk|Yunani|Estonia|Suomi|Ibrani|Kroasia|Hungaria|Indonesia|Islandia|Georgia|Latvia|Lituania|Malayalam|Makedonia|Melayu|Norwegia|Rumania|Sinhala|Slovak|Slovenia|Albania|Serbia|Swedia|Tamil|Thai|Urdu|Vietnam|Filipino|Telugu|Kurdi|Burma'
  };

  // What a viewer reads besides their own language, which comes first.
  var READS = { uz: ['ru', 'en'] };
  var YEAR_GAP = 1;
  var SIZES = ['small', 'normal', 'large', 'huge'];

  var LANGUAGE_WORDS = {
    en: /^(en|eng|english)\b/i,
    ru: /^(ru|rus|russian|русский)/i,
    uz: /^(uz|uzb|uzbek|o['ʻ’`]?zbek)/i,
    tr: /^(tr|tur|turkish|türkçe)\b/i,
    de: /^(de|ger|deu|german|deutsch)\b/i,
    es: /^(es|spa|spanish|español|castellano)\b/i,
    fr: /^(fr|fre|fra|french|français)\b/i,
    pt: /^(pt|por|pob|portuguese|português)\b/i,
    nl: /^(nl|dut|nld|dutch|nederlands)\b/i,
    id: /^(id|ind|indonesian|(bahasa )?indonesia)\b/i
  };

  function str(v) {
    return typeof v === 'string' ? v.trim() : '';
  }

  function size(saved) { return SIZES.indexOf(saved) >= 0 ? saved : 'normal'; }

  function prettyLabel(raw) {
    var clean = Sozo.Model.cleanText(raw);
    var key = clean.toLowerCase();
    return Object.prototype.hasOwnProperty.call(NAMES, key) ? NAMES[key] : clean;
  }

  // A track's label in the viewer's language. The stored choice stays in English.
  function shownLabel(label, uiLang) {
    var at = { uz: 2, ru: 3 }[uiLang];
    var m = /^(.*?)( \d+)?$/.exec(label);
    if (!m || (!at && !ALSO[uiLang])) return label;
    for (var i = 0; i < LANGUAGES.length; i++) {
      if (LANGUAGES[i][1] === m[1]) return (at ? LANGUAGES[i][at] : ALSO[uiLang].split('|')[i]) + (m[2] || '');
    }
    return label;
  }

  // A track's own name or language code, as in "hin", for the viewer to read.
  function trackName(raw, uiLang) { return shownLabel(prettyLabel(raw), uiLang); }

  function matchesLanguage(label, lang) {
    var re = LANGUAGE_WORDS[lang];
    return !!re && re.test(label);
  }

  function emptyHeaders(h) {
    if (!h || typeof h !== 'object') return true;
    for (var k in h) if (Object.prototype.hasOwnProperty.call(h, k)) return false;
    return true;
  }

  // Skips what a web player cannot fetch, de-duplicates, and lists the viewer's language first.
  function eligible(envelope, uiLang) {
    var list = envelope && Array.isArray(envelope.subtitles) ? envelope.subtitles : [];
    var seen = {};
    var labels = {};
    var mine = [];
    var rest = [];
    for (var i = 0; i < list.length; i++) {
      var s = list[i];
      if (!s || typeof s !== 'object') continue;
      var file = str(s.file) || str(s.url) || str(s.src);
      if (!Sozo.Model.isPublicUrl(file) || /\.m3u8(\?|#|$)/i.test(file)) continue;
      if (!emptyHeaders(s.headers) || s.cipher || seen['$' + file]) continue;
      seen['$' + file] = 1;
      var label = prettyLabel(str(s.label) || str(s.lang) || str(s.language));
      if (Sozo.Filter && Sozo.Filter.isAdultText(label)) continue;
      var base = label || 'Subtitles';
      labels[base] = (labels[base] || 0) + 1;
      var track = {
        file: file, base: base, label: labels[base] > 1 ? base + ' ' + labels[base] : base,
        isDefault: s['default'] === true
      };
      (matchesLanguage(base, uiLang) ? mine : rest).push(track);
    }
    return mine.concat(rest);
  }

  // remembered is the viewer's own earlier choice: 'off', a label, or null when they never chose.
  function pickDefault(tracks, uiLang, remembered) {
    var i;
    if (remembered === 'off') return null;
    if (remembered) {
      for (i = 0; i < tracks.length; i++) if (tracks[i].base === remembered) return tracks[i];
    }
    for (i = 0; i < tracks.length; i++) {
      if (tracks[i].isDefault && matchesLanguage(tracks[i].base, uiLang)) return tracks[i];
    }
    return null;
  }

  var SEASON = /(?:^|[\s,.:\-–—(])(?:(?:season|сезон|fasl|mavsum)\s*0*(\d{1,2})(?!\d)|0*(\d{1,2})\s*-?\s*(?:season|сезон|fasl|mavsum)|(\d)(?:st|nd|rd|th)\s+season)/i;

  // What to look a title up by, or null when a search would not find the right one.
  // season and episode are null for a film. later: the title itself names a later season.
  function question(title, year, episode) {
    var name = Sozo.Model.cleanText(title);
    var m = SEASON.exec(name);
    var its = m ? parseInt(m[1] || m[2] || m[3], 10) : null;
    if (m && m.index > 0) name = name.slice(0, m.index);
    name = name.replace(/\(.*?\)|\[.*?\]/g, ' ').replace(/\s+/g, ' ').replace(/^[\s.,:\-–—]+|[\s.,:\-–—(]+$/g, '');
    if (!name) return null;
    var q = { title: name, year: parseInt(year, 10) || null, season: null, episode: null, later: its > 1 };
    if (!episode) return q;
    var season = Sozo.Model.seasonOf(episode);
    var number = Number(Sozo.Model.str(episode.episode));
    // Specials are numbered differently everywhere.
    if (season === 0 || !(number > 0)) return null;
    q.season = season || its || 1;
    q.episode = number;
    return q;
  }

  function plain(name) { return str(name).toLowerCase().replace(/[^a-z0-9а-яё]+/g, ''); }

  // The catalogue's entry for a question. It answers a name it does not know with something else, and another
  // title would bring the wrong words. A name in another language cannot be compared, so the year decides.
  function match(metas, q) {
    var list = (Array.isArray(metas) ? metas : []).filter(function (m) { return m && /^tt\d+$/.test(m.id); });
    if (!q.year) return list[0] || null;
    var fits = list.filter(function (m) {
      var made = parseInt(m.releaseInfo, 10);
      if (!made) return false;
      if (Math.abs(made - q.year) <= YEAR_GAP) return true;
      // Sources give a later season its own year.
      return q.season !== null && made < q.year && (q.later || plain(m.name) === plain(q.title));
    });
    var exact = fits.filter(function (m) { return parseInt(m.releaseInfo, 10) === q.year; });
    return (q.season > 1 ? null : exact[0]) || fits[0] || null;
  }

  // The answer of the search as tracks: the languages the viewer is likely to read first, then by name.
  function online(body, uiLang) {
    var list = body && Array.isArray(body.items) ? body.items : [];
    var tracks = eligible({
      subtitles: list.filter(function (s) { return !!s; }).map(function (s) {
        var code = str(s.language) || str(s.lang);
        return { file: s.file || s.url, cipher: s.cipher, headers: s.headers, label: NAMES[code.toLowerCase()] || (str(s.label) || str(s.display) || code).replace(/ · \d+$/, '') };
      })
    }, uiLang);
    var reads = [uiLang].concat(READS[uiLang] || ['en']);
    function rank(t) {
      for (var i = 0; i < reads.length; i++) if (matchesLanguage(t.base, reads[i])) return i;
      return reads.length;
    }
    return tracks.map(function (t, i) {
      t.isDefault = false;
      return { t: t, rank: rank(t), name: shownLabel(t.base, uiLang), i: i };
    }).sort(function (a, b) {
      return a.rank - b.rank || (a.name < b.name ? -1 : a.name > b.name ? 1 : a.i - b.i);
    }).map(function (x) { return x.t; });
  }

  function seconds(stamp) {
    var m = /^(?:(\d+):)?(\d{1,2}):(\d{1,2})[.,](\d{1,3})$/.exec(stamp);
    if (!m) return null;
    var ms = (m[4] + '00').slice(0, 3);
    return (m[1] ? parseInt(m[1], 10) * 3600 : 0) + parseInt(m[2], 10) * 60 + parseInt(m[3], 10) + parseInt(ms, 10) / 1000;
  }

  function cleanCue(lines) {
    var joined = lines.join('\n').replace(/\{\\[^{}]*\}/g, '');
    return Sozo.Model.cleanText(joined);
  }

  // WebVTT or SRT as plain text. Returns null for anything that is not subtitles, such as a web page.
  function parse(raw) {
    if (typeof raw !== 'string' || !raw || raw.length > MAX_BYTES) return null;
    var body = raw.replace(/^﻿/, '').replace(/\r\n?/g, '\n');
    if (/^\s*<(!doctype|html|\?xml|head|body)\b/i.test(body)) return null;
    var blocks = body.split(/\n\s*\n/);
    var cues = [];
    for (var b = 0; b < blocks.length && cues.length < MAX_CUES; b++) {
      var lines = blocks[b].replace(/^\n+/, '').split('\n');
      var at = -1;
      for (var l = 0; l < lines.length && l < 3; l++) {
        if (lines[l].indexOf('-->') >= 0) { at = l; break; }
      }
      if (at < 0) continue;
      var parts = lines[at].split('-->');
      var start = seconds(str(parts[0]));
      var end = seconds(str(parts[1]).split(/\s+/)[0]);
      if (start === null || end === null || end <= start) continue;
      var cueText = cleanCue(lines.slice(at + 1));
      if (cueText) cues.push({ start: start, end: end, text: cueText });
    }
    if (!cues.length) return null;
    cues.sort(function (x, y) { return x.start - y.start; });
    return cues;
  }

  // Text for time t. Overlapping cues are shown together, as a player would.
  function textAt(cues, t) {
    if (!cues || !cues.length) return '';
    var lo = 0;
    var hi = cues.length - 1;
    var last = -1;
    while (lo <= hi) {
      var mid = (lo + hi) >> 1;
      if (cues[mid].start <= t) { last = mid; lo = mid + 1; } else hi = mid - 1;
    }
    var out = [];
    for (var i = last; i >= 0 && i > last - 6; i--) {
      if (cues[i].end > t) out.unshift(cues[i].text);
    }
    return out.join('\n');
  }

  LANGUAGES.forEach(function (l) { if (!NAMES[l[0]]) NAMES[l[0]] = l[1]; });

  var api = { MAX_BYTES: MAX_BYTES, SIZES: SIZES, size: size, eligible: eligible, shownLabel: shownLabel, trackName: trackName, question: question, match: match, online: online, pickDefault: pickDefault, parse: parse, textAt: textAt, matchesLanguage: matchesLanguage };
  Sozo.Subtitles = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
