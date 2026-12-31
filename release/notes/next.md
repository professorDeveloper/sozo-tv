<!-- Notes for the next version, whatever its number is. The release turns this file into
v<version>.md and moves release/images/next with it. See the post before you release:
python3 tools/release/release_post.py preview -->

<!-- banner
line1: More that plays,
line2: and your place kept.
chips: Android TV | Apple TV | LG webOS | Continue Watching
-->

<!-- telegram
tagline: More that plays, and your place kept.
- **Android TV stays open** when an extension fails, and Home opens sooner.
- **More sources on Android TV.** 114 of the 118 default extensions load now. It was 77.
- **Continue Watching is back,** and Watch Now starts the film at once.
- **Your account on LG.** Scan a code: history and My List match your phone.
- **Apple TV** goes on to the next episode, skips intros and finds subtitles.
- **VixSrc plays again** on Apple TV and LG, with more sources beside it.
- **Ten languages** on Android TV and Apple TV.
- **Dead links are replaced,** and errors say why.
-->

<p align="center">
  <b>Sozo TV v{version} plays more and remembers where you stopped.</b><br/>
  On Android TV the app stays open and most extensions load. On Apple TV and LG, VixSrc plays again.<br/>
  When something can't play, it tells you the real reason.
</p>

<p align="center">
  <a href="#-download"><img src="https://img.shields.io/badge/⬇_Download_v{version}-E8E8E8?style=for-the-badge&labelColor=111111" alt="Download" height="36"/></a>
  <a href="https://telegram.me/sozoapp"><img src="https://img.shields.io/badge/Telegram-Sozo_channel-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white&labelColor=111111" alt="Telegram" height="36"/></a>
  <a href="https://discord.gg/n22URhYvMR"><img src="https://img.shields.io/badge/Discord-Join_the_server-5865F2?style=for-the-badge&logo=discord&logoColor=white&labelColor=111111" alt="Discord" height="36"/></a>
  <a href="https://github.com/professorDeveloper/sozo-tv"><img src="https://img.shields.io/github/stars/professorDeveloper/sozo-tv?style=for-the-badge&logo=github&label=Star&color=FFB27A&labelColor=111111" alt="Star Sozo TV" height="36"/></a>
</p>

---

## ✨ In short

<!-- summary -->

---

## 📺 Android TV

| | |
|---|---|
| 🧱 **The app stays open** | An extension that failed in the background could close the whole app. In our test, a fresh install of v1.0.4 closed itself within the first minute in 3 of 5 runs. This version didn't in 2 of 2. |
| 🧩 **Most extensions load** | 114 of the 118 default extensions load now, 77 before. That gives 146 sources instead of 92. The first installation goes on where it stopped instead of starting over. Loading is not the same as playing: some sources are down or refuse some countries. |
| ⏯️ **Continue Watching** | Films and series never appeared on Home, even with a full history. They do now, with one card per title, at the right episode. The place is the same on your phone and on your TV. |
| ▶️ **Watch Now** | It starts the film at once, without a page that held one card. The title page opens with Watch Now selected instead of Back. |
| 💬 **Subtitles** | Online search, translation, timing and style are one press away in the player. Remakes get their own: The Lion King of 2019 used to get the subtitles of 1994, which end 24 minutes early. |
| 🔁 **Dead links** | The player recovers by itself and tries the other links. |
| 🗣️ **Errors say why** | The title isn't on this source, the site is down, or the link died. Before, everything was "check your connection". |
| ⚡ **Faster** | On a TV that has seen many titles, Home was ready in 12 seconds instead of 28 in our test on a slowed-down emulator. Long series open sooner, and the app takes less memory after start. |

<p align="center"><img src="../images/next/android-continue.jpg" alt="Home before and after, with the same watch history" width="95%"/></p>

<p align="center"><img src="../images/next/android-film.jpg" alt="Before: a page with one card. After: Watch Now starts the film" width="95%"/></p>

<p align="center"><img src="../images/next/android-subtitles.jpg" alt="Subtitles, timing, style and online search in one dialog" width="60%"/></p>

- **My List** has the same statuses as the phone app. What you save offline reaches your account later.
- **Seasons** are told apart in the episode list.
- **Coming back** from a title puts you on the card you opened.
- **Your language:** the texts that were still in English are translated, Watch Party and the reasons a source gives included.
- **Folders** made on the phone show in My List once the server update is live.
- **The update page** can be read from the sofa, and scrolls with the remote.

<p align="center"><img src="../images/next/android-update.jpg" alt="The update page before and after, on a TV set to Uzbek" width="95%"/></p>

---

## 🍎 Apple TV

<p align="center"><img src="../images/next/apple-vixsrc.jpg" alt="Before: Breaking Bad does not open. After: it plays from where it was left" width="95%"/></p>

