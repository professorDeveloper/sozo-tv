#!/usr/bin/env python3
"""Builds the Sozo TV release page from release/notes/v<version>.md, or from
next.md while no release has claimed it (see release_post.py).

A copy of the phone app's tool/compose_release_notes.py (sozo repository),
adapted to the TV apps (Android TV APK, Apple TV IPA, LG webOS IPK) and the
TV repository's paths.

Images may be written relative to the notes file. They become links to the
exact commit being released, so they work in a draft before anything reaches
the default branch. An image that is not in the repository is removed and
reported, so a release never shows a broken picture.

{version}, {tag} and {previous} are filled in. <!-- summary --> becomes the
short list the Telegram post and the in-app updater show, <!-- downloads --> a
table of the files actually attached, and <!-- install --> how to get each of
them onto its TV.

The version's banner (tools/release/release_banner.py) goes on top when the
notes do not already show one.

With --auto, a version that has no notes still gets a full page in the same
layout, built from the titles of what was merged since the last release.

Notes without <!-- summary --> keep the hidden telegram block on the page: the
post is built from the page when the release is published.

Exit codes: 0 written, 3 no notes for this version and no --auto.
"""
import argparse
import html
import posixpath
import re
import sys
from pathlib import Path

from release_banner import banner_text, kind_of, platform_list, tagline_of
from release_post import (BLOCK, areas, block, changes, fill, find_notes, ordered, read_log,
                          summary, words)


IMAGE_BLOCK = re.compile(r'<p[^>]*>\s*(<img\b[^>]*>)\s*</p>\n?', re.I)
HTML_IMG = re.compile(r'<img\b[^>]*?\bsrc="([^"]+)"[^>]*>', re.I)
MD_IMG = re.compile(r'!\[[^\]]*\]\(([^)\s]+)\)')


def is_relative(src):
    return not re.match(r'^(?:[a-z][a-z0-9+.-]*:|//|#|/)', src, re.I)


def rewrite_images(text, notes_path, repo_root, repo, sha, warn):
    base = f"https://raw.githubusercontent.com/{repo}/{sha}/"
    notes_dir = notes_path.parent.relative_to(repo_root).as_posix()

    def target(src):
        path = posixpath.normpath(posixpath.join(notes_dir, src))
        if path.startswith("../") or not (repo_root / path).is_file():
            warn(f"image not found, removed: {src}")
            return None
        return base + path

    def block(match):
        src = HTML_IMG.search(match.group(1))
        if src and is_relative(src.group(1)) and target(src.group(1)) is None:
            return ""
        return match.group(0)

    def html(match):
        src = match.group(1)
        if not is_relative(src):
            return match.group(0)
        url = target(src)
        return match.group(0).replace(src, url, 1) if url else ""

    def markdown(match):
        src = match.group(1)
        if not is_relative(src):
            return match.group(0)
        url = target(src)
        return match.group(0).replace(src, url, 1) if url else ""

    text = IMAGE_BLOCK.sub(block, text)
    # A missing image in a block was already removed and warned about once.
    return MD_IMG.sub(markdown, HTML_IMG.sub(html, text))


# (file extension, device column, platform key), in the order of the table.
KINDS = [
    (".apk", "📺 Android TV, Google TV, Shield, TV boxes", "androidtv"),
    (".ipa", "🍎 Apple TV (tvOS 17+), unsigned: sideload it", "appletv"),
    (".ipk", "🟣 LG TV, webOS 4 and newer (Developer Mode)", "webos"),
]


def downloads_table(assets, repo, tag, version):
    names = sorted(p.name for p in assets.iterdir()) if assets.is_dir() else []
    rows = []
    for ext, device, _ in KINDS:
        for name in names:
            if name.startswith(f"sozo-tv-{version}-") and name.endswith(ext):
                url = f"https://github.com/{repo}/releases/download/{tag}/{name}"
                rows.append(f"| {device} | [`{name}`]({url}) |")
    if not rows:
        return "The files are attached to this release."
    lines = ["| Device | File |", "|---|---|", *rows]
    sums = "SHA256SUMS"
    if sums in names:
        url = f"https://github.com/{repo}/releases/download/{tag}/{sums}"
        lines += ["", f"🔐 To check a download, compare it with [`{sums}`]({url})."]
    return "\n".join(lines)


SITE = "https://github.com/professorDeveloper/sozo-tv"
BANNER_BLOCK = re.compile(r"<!--\s*banner\b.*?-->\n*", re.S)

