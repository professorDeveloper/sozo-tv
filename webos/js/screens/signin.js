(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});
  Sozo.Screens = Sozo.Screens || {};
  var doc = root.document;
  var Dom = Sozo.Dom;
  var h = Dom.h;
  var View = Sozo.View;
  var Nav = Sozo.Nav;
  var Qr = Sozo.Qr;

  var DEVICE = 'LG TV (webOS)';
  var QUIET = 4;

  Sozo.Screens.signin = function (app) {
    var pair = null;
    var state = null;
    var timer = null;
    var leftEl = null;
    var card = h('div', 'signin-card');
    var retry = View.button(View.t('signin.newCode'), function () { pair.renew(); }, { fid: 'new-code' });
    var back = View.button(View.t('common.back'), function () { app.back(); }, { fid: 'back' });
    var actions = h('div', 'signin-actions', [retry, back]);
    View.staticGroup(actions, back);

    function step(n, text) {
      return h('div', 'signin-step', [h('div', 'signin-number', String(n)), h('div', 'signin-text', text)]);
    }

    var el = h('div', 'signin', [
      h('div', 'signin-left', [
        h('div', 'screen-title signin-title', View.t('signin.title')),
        step(1, View.t('signin.step1', { link: Sozo.Account.LINK_TEXT })),
        step(2, View.t('signin.step2')),
        step(3, View.t('signin.step3')),
        actions
      ]),
      card
    ]);

    // Two halves are easier to read across a room and to type.
    function spaced(code) {
      return code.length === 8 ? code.slice(0, 4) + ' ' + code.slice(4) : code;
    }

    function countDown() {
      if (!leftEl || !state || state.phase !== 'code') return;
      leftEl.textContent = View.t('signin.left', { time: Sozo.Model.clock((state.until - Date.now()) / 1000) });
    }

    function showCode() {
      var cells = Qr.matrix(state.url);
      leftEl = h('div', 'signin-note');
      Dom.replace(card, [
        cells ? h('div', 'signin-qr', Dom.drawing(Qr.path(cells, QUIET), Qr.SIZE + QUIET * 2, 'signin-drawing')) : null,
        h('div', 'signin-note', View.t('signin.code')),
        h('div', 'signin-code', spaced(state.code)),
        h('div', 'signin-wait', View.t(state.troubled ? 'signin.troubled' : 'signin.waiting')),
        leftEl
      ]);
      countDown();
    }

    function show(next) {
      state = next;
      leftEl = null;
      if (state.phase === 'code') { showCode(); return; }
      if (state.phase === 'loading') { Dom.replace(card, View.spinner(View.t('signin.loading'))); return; }
      if (state.phase === 'failed') {
        var m = View.errorMessage(state.err);
        Dom.replace(card, [h('div', 'signin-problem', m.title), h('div', 'signin-note', state.err.status ? View.t('err.generic.m') : m.body)]);
      } else {
        Dom.replace(card, h('div', 'signin-problem', View.t('signin.' + state.phase)));
      }
      Nav.focus(retry);
    }

    function onVisibility() {
      if (doc.hidden) pair.pause();
      else pair.resume();
    }

    return {
      el: el,
      start: function () {
        pair = app.session.account.pair(DEVICE, show);
        timer = root.setInterval(countDown, 1000);
        doc.addEventListener('visibilitychange', onVisibility, false);
        Nav.focus(back);
      },
      // The phone said yes. The app leaves this screen once the profiles are known.
      onAccepted: function () {
        state = null;
        leftEl = null;
        Dom.replace(card, View.spinner(View.t('signin.done')));
      },
      onOnline: function () { if (state && state.phase === 'failed') pair.renew(); },
      destroy: function () {
        pair.stop();
        root.clearInterval(timer);
        doc.removeEventListener('visibilitychange', onVisibility, false);
      }
    };
  };
}(window));
