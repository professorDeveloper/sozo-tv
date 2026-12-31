(function (root) {
  'use strict';
  var Sozo = root.Sozo || (root.Sozo = {});
  Sozo.Screens = Sozo.Screens || {};
  var Dom = Sozo.Dom;
  var h = Dom.h;
  var View = Sozo.View;
  var Nav = Sozo.Nav;
  var Model = Sozo.Model;

  var COLS = 6;

  function toCard(e) {
    return { provider: e.provider, contentUrl: e.url, title: e.title, thumbnail: e.thumbnail, year: e.year };
  }

  Sozo.Screens.mylist = function (app, params, state) {
    var el = h('div', 'mylist');
    var saved = state || {};
    var cols = {};
    var shown = '';

    function visible(list) {
      return list.filter(function (e) { return app.isVisible(e.provider); });
    }

    function open(e) {
      app.openDetail(toCard(e), e.provider);
    }

    function hiddenTitles() {
      return app.session.hiddenInList() + app.store.myList().length - visible(app.store.myList()).length;
    }

    function shape() {
      return JSON.stringify([app.store.continueList(), app.store.myList(), hiddenTitles()]);
    }

    // stay: the viewer is on the top bar, or already somewhere on this screen, and is not moved.
    function render(stay) {
      var startedAt = Nav.moves();
      var history = visible(app.store.continueList());
      var mine = visible(app.store.myList());
      var indices = saved.indices || {};
      var page = new Sozo.Page({ viewH: app.contentH(true) });
      shown = shape();
      cols = {};
      Dom.disposeTree(el);
      Dom.clear(el);
      if (mine.length) el.classList.remove('is-empty'); else el.classList.add('is-empty');

      if (history.length) {
        var row = new Sozo.Collection({
          key: 'continue', items: history, cellW: View.POSTER.cellW, cellH: View.POSTER.cellH, index: indices['continue'] || 0,
          render: function (e) {
            return View.posterCard(toCard(e), function () { open(e); }, { progress: Model.progressRatio(e.position, e.duration), sub: View.continueNote(e) });
          }
        });
        cols['continue'] = row;
        page.add(View.row(View.t('home.continue'), row), row);
      }

      page.add(h('div', 'row-label mylist-label', View.t('mylist.title')));
      if (mine.length) {
        var grid = new Sozo.Collection({
          key: 'mine', items: mine, cols: COLS, cellW: View.POSTER.cellW, cellH: View.POSTER.cellH, index: indices.mine || 0,
          render: function (e) { return View.posterCard(toCard(e), function () { open(e); }); }
        });
        cols.mine = grid;
        page.add(grid.root, grid);
      } else {
        page.add(View.message(View.t('mylist.empty')));
      }
      if (hiddenTitles() > 0) page.add(h('div', 'mylist-note', View.t('mylist.hidden', { n: hiddenTitles() })));
      if (app.session.account.state() === 'guest') {
        page.add(h('div', 'mylist-account reveal-unit', [
          h('div', 'settings-text', View.t('account.guest')),
          View.button(View.t('account.signIn'), function () { app.push('signin', {}); }, { fid: 'account' })
        ]));
      }
      el.appendChild(page.root);
      page.updateActive();
      if (stay || (saved.focus && View.restoreFocus(saved.focus, el, cols))) return;
      var first = cols['continue'] || cols.mine;
      if (first) app.focusWhenIdle(startedAt, first.restore());
    }

    function places() {
      var idx = {};
      for (var k in cols) if (Object.prototype.hasOwnProperty.call(cols, k)) idx[k] = cols[k].index;
      return idx;
    }

    return {
      el: el,
      start: function () { render(false); },
      onLibrary: function () {
        if (shape() === shown) return;
        var cur = Nav.current();
        var inside = !!cur && el.contains(cur);
        saved = { indices: places(), focus: inside ? View.describeFocus() : null };
        View.withoutAnimation(el, function () { render(!inside); });
      },
      capture: function () { return { indices: places() }; },
      destroy: function () {}
    };
  };
}(window));
