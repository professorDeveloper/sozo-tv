(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});
  var doc = root.document;
  var Dom = Sozo.Dom;
  var Nav = Sozo.Nav;
  var View = Sozo.View;
  var I18n = Sozo.I18n;

  var VERSION = '1.0.4';
  var TOPBAR_H = 124;
  var BOOT_TRIES = 2;
  var BOOT_DELAY = 3000;

  var app = {
    VERSION: VERSION,
    store: Sozo.Store.create(),
    router: Sozo.Router.create(),
    api: null,
    device: null,
    session: null,
    topbar: null,
    providers: [],
    provider: null,
    screen: null,
    contentH: function (withTopbar) { return withTopbar ? 1080 - TOPBAR_H : 1080; }
  };

  var screenEl;
  var offlineEl;
  var splashEl;
  var wasOffline = false;
  var bootRetry = null;
  // The account signed this TV out, which the viewer has not been told yet.
  var notice = false;
  // The viewer has been asked once who is watching, and may have gone Back.
  var choosing = false;
  // "Who is watching?" was the first thing the viewer saw. Answering it is not yet touching Home.
  var askedFirst = false;
  var movesBefore = 0;
  // Whether the saved screens were filtered for a child.
  var forKids = false;

  function isTabScreen(name) {
    return name === 'home' || name === 'search' || name === 'categories' || name === 'mylist' || name === 'settings';
  }

  function hideSplash() {
    if (splashEl) {
      Dom.remove(splashEl);
      splashEl = null;
    }
  }

  function saveCurrent() {
    if (!app.screen) return;
    var state = null;
    try {
      state = app.screen.capture ? app.screen.capture() : null;
    } catch (e) {
      state = null;
    }
    // A tab that was just pressed is not where the viewer was reading, so it is not remembered.
    var inTopbar = Nav.current() && app.topbar.el.contains(Nav.current());
    if (state) state.focus = inTopbar ? null : View.describeFocus();
    app.router.saveState(state);
  }

  function destroyCurrent() {
    if (!app.screen) return;
    Nav.clear();
    try { if (app.screen.destroy) app.screen.destroy(); } catch (e) { app.screen = null; }
    app.screen = null;
    Dom.disposeTree(screenEl);
    Dom.clear(screenEl);
  }

  function open(entry) {
    destroyCurrent();
    if (askedFirst && entry.name !== 'profiles') {
      askedFirst = false;
      movesBefore = Nav.moves();
    }
    var factory = Sozo.Screens[entry.name];
    var tab = isTabScreen(entry.name);
    screenEl.appendChild(app.topbar.el);
    app.topbar.show(tab);
    if (tab) app.topbar.setActive(entry.name);
    var screen = factory(app, entry.params || {}, entry.state || null);
    var holder = Dom.h('div', tab ? 'screen-body with-topbar' : 'screen-body', screen.el);
    screenEl.appendChild(holder);
    app.screen = screen;
    hideSplash();
    View.withoutAnimation(holder, function () {
      if (screen.start) screen.start();
    });
    if (!Nav.current()) {
      if (tab) Nav.focus(app.topbar.tabEl(entry.name));
      else Nav.ensure();
    }
  }

  // Focus rests on the active tab while a tab screen loads. Hand it over only if the viewer has
  // not moved since, so content arriving late never steals focus.
  app.focusWhenIdle = function (movesAtStart, el) {
    if (!el) return;
    if (Nav.moves() === movesAtStart) Nav.focus(el);
    else Nav.ensure();
  };

  app.push = function (name, params) {
    saveCurrent();
    open(app.router.push(name, params));
  };

  app.tab = function (name) {
    var cur = app.router.current();
    if (cur && cur.name === name) return;
    saveCurrent();
    open(app.router.tab(name));
  };

  app.back = function () {
    if (Sozo.Dialog.dismissTop()) return;
    if (app.screen && app.screen.onBack && app.screen.onBack() === true) return;
    if (app.router.isRoot()) {
      askExit();
      return;
    }
    destroyCurrent();
    open(app.router.back());
  };

  /* The account */

  function refreshWho() {
    app.topbar.setProfile(app.session.account.profile(), app.session.account.state() !== 'guest');
  }

  // Back to where the viewer was when they went to sign in or to change profile.
  app.leaveAccount = function () {
    var cur = app.router.current();
    if (!cur || (cur.name !== 'signin' && cur.name !== 'profiles') || app.session.account.state() !== 'ready') return;
    destroyCurrent();
    open(app.router.back());
  };

  function openProfiles() {
    var cur = app.router.current();
    choosing = true;
    if (cur && cur.name === 'profiles') return;
    askedFirst = !Nav.moves();
    if (cur && cur.name === 'signin') {
      destroyCurrent();
      app.router.back();
    }
    app.push('profiles', {});
    // The screen under the question was just saved as it was filtered before.
    if (forKids || Sozo.Filter.isKids()) app.router.forgetStates();
    forKids = Sozo.Filter.isKids();
  }

  // What the account did to this TV while something was playing waits for the player to close.
  function catchUp() {
    if (!app.screen || Sozo.Player.isOpen()) return;
    var state = app.session.account.state();
    if (state === 'guest' && notice) {
      notice = false;
      Sozo.Dialog.show({
        title: View.t('account.expired.t'),
        message: View.t('account.expired.m'),
        actions: [
          { label: View.t('account.signIn'), primary: true, focus: true, onOk: function () { app.push('signin', {}); } },
          { label: View.t('common.close') }
        ]
      });
    }
    if (state === 'choose' && !choosing) openProfiles();
    if (app.screen.onLibrary) app.screen.onLibrary();
  }

  function checkKids() {
    if (Sozo.Filter.isKids() === forKids) return;
    forKids = !forKids;
    app.router.forgetStates();
  }

  function onAccount(why) {
    refreshWho();
    checkKids();
    if (why === 'expired') notice = true;
    if (why === 'signedIn') {
      if (app.screen && app.screen.onAccepted) app.screen.onAccepted();
      app.session.account.loadProfiles(function () {
        if (app.session.account.state() === 'choose') openProfiles();
      });
      return;
    }
    if (why === 'profile') choosing = false;
    // Titles that arrive meanwhile are no answer to who is watching.
    if (why !== 'library') app.leaveAccount();
    var cur = app.router.current();
    if (cur && cur.name === 'profiles' && app.session.account.state() === 'guest') {
      destroyCurrent();
      open(app.router.back());
    } else if (cur && cur.name === 'settings' && why !== 'library') {
      reopen();
    }
    catchUp();
  }

  app.playerClosed = function () {
    app.session.flush();
    catchUp();
  };

  app.askSignOut = function (button) {
    function leave(anyway) {
      View.setButtonLabel(button, View.t('account.signingOut'));
      app.session.signOut(anyway, function (left) {
        if (!left) return;
        View.setButtonLabel(button, View.t('account.signOut'));
        Sozo.Dialog.show({
          title: View.t('account.unsent.t'),
          message: View.t('account.unsent.m', { n: left }),
          actions: [
            { label: View.t('common.cancel'), primary: true, focus: true },
            { label: View.t('account.outAnyway'), onOk: function () { leave(true); } }
          ]
        });
      });
    }
    Sozo.Dialog.show({
      title: View.t('account.out.t'),
      message: View.t('account.out.m'),
      actions: [
        { label: View.t('common.cancel'), primary: true, focus: true },
        { label: View.t('account.signOut'), onOk: function () { leave(false); } }
      ]
    });
  };

  function askExit() {
    Sozo.Dialog.show({
      title: View.t('exit.title'),
      message: View.t('exit.message'),
      actions: [
        { label: View.t('exit.stay'), primary: true, focus: true },
        { label: View.t('exit.confirm'), onOk: function () { Sozo.Platform.exit(); } }
      ]
    });
  }

  app.isVisible = function (id) {
    return !!app.findProvider(id);
  };

  app.findProvider = function (id) {
    for (var i = 0; i < app.providers.length; i++) {
      if (app.providers[i].id === id) return app.providers[i];
    }
    return null;
  };

  function openSource(p) {
    app.provider = p;
    app.topbar.setSource(p.name);
    destroyCurrent();
    open(app.router.reset('home', {}));
  }

  app.setProvider = function (id) {
    var p = app.findProvider(id);
    if (!p) return;
    app.store.setSetting('provider', id);
    openSource(p);
  };

  function visibleProviders(items, health) {
    return Sozo.Providers.visible(items, health, app.device.able);
  }

  // The health check and a slow relay answer after the first screen. While the viewer has not touched the
  // remote, Home still goes to the source they chose, or from a default that is down to one that works.
  function refreshProviders() {
    if (!app.liveProviders) return;
    app.providers = visibleProviders(app.liveProviders, app.health);
    var best = Sozo.Providers.pick(app.providers, app.store.getSetting('provider', null));
    if (!best || best.id === app.provider.id) return;
    if (askedFirst) {
      app.provider = best;
      app.topbar.setSource(best.name);
      app.router.reset('home', {});
      app.router.push('profiles', {});
      return;
    }
    if (Nav.moves() !== movesBefore || !app.router.isRoot() || Sozo.Dialog.isOpen()) return;
    openSource(best);
  }

  app.setProviders = function (items, health) {
    app.providers = visibleProviders(items, health);
    var saved = app.store.getSetting('provider', null);
    var gone = !!app.provider && !app.findProvider(app.provider.id);
    app.provider = (app.provider && app.findProvider(app.provider.id)) || Sozo.Providers.pick(app.providers, saved);
    if (app.provider) app.topbar.setSource(app.provider.name);
    // Saved screens hold the old source's cards. The current one stays open, with Home under it.
    if (gone && app.screen) {
      var cur = app.router.current();
      app.router.reset('home', {});
      if (cur.name !== 'home') app.router.push(cur.name, cur.params);
    }
  };

  app.setLanguage = function (override) {
    app.store.setSetting('language', override);
    applyLanguage();
    app.topbar.rebuild();
    if (app.provider) app.topbar.setSource(app.provider.name);
    refreshWho();
    reopen();
  };

  function reopen() {
    saveCurrent();
    open(app.router.current());
  }

  function applyLanguage() {
    var override = app.store.getSetting('language', 'auto');
    var nav = root.navigator && (root.navigator.language || (root.navigator.languages && root.navigator.languages[0]));
    var lang = I18n.resolve(override, nav);
    I18n.set(lang);
    doc.documentElement.lang = lang;
  }

  app.openDetail = function (card, provider) {
    app.push('detail', { provider: provider || card.provider || (app.provider && app.provider.id), card: card });
  };

  function setOffline(offline) {
    if (!offlineEl) return;
    offlineEl.textContent = View.t('offline.banner');
    offlineEl.style.display = offline ? '' : 'none';
    if (wasOffline && !offline) {
      app.session.flush();
      if (app.screen && app.screen.onOnline) app.screen.onOnline();
      else if (!app.screen && bootRetry) bootRetry();
    }
    wasOffline = offline;
  }

  function fit() {
    var w = root.innerWidth || 1920;
    var h = root.innerHeight || 1080;
    var scale = Math.min(w / 1920, h / 1080);
    var el = doc.getElementById('app');
    var v = scale === 1 ? '' : 'scale(' + scale + ')';
    el.style.webkitTransform = v;
    el.style.transform = v;
  }

  // Provider list comes first: without it nothing is shown, as the live answer keeps removed
  // sources out. Health is secondary and may fail quietly.
  function boot() {
    var bootEl = null;

    function showError(err) {
      hideSplash();
      if (bootEl) Dom.remove(bootEl);
      bootEl = View.errorView(err, function () { attempt(); });
      bootRetry = function () { attempt(); };
      screenEl.appendChild(bootEl);
      Nav.ensure();
    }

    // A TV waking up often has no route for a few seconds, so a dropped connection gets more tries
    // here than anywhere else. Nothing else can be shown until this answers.
    function attempt(left) {
      var tries = typeof left === 'number' ? left : BOOT_TRIES;
      bootRetry = null;
      if (bootEl) { Dom.remove(bootEl); bootEl = null; Nav.clear(); }
      var waitEl = View.spinner();
      screenEl.appendChild(waitEl);
      app.api.providers(function (err, data) {
        if (!err) {
          app.device.offer(data.items);
          app.device.whenKnown(function () { Dom.remove(waitEl); show(data.items); });
          return;
        }
        Dom.remove(waitEl);
        if (err.kind === 'network' && tries > 0) {
          var again = View.spinner();
          screenEl.appendChild(again);
          root.setTimeout(function () { Dom.remove(again); attempt(tries - 1); }, BOOT_DELAY);
          return;
        }
        showError(err);
      });
    }

    function show(items) {
      app.setProviders(items, null);
      if (!app.providers.length) {
        showError({ kind: 'http', status: 503, code: null, retryAfter: null });
        return;
      }
      app.liveProviders = items;
      open(app.router.reset('home', {}));
      catchUp();
      app.api.health(function (herr, health) {
        if (herr) return;
        app.health = health;
        refreshProviders();
      });
    }
    attempt();
  }

  function start() {
    screenEl = doc.getElementById('screen');
    offlineEl = doc.getElementById('offline');
    splashEl = doc.getElementById('splash');
    fit();
    root.addEventListener('resize', fit, false);
    applyLanguage();
    app.relabel = Sozo.Relabel.create({
      isWebOS: Sozo.Platform.isWebOS(root.navigator && root.navigator.userAgent),
      onChange: function () { app.device.relayChanged(); }
    });
    Dom.retryImages(function (url) { return app.relabel.ready() ? app.relabel.wrap(url) : null; });
    app.device = Sozo.Device.create({
      relay: app.relabel,
      onChange: refreshProviders
    });
    app.api = app.device.wrap(Sozo.Api.create({ onStatus: function (ok) { setOffline(!ok); } }));
    app.relabel.start();
    app.device.start();
    app.topbar = Sozo.Topbar.create(app);
    app.session = Sozo.Session.create({ store: app.store, onChange: onAccount });
    app.session.start();
    forKids = Sozo.Filter.isKids();
    refreshWho();
    doc.addEventListener('visibilitychange', function () {
      if (doc.hidden) return;
      app.session.wake();
      if (app.screen && app.screen.onWake) app.screen.onWake();
    }, false);
    Nav.init(doc.getElementById('app'));
    Nav.onBack(function () { app.back(); });
    root.addEventListener('online', function () { setOffline(false); }, false);
    root.addEventListener('offline', function () { setOffline(true); }, false);
    if (root.navigator && root.navigator.onLine === false) setOffline(true);
    boot();
  }

  Sozo.App = app;
  if (doc.readyState === 'loading') doc.addEventListener('DOMContentLoaded', start, false);
  else start();
}(window));
