(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});

  // Allowlist and evidence: contract section 8 and 9. Do not add an id without re-running the probes.
  var LIST = [
    { id: 'uzbeklar', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: /^[a-z0-9]+\.uzbeklar\.biz$/, ignoreHeaders: ['referer', 'user-agent'], hlsjs: false },
    { id: 'idub', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: /^v\.mover\.uz$/, ignoreHeaders: [], hlsjs: false },
    // device: its links come from the API's script for it, which needs that engine level (js/lib/device.js).
    { id: 'vidapi', kind: 'vod', search: false, viewAll: false, related: false, device: 2018,
      hosts: null, ignoreHeaders: ['referer', 'origin', 'user-agent'], hlsjs: true, relabel: true },
    { id: 'anilibria', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: /^cache\.libria\.fun$/, ignoreHeaders: ['user-agent'], hlsjs: true },
    { id: 'animevost', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: /^video\.animetop\.info$/, ignoreHeaders: ['referer', 'user-agent'], hlsjs: false },
    { id: 'supercartoons', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: /^www?\.supercartoons\.net$/, ignoreHeaders: ['referer', 'user-agent'], hlsjs: false },
    { id: 'worldlivetv', kind: 'live', search: true, viewAll: false, related: false,
      hosts: null, ignoreHeaders: ['user-agent'], hlsjs: true },
    { id: 'livetvindia', kind: 'live', search: true, viewAll: false, related: false,
      hosts: null, ignoreHeaders: ['user-agent'], hlsjs: true },
    { id: 'sportstv', kind: 'live', search: true, viewAll: false, related: false,
      hosts: null, ignoreHeaders: ['user-agent'], hlsjs: true },
    // relayHeaders: their hosts refuse requests without the API's Referer/Origin/User-Agent, so webOS plays them via the relay.
    { id: 'anikage', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true },
    { id: 'rareanimes', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true },
    { id: 'tioanime', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true },
    { id: 'animeav1', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true },
    { id: 'yummyanime', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true },
    // mkv: direct Matroska files (h264/HEVC + EAC3) that only the TV's own media pipeline can play.
    { id: 'cinestream', kind: 'vod', search: true, viewAll: true, related: true,
      hosts: null, ignoreHeaders: [], hlsjs: false, relabel: true, relayHeaders: true, mkv: true }
  ];

  // Sources the API does not open itself (mode `client`): their lists come from the script as well.
  ['rutube', 'multsinfo', 'dreamcast', 'animaunt', 'anidub', 'animeindo', 'kanald', 'showtv', 'arte', 'artede', 'artees'].forEach(function (id) {
    LIST.push({ id: id, kind: 'vod', search: true, viewAll: true, related: true, device: 5, catalogue: true,
      hosts: null, ignoreHeaders: [], hlsjs: true, relabel: true, relayHeaders: true });
  });

  var DEFAULT_ID = 'uzbeklar';

  function byId(id) {
    for (var i = 0; i < LIST.length; i++) {
      if (LIST[i].id === id) return LIST[i];
    }
    return null;
  }

  function healthOf(id, health) {
    var sources = health && health.sources;
    var s = sources && Object.prototype.hasOwnProperty.call(sources, id) ? sources[id] : null;
    if (!s) return 'unknown';
    if (s.ok === false) return 'down';
    if (s.unchecked) return 'unknown';
    return s.ok === true ? 'ok' : 'unknown';
  }

  // A provider shows only if it is allowlisted, the live API still offers it, and this TV can run its
  // script when it needs one. able(level) is Sozo.Device's.
  function visible(liveItems, health, able) {
    var out = [];
    if (!liveItems || !liveItems.length) return out;
    for (var i = 0; i < LIST.length; i++) {
      var p = LIST[i];
      for (var j = 0; j < liveItems.length; j++) {
        var live = liveItems[j];
        if (!live || live.id !== p.id) continue;
        if (live.mode !== 'server' && live.mode !== 'hybrid' && !(live.mode === 'client' && p.catalogue)) break;
        if (p.device && !(live.extractor && able && able(p.device))) break;
        if (live.browseOnly === true || live.nsfw) break;
        if (Sozo.Filter && Sozo.Filter.isAdultText(live.name)) break;
        out.push({
          id: p.id, name: live.name || p.id, kind: p.kind, lang: live.lang || '',
          logo: live.logo || live.image || '', search: p.search, viewAll: p.viewAll,
          related: p.related, health: healthOf(p.id, health)
        });
        break;
      }
    }
    var healthy = [];
    var down = [];
    for (var k = 0; k < out.length; k++) (out[k].health === 'down' ? down : healthy).push(out[k]);
    return healthy.concat(down);
  }

  // The viewer's choice stands even when it is down. The default does not: the list has working sources first.
  function pick(visibleList, savedId) {
    var i;
    for (i = 0; i < visibleList.length; i++) if (visibleList[i].id === savedId) return visibleList[i];
    for (i = 0; i < visibleList.length; i++) if (visibleList[i].id === DEFAULT_ID && visibleList[i].health !== 'down') return visibleList[i];
    return visibleList[0] || null;
  }

  var api = { list: LIST, DEFAULT_ID: DEFAULT_ID, byId: byId, healthOf: healthOf, visible: visible, pick: pick };
  Sozo.Providers = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
}(typeof window !== 'undefined' ? window : global));
