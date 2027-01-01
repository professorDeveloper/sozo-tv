(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});
  Sozo.Screens = Sozo.Screens || {};
  var Dom = Sozo.Dom;
  var h = Dom.h;
  var View = Sozo.View;
  var I18n = Sozo.I18n;

  Sozo.Screens.settings = function (app, params, state) {
    var el = h('div', 'settings');
    var saved = state || {};

    function section(title, kids) {
      return h('div', 'settings-section', [h('div', 'row-label', title), h('div', 'settings-body', kids)]);
    }

    function langChoice(value, label, current) {
      var selected = value === current;
      var b = View.button(label, function () { app.setLanguage(value); }, {
        cls: selected ? 'is-selected' : '', icon: selected ? 'check' : null, fid: 'lang-' + value
      });
      return b;
    }

    function confirmClear(title, action, button) {
      Sozo.Dialog.show({
        title: title,
        message: View.t(app.session.account.state() === 'ready' ? 'settings.confirmAccount' : 'settings.confirmHint'),
        actions: [
          { label: View.t('common.cancel'), primary: true, focus: true },
          {
            label: View.t('settings.clear'),
            onOk: function () {
              action();
              View.setButtonLabel(button, View.t('settings.cleared'));
            }
          }
        ]
      });
    }

    // The first button of the section keeps the focus when signing in or out replaces it.
    function accountSection() {
      var account = app.session.account;
      if (account.state() === 'guest') {
        return [
          h('div', 'settings-text', View.t('account.guest')),
          View.button(View.t('account.signIn'), function () { app.push('signin', {}); }, { primary: true, fid: 'account' })
        ];
      }
      var profile = account.profile();
      var out = View.button(View.t('account.signOut'), function () { app.askSignOut(out); }, { fid: 'sign-out' });
      return [
        h('div', 'settings-text', [
          View.t('account.signedIn', { name: account.user().name }), '  ·  ',
          profile ? View.t('account.profile', { name: profile.name }) : View.t('account.noProfile')
        ]),
        View.button(View.t('account.switch'), function () { app.push('profiles', {}); }, { fid: 'account' }),
        out
      ];
    }

    return {
      el: el,
      start: function () {
        var current = app.store.getSetting('language', 'auto');
        var page = new Sozo.Page({ viewH: app.contentH(true) });
        var langs = [langChoice('auto', View.t('settings.langAuto'), current)];
        for (var i = 0; i < I18n.LANGS.length; i++) {
          langs.push(langChoice(I18n.LANGS[i], I18n.NATIVE_NAMES[I18n.LANGS[i]], current));
        }
        var history = View.button(View.t('settings.clearHistory'), function () {
          confirmClear(View.t('settings.confirmHistory'), function () { app.store.clearHistory(); }, history);
        }, { fid: 'clear-history' });
        var mine = View.button(View.t('settings.clearList'), function () {
          confirmClear(View.t('settings.confirmList'), function () { app.store.clearMyList(); }, mine);
        }, { fid: 'clear-list' });
        var source = View.button(app.provider ? app.provider.name : '', function () { app.push('sources', {}); }, { icon: 'source', fid: 'source' });

        page.add(section(View.t('account.title'), accountSection()));
        page.add(section(View.t('settings.language'), langs));
        page.add(section(View.t('settings.source'), source));
        // Nothing in About takes the focus, so it comes into view with the last buttons.
        page.add(h('div', 'reveal-unit', [
          section(View.t(app.session.account.state() === 'ready' ? 'settings.dataAccount' : 'settings.data'), [history, mine]),
          section(View.t('settings.about'), [
            h('div', 'settings-text', View.t('settings.version', { v: app.VERSION })),
            h('div', 'settings-text', View.t('settings.safety'))
          ])
        ]));
        el.appendChild(page.root);
        // From the top bar into the first row, though the tab above it is far to the right.
        View.staticGroup(page.root, page.root.querySelector('.fc'));
        if (saved.focus && !View.restoreFocus(saved.focus, el, {}) && saved.focus.fid === 'sign-out') View.restoreFocus({ fid: 'account' }, el, {});
      },
      capture: function () { return {}; },
      destroy: function () {}
    };
  };
}(window));
