'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { Qr } = require('./helper.js');

const link = 'https://sozo.azamov.me/link/ABCD2345';

// Reads a code back the way a phone does once it has found the grid: format, unmask, bits, checksums.
function read(m) {
  const n = m.length;
  const bit = (r, c) => (m[r][c] ? 1 : 0);
  let format = 0;
  for (let c = 0; c < 6; c++) format = format * 2 + bit(8, c);
  format = ((format * 2 + bit(8, 7)) * 2 + bit(8, 8)) * 2 + bit(7, 8);
  for (let r = 5; r >= 0; r--) format = format * 2 + bit(r, 8);
  format ^= 0x5412;
  const level = format >> 13;
  const mask = (format >> 10) & 7;
  const fixed = (r, c) => (r < 9 && c < 9) || (r < 9 && c >= n - 8) || (r >= n - 8 && c < 9) || r === 6 || c === 6 || (Math.abs(r - 22) < 3 && Math.abs(c - 22) < 3);
  let bits = '';
  let up = true;
  for (let right = n - 1; right > 0; right -= 2) {
    if (right === 6) right = 5;
    for (let i = 0; i < n; i++) {
      const r = up ? n - 1 - i : i;
      for (const c of [right, right - 1]) if (!fixed(r, c)) bits += bit(r, c) ^ (Qr.MASKS[mask](r, c) ? 1 : 0);
    }
    up = !up;
  }
  const words = bits.match(/.{8}/g).slice(0, 70).map((b) => parseInt(b, 2));
  const mul = (a, b) => { let p = 0; for (; b; b >>= 1) { if (b & 1) p ^= a; a <<= 1; if (a & 256) a ^= 0x11d; } return p; };
  let root = 1;
  const faults = [];
  for (let i = 0; i < 26; i++) {
    faults.push(words.reduce((sum, w) => mul(sum, root) ^ w, 0));
    root = mul(root, 2);
  }
  const text = words.slice(0, 44).map((w) => w.toString(2).padStart(8, '0')).join('');
  const length = parseInt(text.slice(4, 12), 2);
  let out = '';
  for (let i = 0; i < length; i++) out += String.fromCharCode(parseInt(text.slice(12 + i * 8, 20 + i * 8), 2));
  return { level, mode: text.slice(0, 4), out, clean: faults.every((f) => f === 0) };
}

test('the code reads back as the link, with every checksum clean', () => {
  for (const text of [link, 'https://sozo.azamov.me/link/ZZZZ9999', 'a', 'x'.repeat(Qr.MAX_BYTES)]) {
    const m = Qr.matrix(text);
    assert.equal(m.length, 29);
    assert.ok(m.every((row) => row.every((c) => typeof c === 'boolean')), 'every cell is drawn');
    assert.deepEqual(read(m), { level: 0, mode: '0100', out: text, clean: true });
  }
});

test('the three corner marks, the timing lines and the dark cell are where a reader looks', () => {
  const m = Qr.matrix(link);
  const mark = ['1111111', '1000001', '1011101', '1011101', '1011101', '1000001', '1111111'].join();
  const part = (r, c) => m.slice(r, r + 7).map((row) => row.slice(c, c + 7).map(Number).join('')).join();
  assert.equal(part(0, 0), mark);
  assert.equal(part(0, 22), mark);
  assert.equal(part(22, 0), mark);
  for (let i = 8; i < 21; i++) assert.equal(m[6][i], i % 2 === 0);
  assert.equal(m[21][8], true);
});

test('text that does not fit gives nothing rather than a code that reads wrong', () => {
  assert.equal(Qr.matrix('x'.repeat(Qr.MAX_BYTES + 1)), null);
  assert.equal(Qr.matrix(''), null);
  assert.equal(Qr.matrix('код'), null);
});

test('the drawn path covers exactly the dark cells', () => {
  const m = Qr.matrix(link);
  const seen = m.map((row) => row.map(() => false));
  for (const [, x, y, w] of Qr.path(m, 4).matchAll(/M(\d+) (\d+)h(\d+)v1h-\d+z/g)) {
    for (let i = 0; i < Number(w); i++) seen[y - 4][Number(x) - 4 + i] = true;
  }
  assert.deepEqual(seen, m);
});
