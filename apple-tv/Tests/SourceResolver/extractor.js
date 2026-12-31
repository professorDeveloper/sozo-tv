// A made-up source written the way the served ones are.
const SITE = 'https://site.test';
let visits = 0;
const Provider = {
  name: 'fake',
  async getHome() {
    visits += 1;
    const doc = parseHTML(await http_get(SITE + '/', { 'X-Asked': 'home' }));
    const items = doc.querySelectorAll('a.card').map((a) => ({
      provider: 'fake', title: a.textContent, contentUrl: new URL(a.getAttribute('href'), SITE).href,
    }));
    return { banner: [], sections: [{ key: 'new', label: 'New', items }], visits };
  },
  async search(q, page) {
    const r = await dartFetch({ method: 'POST', url: SITE + '/search', body: { q, page } });
    return { items: r.data.found, hasMore: false, status: r.status };
  },
  async getDetail(url) { await new Promise((done) => setTimeout(done, 30)); return { title: 'After a wait', url }; },
  async getEpisodes(url, opts) { return { episodes: [{ episode: 1, mediaRef: 'one' }], asked: opts }; },
  async resolveMedia(ref, opts) {
    if (ref === 'redirected') { const r = await dartFetch({ url: SITE + '/old' }); return { videoUrl: r.url, status: r.status, header: r.headers['x-mixed-case'] }; }
    if (ref === 'post-redirect') { const r = await dartFetch({ method: 'POST', url: SITE + '/login', body: 'a=b' }); return { status: r.status, location: r.headers.location }; }
    if (ref === 'cookies') { await dartFetch({ url: SITE + '/set' }); const r = await dartFetch({ url: SITE + '/echo', headers: { Cookie: 'mine=2' } }); return { sent: r.data }; }
    if (ref === 'bytes') { const r = await dartFetch({ url: SITE + '/bytes', responseType: 'base64' }); return { raw: r.data, text: base64decode(btoa('plain')) }; }
    if (ref === 'router') { const r = await dartFetch({ url: 'http://192.168.1.1/' }); return { status: r.status, data: r.data }; }
    if (ref === 'router-redirect') { const r = await dartFetch({ url: SITE + '/to-router' }); return { status: r.status }; }
    if (ref === 'file') { const r = await dartFetch({ url: 'file:///etc/hosts' }); return { status: r.status }; }
    if (ref === 'huge') { const r = await dartFetch({ url: SITE + '/huge' }); return { status: r.status }; }
    if (ref === 'refused') { const r = await dartFetch({ url: SITE + '/refused' }); return { videoSources: r.data.links.map((x) => x) }; }
    if (ref === 'sentence') throw new Error('SOURCE_GONE: This title was removed by the source.');
    if (ref === 'slow') { await dartFetch({ url: SITE + '/slow' }); return { videoSources: [] }; }
    if (ref === 'never') return new Promise(() => {});
    if (ref === 'loop') { for (;;) {} }
    if (ref === 'nothing') return undefined;
    if (ref === 'reach') return { native: typeof __native, timer: typeof setInterval, lang: opts.lang };
    return { videoSources: [{ quality: 'Auto', videoUrl: SITE + '/' + ref + '.m3u8', type: 'hls' }] };
  },
};
