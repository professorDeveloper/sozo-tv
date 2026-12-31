'use strict';
// Runs js/lib/device.js under Node: a Worker made of a vm context, and XMLHttpRequest over fetch.
const vm = require('vm');

function workerKit() {
  const blobs = new Map();
  const alive = new Set();
  let n = 0;
  class Blob { constructor(parts) { this.text = parts.join(''); } }
  const URLs = {
    createObjectURL: (b) => { const u = 'blob:null/' + (++n); blobs.set(u, b.text); return u; },
    revokeObjectURL: (u) => { blobs.delete(u); }
  };
  class Worker {
    constructor(url) {
      this.dead = false;
      this.onmessage = null;
      this.onerror = null;
      alive.add(this);
      const self = this;
      const scope = { URL, setTimeout, clearTimeout, atob, btoa, console, TextDecoder, TextEncoder };
      scope.self = scope;
      scope.postMessage = (data) => { const copy = structuredClone(data); setImmediate(() => { if (!self.dead && self.onmessage) self.onmessage({ data: copy }); }); };
      this.scope = vm.createContext(scope);
      setImmediate(() => {
        if (self.dead) return;
        try { vm.runInContext(blobs.get(url), self.scope); } catch (e) { if (self.onerror) self.onerror({ message: String(e) }); }
      });
    }
    postMessage(data) { const copy = structuredClone(data); setImmediate(() => { if (!this.dead && this.scope.onmessage) this.scope.onmessage({ data: copy }); }); }
    terminate() { this.dead = true; alive.delete(this); }
  }
  return { Blob, URL: URLs, Worker, alive };
}

// answer(url, method, body) gives {status, body}, a promise of it, or null for a dead network.
function xhrOver(answer, log) {
  return function () {
    const x = { status: 0, responseText: '', open(m, u) { x.m = m; x.u = u; }, setRequestHeader() {}, abort() { x.gone = true; if (log) log.push({ method: 'ABORT', url: x.u }); } };
    x.send = async (body) => {
      if (log) log.push({ method: x.m, url: x.u, body: body });
      let r = null;
      try { r = await answer(x.u, x.m, body); } catch (e) { r = null; }
      if (x.gone) return;
      if (!r) { if (x.onerror) x.onerror(); return; }
      x.status = r.status || 200;
      x.responseText = r.body;
      x.onload();
    };
    return x;
  };
}

module.exports = { workerKit, xhrOver };
