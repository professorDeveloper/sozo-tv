# Sozo for LG webOS TV

A plain web app for LG TVs: browse a source, search, open a title and watch it, using the remote's
arrows, OK and Back or the Magic Remote pointer. It talks to the same backend as the other Sozo TV
apps. The catalogue is only ever read. Signing in is optional, and only then does the app write: to the
account's own history, My List and session ([below](#account)).

> **What has run on a real TV.** One TV is on record: an LG with webOS 10.3, in November 2026. On it a vidapi
> film and two sportstv channels played, and seven relayed sources played, seeked and exited. How the app was
> installed there, and whether the rest of it was checked, is not recorded. Nothing is on record for older
> webOS, or for what was added on 2026-12-31: sources that open on the TV itself, the account, subtitles found
> online and skipping. Anything else here that says "plays" or "passes" means desktop Chrome.

## Requirements

- **TV:** webOS TV 4.x or newer is the target. webOS 4.x has Chromium 53, the oldest engine the code
  allows for, so the shipped JavaScript is plain ES5 with no build step or framework.
- **Computer:** Node.js 20 or newer, on the same network as the TV.
- **LG account:** a free LG Developer account for the Developer Mode app.

Nothing loads from outside the package except API, image, video and subtitle requests, and the source scripts the
API serves ([below](#opened-on-the-tv)). hls.js 1.5.20 is vendored in `vendor/hls.js` with its Apache-2.0 licence.

## Build the package

```sh
cd webos
npm ci --ignore-scripts
npm run package
```

This copies only the shipped files to `dist/app` and the relay service (`service/`) to `dist/service`,
runs `ares-package --check`, and writes `dist/ipk/com.soplay.sozo.webos_<version>_all.ipk` (about 306 KB). It
then opens the ipk and fails unless it holds exactly the shipped app and service files, byte for byte.
`ares-package` prints a generic Node.js version notice for any package with a service; that one notice is
allowed, because `service/` is held to ES5 by the tests.

`--no-minify` is deliberate. By default `ares-package` runs terser over every `.js`, including
`hls.min.js`, so the ES5 checks would no longer describe what ships.

The `webOS CI` workflow also builds the ipk and keeps it as the `sozo-webos-ipk` artifact for 14 days.
The TV release workflow (`.github/workflows/release.yml`, Actions → Release → Telegram) builds this ipk
together with the Android TV APK and the Apple TV IPA, gives all three the same version (it writes it into
`appinfo.json` and `js/app.js`), and attaches the ipk to the same GitHub Release as
`sozo-tv-<version>-webos.ipk`.

## Install with Developer Mode

1. On the TV, install **Developer Mode** from the LG store, sign in with the LG Developer account, turn
   on **Dev Mode Status** and let the TV restart.
2. Open the Developer Mode app again and turn on **Key Server**.
3. On the computer, from `webos/`:

   ```sh
   npx ares-setup-device                      # add: name tv, the TV's IP, port 9922, user prisoner, no password
   npx ares-novacom --device tv --getkey      # asks for the 6-character passphrase shown on the TV
   npx ares-device --system-info --device tv  # checks the connection
   npx ares-install --device tv dist/ipk/com.soplay.sozo.webos_<version>_all.ipk
   npx ares-launch --device tv com.soplay.sozo.webos
   ```

To debug, use `npx ares-inspect --device tv --app com.soplay.sozo.webos`. To remove the app, use
`npx ares-install --device tv --remove com.soplay.sozo.webos`.

These steps come from [LG's Developer Mode guide](https://webostv.developer.lge.com/develop/getting-started/developer-mode-app).
No run of these exact steps with this app is on record.

### The Developer Mode session expires

Developer Mode runs for a limited time, shown in the app's **Remain Session** field. The webOS Homebrew
project [gives the limit as 1000 hours](https://www.webosbrew.org/devmode/). Press **EXTEND** while the TV
is online, before it runs out: LG says an expired session cannot be extended.

Once it has expired, the next reboot turns Developer Mode off and **removes the installed apps**, this
one included. The same happens after ten reboots without a network. Without a Sozo account, saved positions
and My List live only on the TV, so expect to lose them too. The fix is to renew the session and reinstall.

## Rooted TVs

Rooting is not needed and carries its own risk. On a TV that is already rooted with
[Homebrew Channel](https://github.com/webosbrew/webos-homebrew-channel), the session limit does not apply
([comparison](https://www.webosbrew.org/rooting/)). Copy the ipk to the TV and install it with
[webOS Dev Manager](https://www.webosbrew.org/devmode/) or with the command from Homebrew Channel's README:

```sh
luna-send-pub -i 'luna://com.webos.appInstallService/dev/install' '{"id":"com.ares.defaultName","ipkUrl":"/tmp/com.soplay.sozo.webos_<version>_all.ipk","subscribe":true}'
```

This has not been tried with Sozo, and Sozo is not in the Homebrew Channel repository.

## Sources

On 2026-12-31 the backend listed 57 ordinary sources. The app allows 26 (`js/lib/providers.js`): 14 that the
backend opens itself, and 12 that open on the TV. It shows one only if the live API still offers it. The
catalogue changes often. Until the viewer chooses a source the app opens uzbeklar or, while the API reports
uzbeklar as down, the first source in the list that is not.

### Opened by the backend

Results are from one live run in desktop Chrome in November 2026, with one title per source:

| Source | Type | Language | Result in desktop Chrome |
| --- | --- | --- | --- |
| uzbeklar | Films and series | Uzbek | Played, 720p mp4. On 2026-12-31 the API found no player for 5 of 5 titles (`SOURCE_NO_PLAYER`), and the app says so. |
| idub | Films and series | Uzbek | Played, 720p mp4 |
| animevost | Anime | Russian | Played, 720p mp4 |
| supercartoons | Cartoons | English | Played, 720x525 mp4 |
| anilibria | Anime | Russian | Played, 1080p HLS through hls.js |
| worldlivetv | Live | Many | Played, 1080p HLS through hls.js |
| livetvindia | Live | Hindi | Played, 1080p HLS through hls.js |
| sportstv | Live | Many | **Did not play**, cause not checked. The chooser appears. It also has a plain-HTTP host and one HEVC channel. |

Six more play on webOS only, through the relay with the headers the API declares (see below). Most of
their hosts answer 403 without them, and a browser `<video>` cannot send a Referer or Origin of its choice.
All six, and uhdmovies, which has since gone, played, seeked and exited on an LG webOS 10.3 TV in November 2026:

| Source | Type | Language | Through the relay |
| --- | --- | --- | --- |
| anikage | Anime | English | HLS: playlist, variant and segment. Needs Referer and Origin `anikage.cc`. |
| rareanimes | Anime | Hindi | HLS: playlist, variant and segment. Needs the declared User-Agent. |
| tioanime | Anime | Spanish | mp4 byte ranges. Needs the declared Referer. |
| animeav1 | Anime | Spanish | mp4 byte ranges, needs the declared Referer. The mp4 is AV1, so older TVs fall to the next source. |
| yummyanime | Anime | Russian | HLS: playlist and segment. 10 of 10 titles resolved in 1 to 2 s. |
| cinestream | Films | Many | mkv byte ranges, often labelled mp4: h264 or HEVC 10-bit with EAC3 audio. |

cinestream is marked `mkv: true`, so the app accepts Matroska from it and plays it as a file through the
relay, which names it `video/x-matroska`. The TV's own media pipeline decodes it. Other providers still
reject mkv.

Many of these files carry several audio tracks, Hindi first. The player enables the track the viewer chose last,
by its language and name, then the UI language, then English, over the file's default. The Audio panel saves a new
choice. HLS streams with several tracks follow the same rule, with the native player and with hls.js.

Where a source gives an episode in several voices (`availableLangs`, such as `sub` and `dub`), the Audio panel lists
them, a choice goes on from the same place, and the next episode keeps it. No source on this list did so on
2027-01-01: the two that do, anikai and hianimes, cannot play here.

Their subtitles are inside the file. The TV does not expose them as `textTracks`, and its media service sends
the track list only to the web engine. So the relay reads the Matroska header (`/t`, the first 512 KB, or
the Tracks element its SeekHead points to) and lists the text subtitles. Picking one calls `selectTrack` and
`setSubtitleEnable` on `com.webos.media`, both open to apps, and the TV draws the subtitles itself. Image
subtitles (PGS, VobSub) are left out, as the TV does not number them either. Embedded subtitles start off,
and a chosen language is remembered, with a full track preferred over a forced one.

A TV takes a different path for HLS: it tries the platform's native player first, which needs no CORS, and
uses hls.js only as a fallback where the source allows it. sportstv played natively on the webOS 10.3 TV at
1080p without the relay or hls.js (Setanta Sports 1 Eurasia via `stream.mcquack.net` and Futbol via
`185.121.1.163:8083`, both plain HTTP). vidapi's segments were named `.html` and sent as `text/html` then. The
native player of that TV rejected them at once (`MEDIA_ELEMENT_ERROR: Format error`), while hls.js played the
same stream at 1080p. So vidapi goes through the relay below, with hls.js as the fallback.

### Opened on the TV

Some sites refuse the backend's address but answer a home connection. For those the API serves a script to
the phone apps: `GET /contents/providers` names it in `extractor`, and `GET /extractors/<name>` returns it. This
app runs the same scripts (`js/lib/device.js`), so a fix on the server reaches the TV without a new ipk.

- **vidapi (VixSrc)** gets its lists from the backend and its video from the script. When the script fails,
  the backend is asked too. An expired link is resolved again the same way. The backend's own answer for its
  video was 503 on 2026-12-31: "the source refuses this server; it plays when the app resolves it on the device".
- **Eleven more** exist only as scripts, which also give Home, search, categories, titles and episodes.

Each was played on 2026-12-31 from one connection in Tashkent, in this app's player in desktop Chrome with an LG
user agent and the real relay, up to three titles each. "Titles" is how many of a wider sample gave a stream
that the relay could read:

| Source | Type | Language | Played in the app | Titles |
| --- | --- | --- | --- | --- |
| vidapi | Films and series | English | HLS, 1282x534, seek | 7 of 14. The rest are not on VixSrc, and the app says so. |
| rutube | Films and series | Russian | HLS, up to 1080p, seek | 8 of 8 |
| multsinfo | Cartoons | Russian | mp4, up to 720p, seek | 8 of 8 |
| dreamcast | Anime | Russian | HLS, 480p at the start, seek | 8 of 8 |
| animaunt | Anime | Russian | mp4, 1080p, seek | 7 of 8. Its search finds little, as it leaves out titles without the studio's own player. |
| anidub | Anime | Russian | HLS, 481p at the start, seek | 8 of 8 |
| animeindo | Anime | Indonesian | HLS, 480p at the start, seek | 6 of 8 |
| kanald | Series | Turkish | HLS, 360p at the start, seek | 8 of 8 at the second try, 5 of 8 at the first: its host was slow to open some videos. |
| showtv | Series | Turkish | HLS, 240p at the start, seek | 6 of 8 at the second try, 2 of 8 at the first, for the same reason |
| arte | Series, films, documentaries | French | HLS, 1080p, seek | 8 of 8 |
| artede | Series, films, documentaries | German | HLS, 1080p, seek | 7 of 8 |
| artees | Series, films, documentaries | Spanish | HLS, 1080p, seek | 8 of 8 |

**Where a script runs.** In a Web Worker of the page, started from the script's text. It has no page, storage, Luna
bridge or network there: `fetch` and the like are removed before it starts. Its way out is a message to the app,
which passes the request to the service. When the viewer leaves a screen, the requests it was waiting for are dropped.
The Node.js of the service was not used for this: it has no such isolation, and it is as old as the TV
([v0.12 on webOS 4, v8 on 5 and 6](https://webostv.developer.lge.com/develop/guides/js-service-basics)).

**Which TVs can.** At start the app runs three short samples in a Worker and keeps the newest that works, so it asks the
engine and not the version number. Sources that need more than the TV has are not listed, and none are when the
service is down or there is no Worker. By [LG's engine table](https://webostv.developer.lge.com/develop/specifications/web-api-and-web-engine):

| webOS TV | Chromium | vidapi (needs ES2018) | The eleven others (ES5) |
| --- | --- | --- | --- |
| 4.x | 53 | Hidden | Shown |
| 5.x | 68 | Shown | Shown |
| 6.x and newer | 79 and newer | Shown | Shown |

The API's shared runtime (ES2020) is loaded from Chromium 80 on. All twelve scripts were run without it, at the
level in this table, and still gave a playable stream.

The service matters as much as the engine, because its Node.js makes the requests. On 2026-12-31 it was run on the
official Node.js builds of the versions named above, on a Mac, with one to three titles per source:

| Node.js | TVs | Result |
| --- | --- | --- |
| v0.12.2 | webOS 4 | All eleven gave a stream the relay could read. Without `service/roots.js` two did. |
| v8.12.0 | webOS 5 and 6 | All twelve did. Without `service/roots.js` and the curve setting nine did. |

`service/roots.js` holds 13 public root certificates that these versions are too old to know, such as Let's Encrypt's. The
relay tries them only for a host whose certificate it could not confirm, and never skips the check. LG's own builds of
Node.js may differ from the official ones.

### The relay service (webOS only)

The ipk carries a small JS service, `com.soplay.sozo.webos.service` (`service/`). At startup the app
subscribes to it through `PalmServiceBridge`; the service listens on `127.0.0.1` on a free port and answers
with that port and a random per-run token. For a provider marked `relabel: true`, such as vidapi, the native
player is given `http://127.0.0.1:<port>/<token>/p?u=<stream URL>`. The service fetches the same bytes,
names them by content (`#EXTM3U` as a playlist, `0x47` as MPEG-TS, and so on) instead of trusting
`text/html`, and rewrites every playlist URI to come back through itself. Nothing is decoded or changed.

On an LG webOS 10.3 TV in November 2026 a vidapi film started in 1.7 s at 1920x800 this way, and hls.js was never loaded;
plain hls.js starts on the lowest level. hls.js, when it is needed, reads the stream through the relay too, as
some hosts send no CORS header. Off webOS nothing calls the service.

For a provider also marked `relayHeaders: true`, the app adds `&h=<JSON>` with the headers the API declares
for that source, and the relay sends them upstream. They are also carried on every playlist URI it rewrites.
Only `User-Agent`, `Referer`, `Origin`, `Accept` and `Accept-Language` pass, each printable and at most 1024
characters. Anything else, such as `Cookie` or `Authorization`, still rejects the source in the app and is
dropped by the relay. mp4 sources from these providers go through the relay too. Those the backend opens never use
hls.js, which cannot send those headers when the relay is down. Off webOS they fail and the chooser appears.

`POST /<token>/f` fetches one page or API answer for a source script. It takes `GET`, `HEAD` and `POST` to http and
https addresses only. Loopback, home network and other private addresses are refused, by name, by number and after a
redirect. `Authorization`, `X-Sozo-*` and connection headers are dropped, and nothing of the account is given to a script.
A request may take 25 seconds and 256 KB, and an answer 6 MB unpacked. The scripts get no cookie store and no way
past a Cloudflare check, so sources that need either are left out.

### Why the other 31 are left out

The first group was checked with real requests on 2026-12-31, the second in November 2026.

| Checked 2026-12-31 | What happened |
| --- | --- |
| vidsrcbuzz | Its embed pages answered 403, for a film and for a series, with the script and with plain curl. |
| uhdmovies | Its only address, `uhdmovies.ceo`, does not exist in DNS. |
| animehay | Cloudflare check (403) on every list and search. |
| animedia | The script found no titles on its pages. |
| hdhub4u | Both titles tried had no link that resolves. |
| fourkhdhub | In 4 of 10 titles the first three links answered 401, and the player stops after three. The rest are mkv, mostly 4K, which only a TV can judge. |
| kisskh | 18+ titles on its home page. Its script needs the ES2020 runtime, and the one link tried had no scheme. |
| kkphim | 18+ films in its search, with Vietnamese titles the filter does not know. |
| latanime | Only iframes, 0 of 8 titles. |
| coflix | 4 of 8 titles. All four that failed were series. |
| kinolar | 2 of 8 titles. The others had no episode or video on the page. |
| vsmov | Its script asks for the phone app 3.2.1 or newer. |

| Checked in November 2026 | Sources |
| --- | --- |
| 18+ titles in their results | thenkiri, internetarchive, peertube, wikimedia, musictv |
| Headers alone are not enough: anikai answers 400, anikoto's CDN has a broken TLS chain, hianimes is iframes with WebView sniffing, primesrc links answer 403 even with the headers | anikai, anikoto, hianimes, primesrc |
| Need a signer or local proxy | asilmedia, uzmovi, animeheaven |
| Iframes with WebView sniffing only | multimovies |
| `magnet:` links | nyaa, torastream |
| Video with no audio | filmzie |
| Unreliable: timeouts or most titles failing | animexin |

animesdigital and animeworld are new in the backend and were not checked.

Adult providers are never listed or opened, and the `X-Sozo-Adult` header is never sent.

## Account

Settings → Account → Sign in shows a QR code and eight letters. The phone opens the link, or
`sozo.azamov.me/link` is opened by hand, and the TV is allowed there. It is the route the Android TV and Apple TV
apps use (`POST /auth/device/code`, `/token`, `/refresh` and `/logout`), so the backend needed no change. The app
runs from `file://`, and the API answers any origin: a browser test signs in and syncs against a local server that
answers preflights as the backend's `cors()` does. A real preflight to production was not tried.

- **Profiles.** With more than one, "Who is watching?" asks. A profile without a PIN opens by itself the next time,
  and one with a PIN asks each time the app starts. Profiles are made and changed on the phone. Back leaves the
  question open and the TV usable, but what is watched then belongs to nobody and goes when a profile is opened.
- **Continue watching and My List** are the account's while a profile is open, both ways. The TV sends a change
  about two seconds after it is made, a playing position every three minutes and on leaving the player, and reads
  the account at the start, after each change and when the app comes back to the front. Changes made without the
  internet are kept and sent later.
- **What was on the TV before signing in** joins the first profile that is opened, once. The newer position wins,
  and nothing is listed twice. A child's profile does not take it.
- **Not shown:** titles from sources this TV cannot play. My List says how many there are, and they stay in the account.
- **Signing out** ends the session on the server and removes the account's titles from the TV. If something has not
  been sent yet, the app says how much and asks again.
- **Tokens** are kept in `localStorage`, which on webOS belongs to the app. They go to `apisozo.azamov.me/api/auth/`
  and nowhere else, never into a URL or the console. The browser tests check that.

`js/lib/account.js` holds the session, `library.js` one profile's lists, `sync.js` the exchange, and `session.js` ties
them to the store. The rules for numbering episodes and for what counts as finished follow the phone app, because
the account's rows are shared with it.

## Subtitles and skipping

**Find online** in the subtitle panel looks for the title on Cinemeta (`v3-cinemeta.strem.io`), which gives its IMDb
id, and asks the Sozo API for the subtitles filed under it, as the Android TV app does. Cinemeta is told the title
and nothing else, and only when the viewer asks or the previous episode had such subtitles. The year must match as
well, except that a later season may carry its own year. In a sample of 48 titles from eight sources on 2026-12-31 it
found subtitles for 29: most from vidapi, cinestream and the anime sources, but 2 of 12 from uzbeklar and idub, whose
titles are in Uzbek.

A file whose host lets no web page read it is fetched once more through the relay. The text has four sizes, and the
choice is kept. Subtitles inside an mkv are drawn by the TV, in its own size.

**Skip intro**, recap and credits appear where the source marks those parts. Today that is anilibria.

## Limits

- **18+ filtering is not a guarantee.** The app excludes sources, turns off search and related titles on
  vidapi, and filters text on every card and detail page (`js/lib/filter.js`). A title, a genre and a description
  are judged differently: "Sex Education" and "18 years ago" stay, "18+" and "erotic drama" go. In a child's profile,
  and while nobody has said who is watching in a household that has one, the subject is enough. An adult film with an
  innocent title and no genre can still slip through. `test/fixtures/adult-table.js` holds the examples; add one
  there when something is hidden or shown wrongly.
- **Old certificates.** Several sources and image hosts use Let's Encrypt chains, whose root a webOS 4 TV may not
  trust. A picture that fails is asked for once more through the relay, which brings newer roots of its own. Streams that
  do not go through it depend on the TV, and so does the Sozo API: it is trusted through GlobalSign Root CA, which
  old TVs know, until that signature on GTS Root R4 ends on 2028-01-28.
- **Network.** Sources were measured from one connection in Tashkent, and may behave differently elsewhere.
- **Playback.** No DASH, DRM, torrents or downloads, and mkv only from cinestream. With native
  HLS the TV picks the variant, so the only quality choice is the source list.
- **Accounts.** Other lists of the phone app, such as Watch later, comments and notifications are not on this TV.
  The account keeps at most 100 history rows and 200 My List titles.
- **Images.** Some posters do not load, such as animevost's, whose host has an expired certificate. Each
  card keeps a titled placeholder.
- **Languages.** The ten of the other Sozo TV apps: English, Uzbek, Russian, Turkish, German, Spanish, French,
  Portuguese, Dutch and Indonesian. Seven of them were translated without a native reader. Reasons the sources are known
  to give are translated, and others are quoted as the source wrote them. The on-screen keyboard has plain Latin
  and Cyrillic letters only.

## Tests

```sh
npm ci --ignore-scripts
npx playwright-core install chromium chromium-headless-shell   # browsers for the three browser suites

npm test                # unit, ES5 parse, API and CSS lint, package checks
npm run test:browser    # app and player in headless Chromium, stubbed API
npm run test:e2e        # journeys, screens and stress, stubbed API
npm run test:e2e:live   # real journeys against production, GET only
SOZO_LIVE=1 SOZO_SOURCES=vidapi,rutube node --test test/e2e/sources.test.js   # just these sources
```

CI runs `npm test` and `npm run package`. The live suite needs a browser with H.264 and AAC. It depends on
real streams and is not fully stable: in November 2026 one of four journey runs failed, when a chosen
anilibria quality fell back to the other one and the journey could not continue. Run it gently, as it uses
the production API.

The live source test runs the sources that open on the TV with an LG user agent and the real relay on this computer.
Run it before adding an id to `js/lib/providers.js`.

The ES5 and CSS checks are static, so they catch syntax and known missing APIs but do not prove the app runs
on Chromium 53. On 2026-12-31 it was also run by hand in Chromium 53.0.2785.0 for macOS, against a stub API: Home,
signing in, a profile with a PIN, My List and history both ways, a webm clip, Skip intro, subtitles found online and
signing out worked, with no page errors and nothing outside the safe area. That is the engine of webOS 4 on a computer,
not a TV: it says nothing about LG's media pipeline, its speed or its certificates.

## Before calling this verified on a TV

- Install on the oldest TV available and check Home, Search, Detail and the exit dialog.
- Play one mp4 source and one HLS source, then seek, change source and resume.
- Play vidapi and one of the eleven device sources on any TV: only desktop Chrome has run their scripts. If they are
  missing from the source list, the service or the Worker did not start.
- On webOS 4, check that vidapi is not listed and that the eleven others open.
- Play sportstv and the six relayed sources on webOS older than 10.3, cinestream's mkv especially.
- Sign in with a phone, watch something on each side, and check that it appears on the other. Sign out.
- On webOS 4, check that uzbeklar's posters appear: their host uses a Let's Encrypt certificate.
- Leave Home open overnight with the TV in standby, and check that new titles arrive.
- Use the Magic Remote pointer, the arrows, OK and Back, including held keys.
- Check that the screensaver stays off during playback and how `ended` behaves.