AREA_ICONS = {"player": "▶️", "desktop player": "🖥️", "desktop": "🖥️", "sources": "🧩",
              "source": "🧩", "downloads": "⬇️", "download": "⬇️", "novels": "📚",
              "manga": "📖", "tv": "📺", "ios": "📱", "android": "🤖", "settings": "⚙️",
              "search": "🔎", "home": "🏠", "profiles": "👨‍👩‍👧", "subtitles": "💬",
              "languages": "🌍", "highlights": "⭐", "android tv": "📺", "apple tv": "🍎",
              "lg webos": "🟣"}


def icon(area):
    return AREA_ICONS.get(area.lower(), "✨")


def add_banner(text, version, repo, sha, repo_root):
    path = f"release/banners/v{version}.svg"
    text = BANNER_BLOCK.sub("", text)
    if path in text or not (repo_root / path).is_file():
        return text
    url = f"https://raw.githubusercontent.com/{repo}/{sha}/{path}"
    return (f'<p align="center">\n  <img src="{url}" alt="Sozo TV v{version}" width="100%" />\n'
            f"</p>\n\n{text}")


def compose(version, sha, repo, tag, assets, repo_root, warn, previous="", items=(), intro=""):
    notes = find_notes(repo_root, version)
    if not notes:
        return None
    raw = notes.read_text(encoding="utf-8")
    tagline, lines = words(version, fill(raw, version), items, intro, tagline_of(version, raw))
    text = fill(raw, version, tag, previous)
    text = rewrite_images(text, notes, repo_root, repo, sha, warn)
    text = BLOCK.sub("", BANNER_BLOCK.sub("", text)).strip() + "\n"
    if "<!-- summary -->" in text:
        text = text.replace("<!-- summary -->", summary(tagline, lines), 1)
    else:
        intro = f"{intro.strip()}\n\n" if intro.strip() else ""
        text = f"{intro}{text}\n{block(tagline, lines)}\n"
    text = add_banner(text, version, repo, sha, repo_root)
    text = text.replace("<!-- install -->", "\n".join(install(shipped(assets, version), version)).strip())
    return text.replace("<!-- downloads -->", downloads_table(assets, repo, tag, version))


INSTALL = {
    "androidtv": [
        "<details>",
        "<summary>📺 How to install it on an Android TV</summary>",
        "",
        "- **Updating:** if Sozo TV is already installed, it offers this version itself.",
        "- **With Downloader:** install *Downloader* from the TV's app store, allow it to install",
        "  apps, and open the APK link above in it.",
        "- **With a USB stick:** copy the APK onto it and open it with the TV's file manager.",
        "",
        "If the TV says the app is not installed, an older Sozo TV signed with a different key",
        "is on it: uninstall that one first.",
        "</details>",
    ],
    "appletv": [
        "<details>",
        "<summary>🍎 How to install it on an Apple TV</summary>",
        "",
        "Sozo is not on the App Store, and this IPA is not signed. A sideloading tool signs it",
        "with your own Apple ID while it installs:",
        "",
        "- **Sideloadly** (Windows/macOS): pair the Apple TV over Wi-Fi, drop the IPA in, sign in",
        "  with your Apple ID and press Start.",
        "- **Xcode** (macOS): Window → Devices and Simulators, pair the Apple TV, then install the",
        "  IPA after signing it with your team.",
        "",
        "With a free Apple ID the app stops opening after 7 days and has to be installed again;",
        "a paid developer account makes that a year.",
        "</details>",
    ],
    "webos": [
        "<details>",
        "<summary>🟣 How to install it on an LG TV (webOS)</summary>",
        "",
        "1. On the TV, install **Developer Mode** from the LG Content Store, sign in with a free",
        "   LG Developer account, turn on **Dev Mode Status** and let the TV restart.",
        "2. In Developer Mode, turn on **Key Server**.",
        "3. On a computer with Node.js on the same network:",
        "",
        "   ```sh",
        "   npx @webos-tools/cli ares-setup-device   # name tv, the TV's IP, port 9922, user prisoner",
        "   npx @webos-tools/cli ares-novacom --device tv --getkey",
        "   npx @webos-tools/cli ares-install --device tv sozo-tv-<version>-webos.ipk",
        "   ```",
        "",
        "Developer Mode runs out unless **EXTEND** is pressed in time; the app is removed with it.",
        "On a rooted TV, install the IPK with Homebrew Channel or webOS Dev Manager instead.",
        "</details>",
    ],
}


def install(platforms, version):
    return [line for key in platforms for line in
            [l.replace("<version>", version) for l in INSTALL[key]] + [""]]


def shipped(assets, version):
    """Platform keys whose file is among the assets, in table order."""
    names = [p.name for p in assets.iterdir()] if assets.is_dir() else []
    return [key for ext, _, key in KINDS
            if any(n.startswith(f"sozo-tv-{version}-") and n.endswith(ext) for n in names)]


