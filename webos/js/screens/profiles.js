(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});
  Sozo.Screens = Sozo.Screens || {};
  var Dom = Sozo.Dom;
  var h = Dom.h;
  var View = Sozo.View;
  var Nav = Sozo.Nav;

  // New PINs have four digits, and some old ones up to eight.
  var PIN = 4;
  var PIN_MAX = 8;
  var KEYS = ['1', '2', '3', '4', '5', '6', '7', '8', '9', 'backspace', '0', 'open'];

  // Who is watching. The app leaves this screen by itself once a profile is open.
  Sozo.Screens.profiles = function (app) {
    var account = app.session.account;
    var el = h('div', 'profiles');
    var chosen = null;
    var pin = '';
    var busy = false;
    var gone = false;
    var dotsEl = null;
    var noteEl = null;
    var openKey = null;

    function note(text) { if (noteEl) noteEl.textContent = text; }

    function profileCard(p) {
      var card = h('div', 'profile fc', [
        View.avatar(p, 'profile-avatar'),
        h('div', 'profile-name', p.name),
        h('div', 'profile-note', [p.hasPin ? Dom.icon('lock') : null, p.isKids ? View.t('profiles.kids') : p.hasPin ? View.t('profiles.pin') : ''])
      ]);
      card._fid = 'profile-' + p.id;
      card._onOk = function () {
        if (busy) return;
        if (p.hasPin) { showPin(p); return; }
        account.choose(p, null, function () { app.leaveAccount(); });
      };
      return card;
    }

    function showList(focusId) {
      chosen = null;
      dotsEl = null;
      openKey = null;
      var list = account.profiles();
      var cards = list.map(profileCard);
      var out = View.button(View.t('account.signOut'), function () { app.askSignOut(out); }, { fid: 'account' });
      var again = View.button(View.t('common.retry'), load, { primary: true, fid: 'retry' });
      Dom.replace(el, [
        h('div', 'screen-title profiles-title', View.t('profiles.title')),
        cards.length ? h('div', 'profiles-row', cards) : h('div', 'status-text', View.t('profiles.none')),
        h('div', 'profiles-actions', cards.length ? out : [again, out])
      ]);
      var wanted = cards.filter(function (c) { return c._fid === 'profile-' + focusId; })[0];
      Nav.focus(wanted || cards[0] || again);
    }

    function dots() {
      Dom.clear(dotsEl);
      for (var i = 0; i < Math.max(PIN, pin.length); i++) dotsEl.appendChild(h('div', 'pin-dot' + (i < pin.length ? ' is-on' : '')));
    }

    function press(key) {
      if (busy) return;
      note('');
      if (key === 'open') { submit(); return; }
      if (key === 'backspace') pin = pin.slice(0, -1);
      else if (pin.length < PIN_MAX) pin += key;
      dots();
      if (pin.length === PIN && key !== 'backspace') Nav.focus(openKey);
    }

    function submit() {
      if (busy || pin.length < PIN) return;
      busy = true;
      note(View.t('app.loading'));
      account.choose(chosen, pin, function (err) {
        busy = false;
        if (!err) app.leaveAccount();
        if (gone || !err || err.kind === 'gone') return;
        pin = '';
        dots();
        note(View.t(err.code === 'PIN_INVALID' ? 'profiles.pinWrong' : err.status === 429 ? 'profiles.pinWait' : 'profiles.pinFailed'));
        var first = el.querySelector('.key');
        if (first) Nav.focus(first);
      });
    }

    function showPin(p) {
      chosen = p;
      pin = '';
      dotsEl = h('div', 'pin-dots');
      noteEl = h('div', 'pin-note');
      var rows = [];
      KEYS.forEach(function (key, i) {
        if (i % 3 === 0) rows.push(h('div', 'key-row'));
        var k = h('div', 'key fc' + (key.length > 1 ? ' key-action' : ''), key === 'backspace' ? Dom.icon('backspace') : key === 'open' ? View.t('profiles.open') : key);
        k._fid = 'pin-' + key;
        k._onOk = function () { press(key); };
        if (key === 'open') openKey = k;
        rows[rows.length - 1].appendChild(k);
      });
      Dom.replace(el, [
        h('div', 'screen-title profiles-title', View.t('profiles.pinFor', { name: p.name })),
        dotsEl, noteEl, h('div', 'pin-pad', rows)
      ]);
      dots();
      Nav.focus(el.querySelector('.key'));
    }

    // The remote's own number keys work as well.
    function capture(action, e) {
      if (!chosen || action) return false;
      var digit = e.keyCode >= 48 && e.keyCode <= 57 ? e.keyCode - 48 : e.keyCode >= 96 && e.keyCode <= 105 ? e.keyCode - 96 : -1;
      if (digit < 0) return false;
      press(String(digit));
      return true;
    }

    function load() {
      Dom.replace(el, View.spinner());
      Nav.ensure();
      account.loadProfiles(function () {
        if (!gone && account.state() === 'choose' && !chosen) showList();
      });
    }

    return {
      el: el,
      start: function () {
        Nav.capture(capture);
        var current = account.profile();
        var shown = account.profiles();
        if (shown.length) {
          showList(current && current.id);
          account.loadProfiles(function (err, list) {
            if (gone || err || chosen || JSON.stringify(list) === JSON.stringify(shown)) return;
            var at = View.describeFocus();
            shown = list;
            showList(at && String(at.fid).replace('profile-', ''));
          });
        } else {
          load();
        }
      },
      onBack: function () {
        if (!chosen) return false;
        showList(chosen.id);
        return true;
      },
      onOnline: function () { if (!account.profiles().length) load(); },
      destroy: function () {
        gone = true;
        Nav.capture(null);
      }
    };
  };
}(window));
