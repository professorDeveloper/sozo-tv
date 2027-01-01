# Sozo TV for Apple TV

Native tvOS client built with SwiftUI and AVKit. It reads the Sozo REST content contract and,
unless the build setting below is `NO`, downloads and runs the source scripts that the Sozo API
serves. Android-only CloudStream/Aniyomi binaries are not loaded on Apple TV.

Generate/open the project:

```sh
xcodegen generate
open SozoTV.xcodeproj
```

Set a Development Team for device builds. Simulator builds use ad-hoc signing, including the application identifier needed by Keychain.
Do not set `CODE_SIGNING_ALLOWED=NO`: that launches but breaks real credential storage.

## Source scripts run on the Apple TV

Some sources, the default one (VixSrc, id `vidapi`) among them, refuse Sozo's server and only
answer a viewer's own internet address. For those the app does what the phone and Android TV
apps do: it runs the source's script itself.

**What is loaded.** JavaScript text: the shared helpers (`/api/extractors/runtime`) and one
script per source (`/api/extractors/<name>`). They are the same files the phone app uses. They
can change on the server without an app update.

**From where.** Only from the Sozo API, over https, without the account token. Each file is
kept in the app's Caches folder by name and version, and a new version replaces the old one.

**How it runs.** In JavaScriptCore, which is part of tvOS, one context per source, away from
the main thread. A script gets a fetch function, timers, `URL` and base64 helpers. It cannot
read the Sozo token, the profile, files or another source's cookies, and it cannot open
addresses on the home network. A page is limited to 8 MB and 40 seconds; a call to 45 seconds
for links and 60 for titles. Leaving the page stops it. A script stuck in an endless loop is
given up at the same limits, but JavaScriptCore has no public way to stop its thread, which
keeps running until the app closes.

**Which sources.** The API's `mode` decides. `server`: nothing runs here. `hybrid`: titles come
from the server; links are resolved on the Apple TV first, then on the server. `client`: titles
and links both come from the script. Sources that need a web page, or that only give files
AVPlayer cannot open (MKV, torrents, web pages), are left out, and the Sources screen lists each
one with the reason. That list of formats is `SourceRouting.unplayable`.

### Turning it off for a store build

One line in `project.yml`, followed by `xcodegen generate`:

```yaml
SOZO_DEVICE_RESOLVERS: "NO"
```

The script host is then not compiled in, JavaScriptCore is not linked, and only `server`
sources are shown. New profiles start with the first of those instead of VixSrc. The value in the
repository is `YES`, and `scripts/release.sh` builds whatever the file says, so set it before
archiving a build for App Review.

**A decision for the owner.** App Store Review Guideline 2.5.2 says an app may not download or
run code that introduces or changes its features. Scripts fetched from our API and run in
JavaScriptCore may be judged to do that, and a build with `YES` can be rejected for it. Whoever
submits the app decides between `NO` and submitting with `YES` and describing it to App Review.
The Sources screen tells viewers that scripts run on the device; keep it that way, and do not
switch this by server flag or date.

## Profiles and Liquid Glass

The native profile hub includes household profile creation/editing/deletion, bundled avatars,
PIN entry with a remote-friendly keypad, kids restrictions, account name editing, library,
watch history, recent activity, notifications, friends, linked-device management, source
selection, support tickets and appearance/playback settings. Requests carry the selected
profile; credentials use Keychain with refresh-token rotation. Profile/account changes
invalidate in-flight requests. Source and playback preferences are isolated by account and
profile; they outlast a sign-in that ended and go when the viewer signs out.

Liquid Glass uses the native SwiftUI API on tvOS 26 and later. Older versions and Reduce
Transparency use solid surfaces; Reduce Motion disables focus scaling. Focus decoration
uses a short transition without continuously animating full-screen blur.

Playback uses AVKit. Android CloudStream/Aniyomi extensions,
Android offline downloads and mpv shaders are not portable to this client. AniList/MAL
linking remains on mobile; this screen explains that rather than copying mobile credentials.
A quality limit selects available resolution; it does not upscale an SD source.

## Verification

Install FFmpeg and xcodegen, then run the full suite on an installed tvOS simulator. The script generates isolated media and starts a loopback range server for the detail-to-player integration:

```sh
SOZO_TV_TEST_SUITE=SozoTVUITests \
SOZO_TV_DESTINATION='platform=tvOS Simulator,name=Sozo Apple TV' \
  scripts/check-playback.sh
```

Profile UI tests launch with `--profile-ui-fixture`; catalog tests use `--browse-ui-fixture`. This DEBUG-only path uses an in-memory account
and URLProtocol responses; it cannot send requests to production. The tests drive the Siri
Remote focus system. Release builds do not include the fixture implementation.

