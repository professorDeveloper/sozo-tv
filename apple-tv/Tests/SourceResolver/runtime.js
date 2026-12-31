// ═══════════════════════════════════════════════════════════════════════════
// Soplay Extractor Runtime v2
// Flutter JS engine da ishga tushadigan universal runtime
// Hamma extractor shu runtime ustida ishlaydi
// ═══════════════════════════════════════════════════════════════════════════

// ─── HTTP (Dart bridge orqali) ───────────────────────────────────────────
// dartFetch — Flutter tomondan beriladi (Dart dio orqali HTTP qiladi)
// Signature: dartFetch({ method, url, headers, body }) → { status, data, headers }

async function http_get(url, headers) {
  const r = await dartFetch({ method: 'GET', url: url, headers: headers || {} });
  return r.data;
}

async function http_post(url, body, headers) {
  const r = await dartFetch({ method: 'POST', url: url, headers: headers || {}, body: body });
  return r.data;
}

async function http_json(url, headers) {
  const raw = await http_get(url, headers);
  return typeof raw === 'string' ? JSON.parse(raw) : raw;
}

async function http_head(url, headers) {
  const r = await dartFetch({ method: 'HEAD', url: url, headers: headers || {} });
  return { status: r.status, headers: r.headers || {} };
}

// ─── Mini HTML Parser ────────────────────────────────────────────────────
// cheerio o'rniga — CSS selector bilan HTML parse qiladi
// Supports: tag, .class, #id, [attr], [attr=value], tag.class, parent child

class HTMLNode {
  constructor(tag, attrs, children, text) {
    this.tag = (tag || '').toLowerCase();
    this.attrs = attrs || {};
    this.children = children || [];
    this.text = text || '';
    this._raw = '';
  }

  getAttribute(name) {
    return this.attrs[name] || null;
  }

  get textContent() {
    if (this.text) return this.text;
    return this.children.map(c => c.textContent).join('').trim();
  }

  get innerHTML() {
    return this._raw || '';
  }

  querySelector(selector) {
    const results = this._query(selector);
    return results[0] || null;
  }

  querySelectorAll(selector) {
    return this._query(selector);
  }

  _query(selector) {
    const parts = selector.split(/\s*,\s*/);
    const results = [];
    for (const part of parts) {
      this._walk(part.trim().split(/\s+/), 0, results);
    }
    return results;
  }

  _walk(selParts, depth, results) {
    if (depth >= selParts.length) { results.push(this); return; }
    const sel = selParts[depth];
    const isLast = depth === selParts.length - 1;
    for (const child of this.children) {
      if (child._matches(sel)) {
        if (isLast) results.push(child);
        else child._walk(selParts, depth + 1, results);
      }
      child._walk(selParts, depth, results);
    }
  }

  _matches(sel) {
    // [attr=value]
    const attrMatch = sel.match(/^\[([a-z_-]+)(?:([~|^$*]?)=["']?([^"'\]]+)["']?)?\]$/i);
    if (attrMatch) {
      const [, name, op, val] = attrMatch;
      const a = this.attrs[name];
      if (a == null) return false;
      if (!val) return true;
      if (!op || op === '') return a === val;
      if (op === '*') return a.includes(val);
      if (op === '^') return a.startsWith(val);
      if (op === '$') return a.endsWith(val);
      if (op === '~') return a.split(/\s+/).includes(val);
      return a === val;
    }

    let tag = '', cls = '', id = '', attrs = [];
    const rem = sel.replace(/#([a-z0-9_-]+)/gi, (_, i) => { id = i; return ''; })
                   .replace(/\.([a-z0-9_-]+)/gi, (_, c) => { cls = c; return ''; })
                   .replace(/\[([^\]]+)\]/g, (_, a) => { attrs.push(a); return ''; });
    tag = rem.trim().toLowerCase();

    if (tag && this.tag !== tag) return false;
    if (id && this.attrs.id !== id) return false;
    if (cls && !(this.attrs.class || '').split(/\s+/).includes(cls)) return false;
    for (const a of attrs) {
      const m = a.match(/^([a-z_-]+)(?:([~|^$*]?)=["']?([^"'\]]+)["']?)?$/i);
      if (!m) continue;
      const av = this.attrs[m[1]];
      if (av == null) return false;
      if (m[3]) {
        if (!m[2] && av !== m[3]) return false;
        if (m[2] === '*' && !av.includes(m[3])) return false;
      }
    }
    return true;
  }
}

