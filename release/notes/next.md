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
- **Android TV stays open.** An extension that fails in the background no longer closes the app.
- **More sources on Android TV.** 114 of the 118 default extensions load now. It was 77.
- **Continue Watching is back** for films and series, at the right episode.
- **Watch Now starts the film,** with no extra page in between.
- **VixSrc plays again** on Apple TV and LG, with more sources beside it.
- **Dead links are replaced.** On Android TV and Apple TV the player tries the others and keeps your place.
- **Errors say why:** the source is down, the title isn't there, or the link died.
- **Subtitles in one place** on Android TV: search, translation, timing and style.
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
| 💬 **Subtitles** | Online search, translation, timing and style are one press away in the player. |
| 🔁 **Dead links** | The player recovers by itself and tries the other links. |
| 🗣️ **Errors say why** | The title isn't on this source, the site is down, or the link died. Before, everything was "check your connection". |

<p align="center"><img src="../images/next/android-continue.jpg" alt="Home before and after, with the same watch history" width="95%"/></p>

<p align="center"><img src="../images/next/android-film.jpg" alt="Before: a page with one card. After: Watch Now starts the film" width="95%"/></p>

<p align="center"><img src="../images/next/android-subtitles.jpg" alt="Subtitles, timing, style and online search in one dialog" width="60%"/></p>

- **My List** has the same statuses as the phone app. What you save offline reaches your account later.
- **Seasons** are told apart in the episode list.
- **Coming back** from a title puts you on the card you opened.
- **Your language:** 46 texts that were still in English are translated.

---

## 🍎 Apple TV

<p align="center"><img src="../images/next/apple-vixsrc.jpg" alt="Before: Breaking Bad does not open. After: it plays from where it was left" width="95%"/></p>

- **VixSrc plays again.** The site blocks our server, so the Apple TV now asks it directly.
- **Sources that only worked on phones** can be browsed, searched and played: KissKH, KKPhim, Rutube, AniDUB, ARTE, Kanal D, Show TV and others.
- **Sources that can't play on Apple TV** are listed separately, with the reason.
- **When a link doesn't play,** the player tries up to five more by itself, at the same position. You see an error only after that.
- **Playing a title again** goes on from where you stopped.

---

## 🟣 LG webOS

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
- On Android TV, a source that shows a Cloudflare check may not work, and the Watch Party page is still in English.
- On Apple TV, online subtitle search, subtitle translation and skip intro are still missing.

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

- 📺 **Android TV.** Ilova endi o'z-o'zidan yopilib qolmaydi. Standart 118 ta kengaytmadan 114 tasi yuklanadi (avval 77 ta edi). *Ko'rishni davom ettirish* qatorida filmlar va seriallar ham chiqadi, film esa birdan boshlanadi.
- 💬 **Subtitrlar.** Qidirish, tarjima, vaqti va ko'rinishi bitta oynada.
- 🍎 **Apple TV.** VixSrc yana ishlaydi, faqat telefonda ochiladigan manbalar ham qo'shildi. Havola ishlamasa, pleer boshqasini o'zi topadi.
- 🟣 **LG webOS.** VixSrc yana ishlaydi, yana 11 ta manba qo'shildi.
- 🗣️ **Xatolar.** Endi sababi yoziladi: manba ishlamayapti, film unda yo'q yoki havola eskirgan.
- 🔬 Bu versiyani haqiqiy televizorda hali sinamadik. Ishlamagan joyini yozib yuboring.

Yangiliklar: [@sozoapp](https://telegram.me/sozoapp) · Fikr va xatolar: [Discord](https://discord.gg/n22URhYvMR)
</details>

<sub>Full list of changes: <a href="https://github.com/professorDeveloper/sozo-tv/compare/{previous}...{tag}">{previous}...{tag}</a></sub>