Run `scripts/check-profiles.sh` for the Foundation checks covering session transport,
profile settings, history payloads, provider envelopes, playable-source/quality policy and request cancellation. They also run a
made-up source on a copy of the real script helpers (`Tests/SourceResolver/runtime.js`, taken
from `/api/extractors/runtime`, version 2) against a fake network. Their sources live in `Tests/`. A physical Apple TV/TestFlight build requires a developer signing team and separate
on-device verification; a simulator pass is not device certification.

### Remote PIN controls

The numeric keypad keeps a fixed 3-column layout, starts on 1 and restores focus after
invalid input. Erase and cancel remain reachable even with an empty PIN; submitting fewer
than four digits is a no-op. Existing 4–8 digit PINs remain supported. Play/Pause submits
without moving to the confirmation button; Back/Menu cancels and returns focus to the
profile that opened the dialog. Creating and confirming a new four-digit PIN uses the same
keypad rather than the system text keyboard. Controls stay in place while checking the PIN.
The confirmation button is centered below zero, keeping the vertical focus path unambiguous.

Secure sign-in regression tests use the real simulator Keychain in an isolated service.
They cover save/read/rotation/delete and the complete pairing-to-profiles transition, including
relaunch persistence. Never substitute the in-memory profile fixture for these tests.
Controls use neutral white/silver focus styling.

## Languages

The app speaks English, Uzbek, Russian, Turkish, German, Spanish, French, Portuguese, Dutch and
Indonesian, the same ten as the Android TV app. It follows the Apple TV, or the language chosen
under Profile, Appearance & playback: tvOS has no Uzbek of its own to choose. The buttons of the
system player belong to tvOS and follow the next time the app starts.

Every text is in `Resources/Localizable.xcstrings`. Views use their English literals; text made
outside a view goes through `localized(_:)`. A source's own English explanation is matched to a
translated one in `SourceReason.swift`; one it does not know is shown as is only in English.
`scripts/check-localization.py` fails on a missing or empty translation and on one that loses a
value such as `%@`. Given the DerivedData of a build it also compares the catalog with the texts
in the code, both ways; `scripts/ci.sh` does that. Shelf titles, notifications and support
replies arrive from the server as they are.

## Catalog and native playback

Home includes source selection, featured titles and Continue watching: one card for each title,
with the next episode once one is over. Coming back to Home reloads it only for another profile,
another source or after half an hour; Continue watching is read each time.
Search debounces remote text entry, discards stale requests and paginates without duplicate
cards. Detail pages paginate episodes, preserve fractional episode labels and filter out
iframe pages, DASH manifests and other formats AVKit cannot open. Direct movie source
headers survive the episode endpoint. Remembered source choices and maximum quality are
scoped to the active profile; HLS adapts within the configured cap.

**Going on from the saved place.** `WatchHistory` keeps the profile's history for Home, the title
pages and the player. A title goes on from its saved place wherever it was opened, a finished one
starts over, and Play from the beginning is on a film's page, in the long-press menu of an episode
and in the player. A play that began before the history could be read never replaces a place further on.

**Voices.** When an episode lists more than one language, each is asked for at once and the source
list names it. The chosen one is remembered for the source and comes first next time.

When a link does not play, the player goes on by itself: up to three links, then one fresh
resolve and up to two more, keeping the position. A link counts as not playing when it has not
started, or not reached the saved place, after 35 seconds, or waits 30 seconds for more video.
Links the source itself marked as dead are tried last. A link that ran for a minute or more and then
stopped has usually expired, so it is renewed first. The error appears after that, with the
source's own reason when it gave one. Without an internet connection the error appears at once.
Plain http video is refused by App Transport Security, so those links are not offered.
The viewer sees one short line and VoiceOver says it.

**Skipping and the next episode.** When the server sends `skip.intro` or `skip.outro` with the
links, the player offers Skip intro and Skip credits for ten seconds. Nothing is guessed when the
times are missing. In the last ten seconds of an episode, or when credits that run to the end
begin, a countdown to the next episode appears with Next episode and Cancel; the first press of
Menu cancels it too. It counts the video's own seconds, so it waits while the video is paused.
After a jump right to the end the app asks instead. The switch is under Appearance & playback,
kept for each profile. `PlayerOffers.swift` holds these rules.