function parseHTML(html) {
  const root = new HTMLNode('root', {}, []);
  if (!html) return root;

  const stack = [root];
  const tagRe = /<\/?([a-z][a-z0-9]*)\b([^>]*)?\/?>/gi;
  const attrRe = /([a-z_-][\w-]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|(\S+)))?/gi;
  const voidTags = new Set(['br','hr','img','input','meta','link','source','embed','area','base','col','track','wbr']);

  let lastIndex = 0;
  let match;

  while ((match = tagRe.exec(html)) !== null) {
    // Text before tag
    if (match.index > lastIndex) {
      const text = html.slice(lastIndex, match.index).replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#039;|&#x27;/g, "'").replace(/&#(\d+);/g, (_, n) => String.fromCharCode(n)).replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCharCode(parseInt(n, 16))).trim();
      if (text) {
        const parent = stack[stack.length - 1];
        parent.children.push(new HTMLNode('', {}, [], text));
      }
    }
    lastIndex = match.index + match[0].length;

    const fullMatch = match[0];
    const tagName = match[1].toLowerCase();
    const attrStr = match[2] || '';
    const isClose = fullMatch.startsWith('</');
    const isSelfClose = fullMatch.endsWith('/>') || voidTags.has(tagName);

    if (isClose) {
      // Close tag — pop stack
      for (let i = stack.length - 1; i > 0; i--) {
        if (stack[i].tag === tagName) { stack.splice(i); break; }
      }
      continue;
    }

    // Open tag
    const attrs = {};
    let am;
    while ((am = attrRe.exec(attrStr)) !== null) {
      attrs[am[1]] = am[2] ?? am[3] ?? am[4] ?? '';
    }
    attrRe.lastIndex = 0;

    const node = new HTMLNode(tagName, attrs, []);
    const parent = stack[stack.length - 1];
    parent.children.push(node);

    if (!isSelfClose && !voidTags.has(tagName)) {
      // Find inner HTML for this node
      const closeTag = '</' + tagName;
      const closeIdx = html.toLowerCase().indexOf(closeTag, lastIndex);
      if (closeIdx !== -1) {
        node._raw = html.slice(lastIndex, closeIdx);
      }
      stack.push(node);
    }
  }

  return root;
}

// ─── Packer Unpacker (Dean Edwards) ─────────────────────────────────────

// kwik.cx & co. use base-62 (0-9a-zA-Z) for the Packer symbol index. Native
// Number#toString throws RangeError above radix 36, so we encode by hand.
const _PACKER_ALPHABET = '0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ';
function _encodeBase(n, radix) {
  if (radix < 2) throw new RangeError('radix must be >= 2');
  if (radix <= 36) return n.toString(radix);
  if (radix > _PACKER_ALPHABET.length) throw new RangeError('radix > 62 not supported');
  if (n === 0) return '0';
  let out = '';
  while (n > 0) {
    out = _PACKER_ALPHABET[n % radix] + out;
    n = Math.floor(n / radix);
  }
  return out;
}

function unpackPacker(packed) {
  if (!packed) return null;
  const m = packed.match(/}\s*\(\s*['"]([\s\S]+?)['"]\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*['"]([\s\S]+?)['"]\.split\(['"]\|['"]\)/);
  if (!m) return null;
  let payload = m[1];
  const radix = parseInt(m[2]);
  const count = parseInt(m[3]);
  const symtab = m[4].split('|');
  for (let i = count - 1; i >= 0; i--) {
    if (!symtab[i]) continue;
    payload = payload.replace(new RegExp('\\b' + _encodeBase(i, radix) + '\\b', 'g'), symtab[i]);
  }
  return payload;
}

function findPackerBlock(html) {
  if (!html) return null;
  const m = html.match(/eval\(function\(p,a,c,k,e,d?\)[\s\S]+?\.split\([^)]+\)[\s\S]*?\)\s*\)/);
  return m ? m[0] : null;
}

// ─── Base64 ──────────────────────────────────────────────────────────────

const _b64chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';

function base64decode(str) {
  if (typeof atob === 'function') return atob(str);
  str = str.replace(/=+$/, '');
  let out = '';
  for (let i = 0; i < str.length; i += 4) {
    const a = _b64chars.indexOf(str[i]);
    const b = _b64chars.indexOf(str[i + 1]);
    const c = _b64chars.indexOf(str[i + 2]);
    const d = _b64chars.indexOf(str[i + 3]);
    out += String.fromCharCode((a << 2) | (b >> 4));
    if (c !== -1) out += String.fromCharCode(((b & 15) << 4) | (c >> 2));
    if (d !== -1) out += String.fromCharCode(((c & 3) << 6) | d);
  }
  return out;
}