def generate(version, sha, repo, tag, previous, assets, repo_root, items, intro="", platforms=None):
    """A page in the layout of the phone app's v3.2.0 notes, for a version nobody wrote up."""
    platforms = platforms or shipped(assets, version) or ["androidtv"]
    t = banner_text(version, "", areas(items), platforms=platforms)
    patch = kind_of(version) == "PATCH RELEASE"
    lines = [
        '<p align="center">',
        f"  <b>Sozo TV v{version} is a {'patch' if patch else 'new'} release.</b><br/>",
        f"  {html.escape(t['line1'])} {html.escape(t['line2'])}",
        "</p>",
        "",
        '<p align="center">',
        f'  <a href="#-download"><img src="https://img.shields.io/badge/⬇_Download_v{version}-E8E8E8?style=for-the-badge&labelColor=111111" alt="Download" height="36"/></a>',
        '  <a href="https://telegram.me/sozoapp"><img src="https://img.shields.io/badge/Telegram-Sozo_channel-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white&labelColor=111111" alt="Telegram" height="36"/></a>',
        '  <a href="https://discord.gg/n22URhYvMR"><img src="https://img.shields.io/badge/Discord-Join_the_server-5865F2?style=for-the-badge&logo=discord&logoColor=white&labelColor=111111" alt="Discord" height="36"/></a>',
        f'  <a href="{SITE}"><img src="https://img.shields.io/github/stars/professorDeveloper/sozo-tv?style=for-the-badge&logo=github&label=Star&color=FFB27A&labelColor=111111" alt="Star Sozo TV" height="36"/></a>',
        "</p>",
        "",
    ]
    if intro.strip():
        lines += [intro.strip(), ""]
    lines += ["---", "", "## ✨ What's new", ""]
    if items:
        for area, group in ordered(items):
            lines += [f"### {icon(area)} {area}", ""]
            for _, text, pr in group:
                link = f" ([#{pr}](https://github.com/{repo}/pull/{pr}))" if pr else ""
                lines.append(f"- {text}{link}")
            lines.append("")
    else:
        lines += ["Fixes and smaller improvements.", ""]
    lines += [
        "---", "", "## ⬇ Download", "",
        downloads_table(assets, repo, tag, version), "",
    ]
    lines += install(platforms, version)
    lines += [
        "---", "", "## 💬 Join the community", "",
        f"- 📣 **Telegram**: [@sozoapp](https://telegram.me/sozoapp) for new versions and announcements first.",
        "- 🎧 **Discord**: [discord.gg/n22URhYvMR](https://discord.gg/n22URhYvMR) to suggest ideas and report bugs.",
        "- 🛟 **In the Sozo phone app**: Profile → **Help & Support**.",
        f"- 🐛 **On GitHub**: [a source isn't working]({SITE}/issues/new?template=source_not_working.yml) · [bug report]({SITE}/issues/new?template=bug_report.yml) · [feature request]({SITE}/issues/new?template=feature_request.yml)",
        f"- ⭐ **If Sozo is useful to you, [star the repo]({SITE})**.",
        "",
    ]
    if previous:
        lines.append(f'<sub>Full list of changes: <a href="https://github.com/{repo}/compare/{previous}...{tag}">'
                     f"{previous}...{tag}</a></sub>")
    lines += ["", block(*words(version, "", items, intro, tagline_of(version, "")))]
    return add_banner("\n".join(lines) + "\n", version, repo, sha, repo_root)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--version", required=True)
    for name in ("sha", "repo", "tag", "assets", "previous", "log"):
        parser.add_argument(f"--{name}", default="")
    parser.add_argument("--out", required=True)
    parser.add_argument("--intro", default="", help="text from the release form: the tagline, in place of the written one")
    parser.add_argument("--auto", action="store_true", help="generate a page when there are no notes")
    parser.add_argument("--root", default=".")
    parser.add_argument("--platforms", default="", help="androidtv,appletv,webos (default: from --assets)")
    args = parser.parse_args()
    root = Path(args.root).resolve()
    items = changes(read_log(args.log))

    warn = lambda message: print(f"::warning::{message}")
    body = compose(args.version, args.sha, args.repo, args.tag, Path(args.assets), root, warn,
                   args.previous, items, args.intro)
    if body is None and args.auto:
        body = generate(args.version, args.sha, args.repo, args.tag, args.previous,
                        Path(args.assets), root, items, args.intro,
                        platform_list(args.platforms) if args.platforms else None)
    if body is None:
        print(f"No notes for {args.version}")
        return 3
    Path(args.out).write_text(body, encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