**Finding subtitles.** Search for subtitles in the External subtitles menu asks the Sozo account's
subtitle service, as the Android TV app does. The chosen subtitle language comes first, then the
app's, then English. When nobody shared that language and the account has translations left today,
a translation is offered. The service looks titles up by IMDb number. When a source gives none, the
app asks Cinemeta (`v3-cinemeta.strem.io`), which is told the title and nothing else. The year
has to match as well, because Cinemeta answers a name it does not know with other titles. The next
episode is searched in the same language. Files in the older Cyrillic, Turkish and Western code pages are read by their
language, and one broken line no longer spoils a file. These subtitles use the caption style of the
Apple TV's Accessibility settings; their size can also be chosen under Appearance & playback.

**Lists.** Add to list on a title page and My library use the lists of the phone app: Watching,
Watch later, Watched and Dropped, next to Favorites.

Artwork is downsampled off the main thread with bounded memory/disk caches and stable
placeholder geometry. Native glass containers group nearby controls; content panels remain
readable solid surfaces. Siri Remote tests cover navigation between the header/grid, search
pagination, profile management, PINs, notifications, closed support conversations and settings
isolation. Avatars load their bundled PNGs as original images. App Icon and Top Shelf use
native layered/static branded assets; the wide Top Shelf is the standard one padded with its own background.

For the actual AVKit integration checks, install FFmpeg and run:

```sh
SOZO_TV_DESTINATION='platform=tvOS Simulator,name=Sozo Apple TV' scripts/check-playback.sh
```

This generates a local 720p H.264/AAC clip and verifies resume, automatic-start preferences
and remote Play/Pause using the production player wrapper. The isolated playback probe is
DEBUG-only and cannot contact production. Integration tests explicitly skip if the generated
clip is absent. A generated clip verifies the player, not availability or codec compatibility
of every external provider. The External subtitles menu loads WebVTT/SRT tracks with the source's
allowed playback headers. Captions follow seeking and can be switched off; embedded
subtitle/audio menus remain available. Unsupported or unavailable subtitle files show a retryable
error without stopping the video.

## Source catalog and featured banners

The Home source control and profile Sources destination open the same full-screen catalog.
Search, category and language filters run locally. Duplicate/empty source IDs are dropped, and
sources that cannot work here are listed below the cards with the reason. Refresh reloads metadata. Selecting a source
checks its Home endpoint before saving the profile preference; an error keeps the previous
choice and explains how to retry. A successful catalog check is not a guarantee that every
external video is playable. New profiles prefer VidAPI when available; an explicitly saved source keeps priority.

Featured banners rotate every eight seconds while Home is active. Rotation pauses under
remote focus, in the background, and when Reduce Motion is enabled. Navigating away cancels
the rotation task. A changed provider/catalog resets the banner position.

### Seasons and shelf navigation
Episodes are grouped by explicit season metadata or the provider's season reference/label; specials and unclassified episodes remain accessible. Grouping preserves original media references and history numbering. Each Home shelf remembers its focused column while navigating vertically. Artwork loads within a bounded viewport margin.

Select reveals AVKit's timeline, audio and embedded subtitle controls. The Playback options menu adds ten-second seeking, starts from the beginning, returns to the source/quality picker, and offers the next episode for serials. History on a later episode page loads that page and selects its season before resuming. Appearance toggles use dark text on the native white focus surface.

### Recovery and profile isolation
Library and activity reset when the selected account/profile changes. A failed account-name save retries the typed draft; notification pagination retries the same failed page. Foundation and remote-driven UI regressions cover these paths.

### Additional recovery and presentation checks
Source changes preserve the current playback position rather than the initial resume point.
Explicit pagination metadata keeps overlapping search/episode pages traversable; Next episode
can continue across an overlapping page. Support and Friends retries repeat the failed read
operation and preserve drafts. Missing saved sources fall back to a currently available TV source.
Initial avatars select a readable foreground on light or dark profile colors. Posters away
from the screen are let go and come back from the cache, keyed by URL/thumbnail size. Editor native rows keep readable text
under white focus; avatar shelves reserve space for focus effects.

External subtitle failures restore the previous embedded subtitle and disabled captions stop
their observer. HTML error pages cannot masquerade as subtitle files. Startup playback honors
background interruption and teardown, including asynchronous resume seek completion.

## Apple TV CI and distribution

`.github/workflows/tvos-ci.yml` runs separately from Android on `macos-26`.
It executes the Foundation checks and every remote-driven UI test, rejects skipped/missing
tests, builds an ad-hoc signed simulator Release and checks that DEBUG fixtures are absent.
Logs, `.xcresult` screenshots/results and the simulator `.app` ZIP are retained for 14 days.
The script creates and deletes its own Apple TV simulator; it does not erase your simulator.

The same pipeline works without GitHub, including while an account is suspended:

```sh
# Run from the repository root; Xcode, xcodegen and FFmpeg must be installed.
SOZO_TV_OUTPUT_DIR=/tmp/sozo-tvos-ci-new-run apple-tv/scripts/ci.sh
```

Use a new output directory for each run. A simulator ZIP is for macOS Simulator,
not an installable package for physical Apple TV.

`.github/workflows/tvos-release.yml` is manual (Actions, Apple TV Release, Run workflow).
A Linux preflight job first lists every missing secret by name, then the complete CI gate
runs, then the device archive is signed and exported as an App Store IPA. `upload_testflight`
defaults to false, so you choose which build ships. Leave `build_number` empty to use the
higher of the latest App Store Connect build and the latest `tvos-*` tag, + 1. If that
query fails, an upload stops; an archive-only run falls back to the run number. A manual
number is refused in preflight if it is already tagged or not above the latest App Store
Connect build of that version. Right after a successful upload the commit is tagged
`tvos-<version>-<build>` (never `v*`, which belongs to Android). The tag only means the
number is spent: it is pushed before processing, so it does not prove the build reached
TestFlight. Waiting for processing and
adding to an internal group run on Linux; Telegram reports the outcome when
`TELEGRAM_BOT_TOKEN`/`TELEGRAM_CHAT_IDS` are set. It never submits for App Review or
distributes to external testers. `xcode_version` pins Xcode (`26` = newest 26.x on the
runner, `26.1` = exactly that one); CI also fails if `xcodegen generate` changes committed files.

### First TestFlight upload

Create the `apple-tv` environment (Settings, Environments) and add these as its secrets:

| Step | Secret |
| --- | --- |
| Team ID from developer.apple.com, Membership | `APPLE_TV_TEAM_ID` |
| Apple Distribution certificate exported from Keychain as .p12 **with its private key**: `base64 -i dist.p12 \| pbcopy` | `APPLE_TV_CERTIFICATE_P12_BASE64` |
| Password chosen when exporting that .p12 | `APPLE_TV_CERTIFICATE_PASSWORD` |
| Identifier `com.saikou.sozotv`, then a **tvOS App Store** provisioning profile for it using that certificate: `base64 -i SozoTV.mobileprovision \| pbcopy` | `APPLE_TV_PROFILE_BASE64` |
| App Store Connect, Users and Access, Integrations: team API key with App Manager role; download the .p8 once: `base64 -i AuthKey_XXXX.p8 \| pbcopy` | `ASC_API_KEY_P8_BASE64` |
| Key ID shown next to that key | `ASC_API_KEY_ID` |
| Issuer ID shown above the key list | `ASC_API_ISSUER_ID` |

Then, in App Store Connect:

1. Create the app record (My Apps, +, New App, platform tvOS, bundle ID `com.saikou.sozotv`).
2. TestFlight, Internal Testing: create a group (e.g. `Team`) and add testers.
3. Run the workflow with `upload_testflight` on and `testflight_group` set to that group's exact name.

Telegram uses the existing repository secrets `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_IDS`;
without them the run only warns. The profile must authorize the supplied distribution
certificate. The pipeline rejects a wrong team, bundle, platform, expired profile and
development/ad-hoc/enterprise profiles. Signing runs in a temporary keychain, restores the
original search list and removes its private material/profile on exit. Do not put these
secrets in the repository.

On a dedicated local Mac, set the same environment variables plus `SOZO_TV_VERSION`,
optionally `SOZO_TV_BUILD_NUMBER` (default: App Store Connect + 1), `SOZO_TV_UPLOAD_TESTFLIGHT=true`,
`SOZO_TV_WAIT_PROCESSING=true` and `SOZO_TV_TESTFLIGHT_GROUP`, then run
`apple-tv/scripts/release.sh` **after** `apple-tv/scripts/ci.sh` passes. This is the
fallback when GitHub Actions is unavailable. Signed device archive/export/upload needs
those credentials; a successful simulator build does not prove distribution signing.

`PrivacyInfo.xcprivacy` declares the actual required-reason API uses: app-only defaults
and elapsed-time calculations. These declarations follow [Apple's required-reason API
documentation](https://developer.apple.com/documentation/bundleresources/describing-use-of-required-reason-api).
Complete the App Store privacy answers, privacy policy, screenshots and content-rights
information for the production backend before publishing. Device playback, older tvOS
fallbacks, every live provider, HDR/DRM and real remote behavior still need physical testing.

Oversized posters are rejected during streaming and their tasks are canceled, rather than
loading the entire response first. Valid poster disk caching remains enabled. Profile selection
resolves the latest profile record, preventing stale cards from bypassing a newly enabled PIN
or restoring adult permissions after a Kids change.