function base64encode(str) {
  if (typeof btoa === 'function') return btoa(str);
  let out = '';
  for (let i = 0; i < str.length; i += 3) {
    const a = str.charCodeAt(i);
    const b = str.charCodeAt(i + 1);
    const c = str.charCodeAt(i + 2);
    out += _b64chars[a >> 2];
    out += _b64chars[((a & 3) << 4) | (b >> 4)];
    out += isNaN(b) ? '=' : _b64chars[((b & 15) << 2) | (c >> 6)];
    out += isNaN(c) ? '=' : _b64chars[c & 63];
  }
  return out;
}

// ─── URL Utils ───────────────────────────────────────────────────────────

function urlEncode(str) {
  return encodeURIComponent(str);
}

function urlDecode(str) {
  return decodeURIComponent(str);
}

function parseUrl(url) {
  const m = url.match(/^(https?):\/\/([^/:]+)(?::(\d+))?(\/[^?#]*)?(\?[^#]*)?(#.*)?$/);
  if (!m) return null;
  return { protocol: m[1], host: m[2], port: m[3] || '', path: m[4] || '/', query: m[5] || '', hash: m[6] || '', origin: m[1] + '://' + m[2] + (m[3] ? ':' + m[3] : '') };
}

// ─── String Helpers ──────────────────────────────────────────────────────

function matchAll(str, regex) {
  const results = [];
  let m;
  const re = new RegExp(regex.source, regex.flags.includes('g') ? regex.flags : regex.flags + 'g');
  while ((m = re.exec(str)) !== null) results.push(m);
  return results;
}

function htmlDecode(str) {
  return (str || '').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#039;|&#x27;/g, "'").replace(/&nbsp;/g, ' ');
}

// ─── Cipher API (MEGA decrypt via enc-dec.app) ──────────────────────────
// Server-side providers/anikai.js xuddi shu endpoint'ni chaqiradi (utils/anikai/cipher.js).
// Mobile bevosita chaqiradi — IP block muammosi yo'q.

const ENC_DEC_BASE = 'https://enc-dec.app';

async function decMega(cipher, agent) {
  if (!cipher) throw new Error('decMega: cipher required');
  const body = JSON.stringify({ text: cipher, agent: agent || '' });
  const raw = await http_post(ENC_DEC_BASE + '/api/dec-mega', body, {
    'Content-Type': 'application/json',
    'Accept': 'application/json',
  });
  const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
  if (!parsed) throw new Error('decMega: empty response');
  if (parsed.status !== 200 && parsed.status !== 'ok') {
    throw new Error('decMega failed: ' + (parsed.error || 'bad response'));
  }
  return parsed.result;
}

async function encKai(text) {
  if (!text) throw new Error('encKai: text required');
  const url = ENC_DEC_BASE + '/api/enc-kai?text=' + encodeURIComponent(text);
  const raw = await http_get(url, { 'Accept': 'application/json' });
  const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
  if (!parsed || (parsed.status !== 200 && parsed.status !== 'ok')) {
    throw new Error('encKai failed: ' + (parsed && parsed.error || 'bad response'));
  }
  return parsed.result;
}

async function decKai(text) {
  if (!text) throw new Error('decKai: text required');
  const body = JSON.stringify({ text: text });
  const raw = await http_post(ENC_DEC_BASE + '/api/dec-kai', body, {
    'Content-Type': 'application/json',
    'Accept': 'application/json',
  });
  const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
  if (!parsed || (parsed.status !== 200 && parsed.status !== 'ok')) {
    throw new Error('decKai failed: ' + (parsed && parsed.error || 'bad response'));
  }
  return parsed.result;
}

// ─── Host Extractors ─────────────────────────────────────────────────────
// Server `utils/extractors.js`'dagi logikani dartFetch'ga moslab ko'chirilgan.
// Hammasi `{ host, videoUrl, type, headers, ... }` shape qaytaradi.

const DEFAULT_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36';

function _origin(url) {
  const u = parseUrl(url);
  return u ? u.origin : '';
}

async function extractFilemoon(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';

  const packed = findPackerBlock(body);
  if (packed) {
    const unpacked = unpackPacker(packed);
    if (unpacked) {
      const m1 = (unpacked.match(/file:\s*['"]([^'"]+\.m3u8[^'"]*)['"]/) || [])[1]
        || (unpacked.match(/(https?:\/\/[^\s'"]+\.m3u8[^\s'"]*)/) || [])[1];
      if (m1) return { host: 'filemoon', videoUrl: m1, type: 'hls',
        headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
    }
  }
  const direct = (body.match(/file:\s*['"]([^'"]+\.m3u8[^'"]*)['"]/) || [])[1]
    || (body.match(/(https?:\/\/[^\s'"]+\.m3u8[^\s'"]*)/) || [])[1];
  if (direct) return { host: 'filemoon', videoUrl: direct, type: 'hls',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
  throw new Error('filemoon: m3u8 not found');
}

async function extractStreamHG(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';

  const packed = findPackerBlock(body);
  if (!packed) throw new Error('streamhg: no packed block');
  const unpacked = unpackPacker(packed);
  if (!unpacked) throw new Error('streamhg: unpack failed');

  const m3u8 = (unpacked.match(/"hls2"\s*:\s*"([^"]+\.m3u8[^"]*)"/) || [])[1]
    || (unpacked.match(/(https?:\/\/[^\s'"]+\.m3u8[^\s'"]*)/) || [])[1];
  if (!m3u8) throw new Error('streamhg: m3u8 not found');

  const poster = (unpacked.match(/image:\s*['"]([^'"]+)['"]/) || [])[1] || null;
  const thumbFile = (unpacked.match(/\{file:\s*['"]([^'"]+)['"]\s*,\s*kind:\s*['"]thumbnails['"]\}/) || [])[1];
  const thumbnails = thumbFile
    ? { type: 'vtt', url: thumbFile.indexOf('http') === 0 ? thumbFile : origin + thumbFile }
    : null;

  const subtitles = [];
  const trackRe = /\{file:\s*"([^"]+)"[^}]*kind:\s*"captions"[^}]*\}|\{[^}]*kind:\s*"captions"[^}]*file:\s*"([^"]+)"[^}]*\}/g;
  let tm;
  while ((tm = trackRe.exec(unpacked)) !== null) {
    const file = (tm[0].match(/file:\s*"([^"]+)"/) || [])[1];
    const label = (tm[0].match(/label:\s*"([^"]+)"/) || [])[1] || 'Unknown';
    if (file) subtitles.push({ file: file, label: label, kind: 'captions' });
  }

  return { host: 'streamhg', videoUrl: m3u8, type: 'hls',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA },
    poster: poster, thumbnails: thumbnails, subtitles: subtitles };
}

async function extractMixDrop(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';
  const packed = findPackerBlock(body);
  if (!packed) throw new Error('mixdrop: packed not found');
  const unpacked = unpackPacker(packed);
  if (!unpacked) throw new Error('mixdrop: unpack failed');
  const wurl = (unpacked.match(/MDCore\.wurl\s*=\s*"([^"]+)"/) || [])[1];
  if (!wurl) throw new Error('mixdrop: wurl not found');
  const poster = (unpacked.match(/MDCore\.poster\s*=\s*"([^"]+)"/) || [])[1] || null;
  const proto = (u) => u.indexOf('//') === 0 ? 'https:' + u : u;
  return { host: 'mixdrop', videoUrl: proto(wurl), type: /\.m3u8/.test(wurl) ? 'hls' : 'mp4',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA },
    poster: poster ? proto(poster) : null };
}

async function extractVoe(embedUrl, referer) {
  const origin = _origin(embedUrl);
  let html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  let body = typeof html === 'string' ? html : '';
  const redirect = body.match(/window\.location\.href\s*=\s*['"]([^'"]+)['"]/);
  if (redirect) {
    html = await http_get(redirect[1], { 'User-Agent': DEFAULT_UA, 'Referer': embedUrl });
    body = typeof html === 'string' ? html : '';
  }
  const hls = (body.match(/['"]hls['"]\s*:\s*['"]([^'"]+)['"]/) || [])[1];
  if (!hls) throw new Error('voe: hls not found');
  return { host: 'voe', videoUrl: hls, type: 'hls',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
}

async function extractVidmoly(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';
  const m3u8 = (body.match(/file:\s*['"]([^'"]+\.m3u8[^'"]*)['"]/) || [])[1]
    || (body.match(/(https?:\/\/[^\s'"]+\.m3u8[^\s'"]*)/) || [])[1];
  if (!m3u8) throw new Error('vidmoly: m3u8 not found');
  return { host: 'vidmoly', videoUrl: m3u8, type: 'hls',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
}

async function extractDoodStream(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';
  const md5Match = body.match(/\/pass_md5\/[^'"]+/);
  if (!md5Match) throw new Error('dood: pass_md5 not found');
  const md5Url = origin + md5Match[0];
  const md5Body = await http_get(md5Url, { 'User-Agent': DEFAULT_UA, 'Referer': embedUrl });
  if (typeof md5Body !== 'string') throw new Error('dood: pass_md5 bad response');
  const token = md5Url.split('/').pop();
  const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';
  let rand = '';
  for (let i = 0; i < 10; i++) rand += chars.charAt(Math.floor(Math.random() * 62));
  const trueUrl = md5Body.trim() + rand + '?token=' + token;
  return { host: 'doodstream', videoUrl: trueUrl, type: 'mp4',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
}

async function extractStreamWish(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';

  const packed = findPackerBlock(body);
  let unpacked = null;
  if (packed) unpacked = unpackPacker(packed);

  const findFile = (text) => {
    if (!text) return null;
    const m1 = text.match(/file\s*:\s*"([^"]+\.m3u8[^"]*)"/);
    if (m1) return m1[1];
    const m2 = text.match(/file\s*:\s*"([^"]+\.mp4[^"]*)"/);
    return m2 ? m2[1] : null;
  };

  const fileUrl = findFile(unpacked) || findFile(body);
  if (!fileUrl) throw new Error('streamwish: file URL not found');
  return { host: 'streamwish', videoUrl: fileUrl,
    type: /\.m3u8/.test(fileUrl) ? 'hls' : 'mp4',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA } };
}

async function extractVibePlayer(embedUrl, referer) {
  const origin = _origin(embedUrl);
  const html = await http_get(embedUrl, { 'User-Agent': DEFAULT_UA, 'Referer': referer || origin + '/' });
  const body = typeof html === 'string' ? html : '';
  const m3u8 = (body.match(/const\s+src\s*=\s*['"]([^'"]+\.m3u8[^'"]*)['"]/) || [])[1]
    || (body.match(/(https?:\/\/[^\s'"]+\.m3u8[^\s'"]*)/) || [])[1];
  if (!m3u8) throw new Error('vibeplayer: m3u8 not found');
  const poster = (body.match(/const\s+poster\s*=\s*['"]([^'"]+)['"]/) || [])[1] || null;
  const subtitle = (body.match(/const\s+subtitle\s*=\s*['"]([^'"]+)['"]/) || [])[1] || null;
  const subtitles = subtitle ? [{ file: subtitle, label: 'English', kind: 'captions', default: true }] : [];
  return { host: 'vibeplayer', videoUrl: m3u8, type: 'hls',
    headers: { Referer: origin + '/', 'User-Agent': DEFAULT_UA },
    poster: poster, subtitles: subtitles };
}

const HOST_MATCHERS = [
  { test: /vibeplayer/i,                                                host: 'vibeplayer',  extractor: extractVibePlayer },
  { test: /streamhg|otakuhg|otakuvid|huntrexus|earnvid/i,               host: 'streamhg',    extractor: extractStreamHG },
  { test: /(?:m1xdrop|mixdrop|mxdrop)\.[a-z]+\b/i,                      host: 'mixdrop',     extractor: extractMixDrop },
  { test: /streamhls\.|vidhide|vidsp\.|luluvdo|streamwish/i,            host: 'streamwish',  extractor: extractStreamWish },
  { test: /\bdood\.|ds2play\./i,                                         host: 'doodstream',  extractor: extractDoodStream },
  { test: /voe\.|voe-?un\.|voecdn\./i,                                   host: 'voe',         extractor: extractVoe },
  { test: /filemoon|moonplayer/i,                                        host: 'filemoon',    extractor: extractFilemoon },
  { test: /vidmoly/i,                                                    host: 'vidmoly',     extractor: extractVidmoly },
];

function findExtractor(url) {
  if (!url) return null;
  for (let i = 0; i < HOST_MATCHERS.length; i++) {
    if (HOST_MATCHERS[i].test.test(url)) return HOST_MATCHERS[i];
  }
  return null;
}

async function extractVideo(url, referer) {
  const m = findExtractor(url);
  if (!m) throw new Error('No extractor for ' + url);
  return m.extractor(url, referer);
}

// ─── Runtime Export ──────────────────────────────────────────────────────

const Runtime = {
  // HTTP
  http_get,
  http_post,
  http_json,
  http_head,

  // HTML Parser
  parseHTML,
  HTMLNode,

  // Packer
  unpackPacker,
  findPackerBlock,

  // Encoding
  base64decode,
  base64encode,
  urlEncode,
  urlDecode,

  // URL
  parseUrl,

  // String
  matchAll,
  htmlDecode,

  // Cipher API (enc-dec.app)
  decMega,
  encKai,
  decKai,

  // Host extractors
  extractFilemoon,
  extractStreamHG,
  extractMixDrop,
  extractVoe,
  extractVidmoly,
  extractDoodStream,
  extractStreamWish,
  extractVibePlayer,
  findExtractor,
  extractVideo,

  DEFAULT_UA,

  // Version
  version: 2,
};
