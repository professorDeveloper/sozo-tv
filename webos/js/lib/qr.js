(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // One size only: version 3 with M error correction, one block. It holds 42 bytes, and the sign-in link has 36.
  var SIZE = 29;
  var DATA_WORDS = 44;
  var EC_WORDS = 26;
  var MAX_BYTES = 42;
  var ALIGN = 22;

  var EXP = [];
  var LOG = [];
  (function () {
    var x = 1;
    for (var i = 0; i < 255; i++) {
      EXP[i] = x;
      LOG[x] = i;
      x = x * 2;
      if (x > 255) x = x ^ 0x11d;
    }
  }());

  function times(a, b) {
    return a && b ? EXP[(LOG[a] + LOG[b]) % 255] : 0;
  }

  function errorWords(data) {
    var gen = [1];
    for (var d = 0; d < EC_WORDS; d++) {
      var next = gen.concat([0]);
      for (var g = 0; g < gen.length; g++) next[g + 1] ^= times(gen[g], EXP[d]);
      gen = next;
    }
    var rest = data.concat(gen.slice(1).map(function () { return 0; }));
    for (var i = 0; i < data.length; i++) {
      var lead = rest[i];
      for (var j = 0; j < gen.length; j++) rest[i + j] ^= times(gen[j], lead);
    }
    return rest.slice(data.length);
  }

  function dataWords(bytes) {
    var bits = '0100' + pad(bytes.length, 8) + bytes.map(function (b) { return pad(b, 8); }).join('') + '0000';
    while (bits.length % 8) bits += '0';
    var out = [];
    for (var i = 0; i < bits.length; i += 8) out.push(parseInt(bits.slice(i, i + 8), 2));
    for (var fill = 0xec; out.length < DATA_WORDS; fill = fill === 0xec ? 0x11 : 0xec) out.push(fill);
    return out;
  }

  function pad(n, width) {
    var s = n.toString(2);
    while (s.length < width) s = '0' + s;
    return s;
  }

  // Cells the data never touches: null is free, true and false are drawn.
  function frame() {
    var m = [];
    var r;
    var c;
    for (r = 0; r < SIZE; r++) {
      m.push([]);
      for (c = 0; c < SIZE; c++) m[r].push(null);
    }
    function finder(top, left) {
      for (var y = -1; y <= 7; y++) {
        for (var x = -1; x <= 7; x++) {
          if (top + y < 0 || left + x < 0 || top + y >= SIZE || left + x >= SIZE) continue;
          var ring = Math.max(Math.abs(y - 3), Math.abs(x - 3));
          m[top + y][left + x] = ring !== 2 && ring < 4;
        }
      }
    }
    finder(0, 0);
    finder(0, SIZE - 7);
    finder(SIZE - 7, 0);
    for (r = -2; r <= 2; r++) for (c = -2; c <= 2; c++) m[ALIGN + r][ALIGN + c] = Math.max(Math.abs(r), Math.abs(c)) !== 1;
    for (var i = 8; i < SIZE - 8; i++) {
      m[6][i] = i % 2 === 0;
      m[i][6] = i % 2 === 0;
    }
    format(m, 0);
    return m;
  }

  // M error correction is 00, so the five format bits are the mask alone.
  function format(m, mask) {
    var rest = mask << 10;
    for (var i = 4; i >= 0; i--) if (rest & (1 << (i + 10))) rest ^= 0x537 << i;
    var bits = ((mask << 10) | rest) ^ 0x5412;
    for (var b = 0; b < 15; b++) {
      var on = ((bits >> b) & 1) === 1;
      if (b < 6) m[b][8] = on;
      else if (b < 8) m[b + 1][8] = on;
      else m[SIZE - 15 + b][8] = on;
      if (b < 8) m[8][SIZE - 1 - b] = on;
      else if (b === 8) m[8][7] = on;
      else m[8][14 - b] = on;
    }
    m[SIZE - 8][8] = true;
  }

  var MASKS = [
    function (r, c) { return (r + c) % 2 === 0; },
    function (r) { return r % 2 === 0; },
    function (r, c) { return c % 3 === 0; },
    function (r, c) { return (r + c) % 3 === 0; },
    function (r, c) { return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0; },
    function (r, c) { return (r * c) % 2 + (r * c) % 3 === 0; },
    function (r, c) { return ((r * c) % 2 + (r * c) % 3) % 2 === 0; },
    function (r, c) { return ((r + c) % 2 + (r * c) % 3) % 2 === 0; }
  ];

  // Two columns at a time from the right, up then down, around the vertical timing line.
  function place(m, words, mask) {
    var bit = 0;
    var up = true;
    for (var right = SIZE - 1; right > 0; right -= 2) {
      if (right === 6) right = 5;
      for (var step = 0; step < SIZE; step++) {
        var r = up ? SIZE - 1 - step : step;
        for (var c = right; c > right - 2; c--) {
          if (m[r][c] !== null) continue;
          var word = words[bit >> 3];
          var on = word !== undefined && ((word >> (7 - (bit & 7))) & 1) === 1;
          bit++;
          m[r][c] = MASKS[mask](r, c) ? !on : on;
        }
      }
      up = !up;
    }
  }

  function penalty(m) {
    var score = 0;
    var dark = 0;
    var r;
    var c;
    function line(cells) {
      var run = 1;
      for (var i = 1; i <= cells.length; i++) {
        if (i < cells.length && cells[i] === cells[i - 1]) { run++; continue; }
        if (run >= 5) score += run - 2;
        run = 1;
      }
      var text = cells.map(function (x) { return x ? '1' : '0'; }).join('');
      for (var j = 0; j + 11 <= text.length; j++) {
        var part = text.slice(j, j + 11);
        if (part === '10111010000' || part === '00001011101') score += 40;
      }
    }
    for (r = 0; r < SIZE; r++) {
      line(m[r]);
      var column = [];
      for (c = 0; c < SIZE; c++) {
        column.push(m[c][r]);
        if (m[r][c]) dark++;
        if (r && c && m[r][c] === m[r - 1][c] && m[r][c] === m[r][c - 1] && m[r][c] === m[r - 1][c - 1]) score += 3;
      }
      line(column);
    }
    return score + Math.floor(Math.abs(dark * 20 - SIZE * SIZE * 10) / (SIZE * SIZE)) * 10;
  }

  // Rows of booleans, true for a dark cell. null when text does not fit or is not plain ASCII.
  function matrix(text) {
    var bytes = [];
    for (var i = 0; i < text.length; i++) bytes.push(text.charCodeAt(i));
    if (!bytes.length || bytes.length > MAX_BYTES || Math.max.apply(null, bytes) > 126) return null;
    var data = dataWords(bytes);
    var words = data.concat(errorWords(data));
    var best = null;
    var bestScore = Infinity;
    for (var mask = 0; mask < 8; mask++) {
      var m = frame();
      place(m, words, mask);
      format(m, mask);
      var score = penalty(m);
      if (score < bestScore) { bestScore = score; best = m; }
    }
    return best;
  }

  // The dark cells as one SVG path, with a unit cell and the quiet zone around them.
  function path(m, quiet) {
    var d = '';
    for (var r = 0; r < m.length; r++) {
      for (var c = 0; c < m.length; c++) {
        if (!m[r][c]) continue;
        var from = c;
        while (c + 1 < m.length && m[r][c + 1]) c++;
        d += 'M' + (from + quiet) + ' ' + (r + quiet) + 'h' + (c - from + 1) + 'v1h-' + (c - from + 1) + 'z';
      }
    }
    return d;
  }

  var api = { matrix: matrix, path: path, SIZE: SIZE, MAX_BYTES: MAX_BYTES, MASKS: MASKS };
  Sozo.Qr = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