- **VixSrc plays again.** The site blocks our server, so the Apple TV now asks it directly.
- **Sources that only worked on phones** can be browsed, searched and played: KissKH, KKPhim, Rutube, AniDUB, ARTE, Kanal D, Show TV and others.
- **Sources that can't play on Apple TV** are listed separately, with the reason.
- **When a link doesn't play,** the player tries up to five more by itself, at the same position. You see an error only after that.
- **Playing a title again** goes on from where you stopped.
- **The next episode starts by itself** after a countdown you can cancel or turn off for a profile.
- **Skip intro and credits** where the source gives the times.
- **Subtitles** can be searched from the player, with an AI translation when nobody has shared your language.
- **Four lists** on the title page: Watching, Watch later, Watched, Dropped.
- **Ten languages,** Uzbek included.

<p align="center"><img src="../images/next/apple-next.jpg" alt="The last seconds of an episode: nothing before, a countdown to the next one after" width="95%"/></p>

---

## 🟣 LG webOS

- **Your Sozo account.** Scan a code or type eight letters on the phone, then pick a profile. Continue Watching and My List are the same on the phone and the TV.
- **Skip** intro, recap and credits where the source gives the times.
- **Subtitles online,** and the next episode keeps the language.

<p align="center"><img src="../images/next/lg-account.jpg" alt="Signing in with a code, and choosing a profile" width="95%"/></p>

<p align="center"><img src="../images/next/lg-sources.jpg" alt="The list of sources: 15 before, 26 after" width="95%"/></p>

- **VixSrc plays again,** and so does Super Cartoons.
- **Eleven more sources:** RUTUBE, Mults.info, Dream Cast, AniMaunt, AniDUB, AnimeIndo, Kanal D, Show TV and ARTE in French, German and Spanish.
- **Older TVs** with webOS 4, 5 and 6 should be able to open most of these too.
- **A source that fails says why,** in English, Uzbek or Russian. A film without a video says so.
- **Leaving a slow source** no longer holds up the next screen.

---

## 🔬 What we have not tested

We tried this version on an Android emulator, in an Apple TV simulator and in a desktop browser, **not on a real TV**. Please tell us if something here doesn't work on yours.

- VixSrc doesn't have every title.
- On Android TV, a source that shows a Cloudflare check may not work.
- Signing in on LG and searching subtitles on Apple TV were tried with a test server only.

---

## ⬇ Download

<!-- downloads -->

<!-- install -->

---

## 💬 Join the community

- 📣 **Telegram**: [@sozoapp](https://telegram.me/sozoapp) for new versions and announcements first.
- 🎧 **Discord**: [discord.gg/n22URhYvMR](https://discord.gg/n22URhYvMR) to suggest ideas and report bugs.
- 🛟 **In the Sozo phone app**: Profile → **Help & Support**.
- 🐛 **On GitHub**: [open an issue](https://github.com/professorDeveloper/sozo-tv/issues).
- 📱 **Sozo for phones and computers**: [latest version](https://github.com/professorDeveloper/sozo/releases/latest).

<details>
<summary>🇺🇿 <b>O'zbekcha qisqacha</b></summary>

**Sozo TV v{version}: ko'proq manba ishlaydi, to'xtagan joyingiz saqlanadi.**

- 📺 **Android TV.** Ilova endi o'z-o'zidan yopilib qolmaydi. Standart 118 ta kengaytmadan 114 tasi yuklanadi (avval 77 ta edi). *Ko'rishni davom ettirish* qatorida filmlar va seriallar ham chiqadi, film esa birdan boshlanadi. Ko'p kino ko'rilgan TV'da bosh sahifa tezroq ochiladi.
- 💬 **Subtitrlar.** Qidirish, tarjima, vaqti va ko'rinishi bitta oynada.
- 🍎 **Apple TV.** VixSrc yana ishlaydi, faqat telefonda ochiladigan manbalar ham qo'shildi. Havola ishlamasa, pleer boshqasini o'zi topadi. Keyingi qism o'zi boshlanadi, subtitrni pleerdan qidirsa bo'ladi, ilova o'zbekcha.
- 🟣 **LG webOS.** Hisobingizga kod bilan kirasiz, tarix va ro'yxat telefondagi bilan bir xil bo'ladi. VixSrc yana ishlaydi, yana 11 ta manba qo'shildi.
- 🗣️ **Xatolar.** Endi sababi yoziladi: manba ishlamayapti, film unda yo'q yoki havola eskirgan.
- 🔬 Bu versiyani haqiqiy televizorda hali sinamadik. Ishlamagan joyini yozib yuboring.

Yangiliklar: [@sozoapp](https://telegram.me/sozoapp) · Fikr va xatolar: [Discord](https://discord.gg/n22URhYvMR)
</details>

<sub>Full list of changes: <a href="https://github.com/professorDeveloper/sozo-tv/compare/{previous}...{tag}">{previous}...{tag}</a></sub>
