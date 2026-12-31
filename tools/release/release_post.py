#!/usr/bin/env python3
"""The words of a release, written once and used everywhere.

They live in a hidden block of the notes:

    <!-- telegram
    tagline: Fixes for what you reported.
    - **Corner player.** Keep watching while you browse.
    -->

Without a block they are the bold titles of the notes, and without notes the
titles of what was merged. The same lines become the Telegram post, the short
list on the GitHub page (where the notes say <!-- summary -->) and the text of
the in-app updater. The post is built from the page, so changing that list
while the release is a draft changes the post.

    log      what was merged since the last published release
    claim    next.md becomes the notes of the version being released
    at       the notes and pictures of a release that is out, for posting it later
    updater  the text for the in-app updater
    build    the post of a release, from `gh release view --json ...`
    preview  the post of the next release, offline

Same file in sozo and sozo-tv; release_app.py holds what differs.
"""
import argparse
import fnmatch
import html
import json
import os
import re
import shutil
import subprocess
import sys
from html.parser import HTMLParser
from pathlib import Path

import release_app as app

CAPTION_LIMIT = 1024    # Telegram: visible characters under a picture
UPDATER_LIMIT = 2000    # sozo-backend: AppVersion.releaseNotes
MOST_LINES = 8
LINE_LIMIT = 200
DISCORD = "https://discord.gg/n22URhYvMR"


# ------------------------------------------------------- what was merged ----

LOG_FORMAT = "%x1e%s%x1f%b%x1f"
MERGE = re.compile(r"^Merge pull request #(\d+) from \S+")

# Titles read "Area: what changed (#12)". These areas are about the repository,
# not the app.
INTERNAL = {"release", "ci", "chore", "docs", "doc", "issue forms", "build", "test",
            "tests", "deps", "workflow", "readme", "merge", "refactor"}
INTERNAL_TITLE = re.compile(
    r"(?i)^(?:merge|revert|bump)\b|\btests\b|\b(?:ci|github actions|workflow|linter|refactor|app store)\b")
REPO_FILE = re.compile(
    r"^(?:\.github|docs?|tools?|release)/"
    r"|(?:^|/)(?:test|tests|Tests|androidTest|integration_test|scripts)/"
    r"|(?:^|/)(?:CMakeLists\.txt|LICENSE|\.[^/]+|[^/]+\.md)$")
TITLE = re.compile(r"^(?P<area>[^:]{1,30}):\s*(?P<text>.+?)(?:\s*\(#(?P<pr>\d+)\))?$")


def parse_log(text):
    """[(title, files)], newest first; files is None when the log does not name them.

    GitHub's merge commits are called "Merge pull request #12 from ..." and keep
    the title of the pull request as the first line of the body.
    """
    if "\x1e" not in text:
        return [(line.strip(), None) for line in text.splitlines() if line.strip()]
    out = []
    for record in text.split("\x1e")[1:]:
        title, body, files = (record.split("\x1f") + ["", ""])[:3]
        merge = MERGE.match(title)
        if merge:
            first = next((l.strip() for l in body.splitlines() if l.strip()), "")
            title = f"{first} (#{merge.group(1)})" if first else ""
        if title.strip():
            out.append((title.strip(), [f for f in files.splitlines() if f]))
    return out


def read_log(path):
    return parse_log(Path(path).read_text(encoding="utf-8")) if path else []


def changes(log):
    """[(area, text, pr)], oldest first, only what somebody using the app can notice."""
    out = []
    for entry in reversed(log):
        title, files = entry if isinstance(entry, tuple) else (entry, None)
        # No files: a merge that brought nothing the branch did not have already.
        if files is not None and all(REPO_FILE.search(f) for f in files):
            continue
        m = TITLE.match(title)
        if m:
            area, text, pr = m.group("area").strip(), m.group("text"), m.group("pr")
        else:
            pr_m = re.search(r"\s*\(#(\d+)\)$", title)
            area, text, pr = "", title[:pr_m.start()] if pr_m else title, pr_m and pr_m.group(1)
        if area.lower() in INTERNAL or INTERNAL_TITLE.search(title):
            continue
        if re.match(r"(?i)^sozo(?: tv)?\s+v?\d", area):
            area = "Highlights"
        area, text = area or "Improvements", text[:1].upper() + text[1:]
        # Work pushed in several commits under one subject is one change.
        if not any(item[:2] == (area, text) for item in out):
            out.append((area, text, pr))
    return out


def ordered(items):
    """Grouped by area: Highlights first, then in order of appearance, Improvements last."""
    order = list(dict.fromkeys(a for a, _, _ in items))
    order.sort(key=lambda a: 0 if a == "Highlights" else 2 if a == "Improvements" else 1)
    return [(area, [i for i in items if i[0] == area]) for area in order]


def areas(items):
    return [a for a, _ in ordered(items) if a not in ("Highlights", "Improvements")]


def git(root, *args):
    done = subprocess.run(["git", *args], cwd=root, capture_output=True, text=True)
    return done.stdout if done.returncode == 0 else ""


def published_tags():
    """Published releases, newest first. Empty outside a workflow: nothing local asks the network."""
    if not os.environ.get("GH_TOKEN"):
        return []
    done = subprocess.run(["gh", "release", "list", "--exclude-drafts", "--exclude-pre-releases",
                           "--limit", "30", "--json", "tagName", "--jq", ".[].tagName"],
                          capture_output=True, text=True)
    return done.stdout.split() if done.returncode == 0 else []


def previous_release(root, sha, tag, published=()):
    """The release before `tag`. A tag alone is not one: a run that failed leaves it behind."""
    for name in published:
        if name != tag and subprocess.run(["git", "merge-base", "--is-ancestor", name, sha],
                                          cwd=root, capture_output=True).returncode == 0:
            return name
    args = ["--exclude", tag] if tag else []
    return git(root, "describe", "--tags", "--abbrev=0", *args, sha).strip()


def merged_since(root, previous, sha):
    span = f"{previous}..{sha}" if previous else sha
    return git(root, "log", span, "--first-parent", "-m", "--name-only", f"--format={LOG_FORMAT}")


# ----------------------------------------------------------------- notes ----

NEXT = "next"
# How next.md works, said at its top; of no use in the notes of a release.
HOWTO = re.compile(r"\A<!-- Notes for the next version.*?-->\s*", re.S)


def notes_path(root, version):
    return Path(root) / app.NOTES / f"v{version}.md"


def find_notes(root, version):
    """The notes of this version, or next.md while no release has claimed it. None without either."""
    for path in (notes_path(root, version), Path(root) / app.NOTES / f"{NEXT}.md"):
        if path.is_file():
            return path
    return None


def read_notes(root, version):
    path = find_notes(root, version)
    return fill(path.read_text(encoding="utf-8"), version) if path else ""


def fill(text, version, tag="", previous=""):
    """next.md is written before anybody knows the number: {version}, {tag}, {previous}."""
    text = HOWTO.sub("", text)
    if not previous:
        text = "\n".join(l for l in text.split("\n") if "{previous}" not in l)
    for key, value in (("version", version), ("tag", tag or f"v{version}"), ("previous", previous)):
        text = text.replace("{%s}" % key, value)
    return text


def number(version):
    return tuple(int(n) for n in re.findall(r"\d+", version))


def version_of(tag):
    m = re.match(r"v?(\d+(?:\.\d+)*)", tag or "")
    return m.group(1) if m else ""


def claim(root, version, previous=""):
    """Gives the version its notes file and says where it came from.

    A hand-written v<version>.md wins. Then next.md, with its pictures. Then the
    notes of a version after `previous` that was cut but never published.
    """
    root, target = Path(root), notes_path(root, version)
    waiting = root / app.NOTES / f"{NEXT}.md"
    if target.is_file():
        return f"kept {target.name}" + (f"; {waiting.name} stays for a later version" if waiting.is_file() else "")
    if waiting.is_file():
        text = HOWTO.sub("", waiting.read_text(encoding="utf-8"))
        pictures = root / app.PICTURES / NEXT
        if pictures.is_dir():
            home = root / app.PICTURES / f"v{version}"
            home.mkdir(parents=True, exist_ok=True)
            for picture in sorted(pictures.iterdir()):
                picture.rename(home / picture.name)
            pictures.rmdir()
            text = text.replace(f"{Path(app.PICTURES).name}/{NEXT}/", f"{home.parent.name}/{home.name}/")
        target.write_text(text, encoding="utf-8")
        waiting.unlink()
        return f"{waiting.name} is now {target.name}"
    if previous:
        unpublished = [p for p in target.parent.glob("v*.md")
                       if number(version_of(previous)) < number(p.stem) < number(version)]
        if unpublished:
            last = max(unpublished, key=lambda p: number(p.stem))
            last.rename(target)
            return f"{last.name} was never published; it is now {target.name}"
    return f"no notes for {version}: the merged changes are listed instead"


def take_from(root, tag):
    """Notes, pictures and banners as `tag` has them. A next.md it lacks is about a later version."""
    root = Path(root)
    (root / app.NOTES / f"{NEXT}.md").unlink(missing_ok=True)
    shutil.rmtree(root / app.PICTURES / NEXT, ignore_errors=True)
    for folder in (app.NOTES, app.PICTURES, app.BANNER.split("/v{version}")[0]):
        git(root, "checkout", tag, "--", folder)


# ----------------------------------------------------------------- words ----

BLOCK = re.compile(r"<!--\s*telegram\s*\n(.*?)-->", re.S)
ON_PAGE = re.compile(r"<!--\s*summary\s*-->(.*?)<!--\s*/summary\s*-->", re.S)
HEADLINE = re.compile(r"^\s*(?:\|\s*|[-*]\s+)(?:[^\w\s*|]+\s*)?\*\*(.+?)\*\*(:?)")
NOT_NEWS = re.compile(r"(?i)\bdownload\s*$|community")
GENERIC = "Fixes and small improvements."


def block_words(notes_text):
    """(tagline, lines) of the short list on a page, else of the hidden block; ("", []) without either."""
    m = ON_PAGE.search(notes_text or "") or BLOCK.search(notes_text or "")
    tagline, lines = "", []
    for line in m.group(1).splitlines() if m else []:
        line = line.strip()
        shown = re.fullmatch(r"\*(?!\*)(.+)(?<!\*)\*", line)
        if line.lower().startswith("tagline:"):
            tagline = line.split(":", 1)[1].strip()
        elif bullet := re.match(r"[-*+•]\s+(.+)", line):
            lines.append(bullet.group(1))
        elif shown and not lines:
            tagline = shown.group(1).strip()
    return tagline, lines


def headlines(notes_text, most=7):
    """The bold titles of the notes' rows and bullets: one per section in turn.

    A bold label such as `**Windows:**` names a platform, not a change, and the
    download and community sections are not news; both are left out.
    """
    sections, skip = [[]], False
    for line in (notes_text or "").splitlines():
        if line.startswith("## "):
            sections.append([])
            skip = bool(NOT_NEWS.search(line))
            continue
        m = HEADLINE.match(line)
        if m and not skip and not m.group(2) and not m.group(1).rstrip().endswith(":"):
            title = m.group(1).strip().rstrip(".")
            if title and all(title not in s for s in sections):
                sections[-1].append(title)
    out = []
    for i in range(max(len(s) for s in sections)):
        out += [s[i] for s in sections if i < len(s)]
    return out[:most]


def plain(markdown):
    text = re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", r"\1", markdown)
    text = re.sub(r"\*\*(.+?)\*\*", r"\1", text)
    text = re.sub(r"(?<![*\w])\*(?!\s)(.+?)(?<!\s)\*(?![*\w])", r"\1", text)
    return re.sub(r"`([^`]+)`", r"\1", text)


def units(text):
    """Length as Telegram and JavaScript count it."""
    return len(text.encode("utf-16-le")) // 2


def shorten(line, limit):
    """At most `limit` visible characters: whole sentences if one ends in time,
    else whole clauses, else whole words. Never dots in place of the rest."""
    line = re.sub(r"\s+", " ", line).strip()
    line = re.sub(r"\s*(?:…|\.{2,})$", "", line)
    if units(plain(line)) <= limit:
        return line
    for end in (r"[.!?](?:\*\*)?(?=\s)", r"(?=[,;:]\s|\s[–—(])", r"(?=\s)"):
        for m in reversed(list(re.finditer(end, line))):
            head = line[:m.end()]
            if head.count("**") % 2 or head.count("[") != head.count("](") or head.count("`") % 2:
                continue
            if plain(head).strip() and units(plain(head)) <= limit:
                return head.strip()
    return plain(line)[:limit].strip()


def words(version, notes_text, items, intro="", fallback=""):
    """(tagline, lines) exactly as every place shows them.

    `intro` is what was typed into the release form; it is the tagline then.
    """
    tagline, lines = block_words(notes_text)
    tagline = shorten(intro, LINE_LIMIT) or tagline or fallback
    if not lines:
        lines = [f"**{t}**" for t in headlines(notes_text)]
    if not lines:
        lines = [text if area in ("Improvements", "Highlights") else f"**{area}.** {text}"
                 for area, group in ordered(items) for _, text, _ in group]
    lines = [shorten(l, LINE_LIMIT) for l in lines or [GENERIC]][:MOST_LINES]
    while len(lines) > 1 and visible_length(caption(version, tagline, lines)) > CAPTION_LIMIT:
        lines.pop()
    return tagline, lines


def block(tagline, lines):
    """The hidden block again, with the words that were used."""
    inside = "\n".join([f"tagline: {tagline}", *(f"- {l}" for l in lines)])
    return f"<!-- telegram\n{inside.replace('-->', '→')}\n-->"


def summary(tagline, lines):
    """The short list a reader of the page sees."""
    shown = [f"*{tagline}*", ""] * bool(tagline) + [f"- {l}" for l in lines]
    return "\n".join(["<!-- summary -->", *shown, "<!-- /summary -->"])


def updater_text(tagline, lines):
    """What the update dialogs of the phone app (flutter_html) and the TV app (Markwon) draw.

    One `<x` makes the phone take the whole text for HTML, and neither opens links.
    """
    def safe(line):
        line = re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", r"\1", line)
        return line.replace("<", "‹").replace(">", "›")

    lines = [f"- {safe(l)}" for l in lines]
    while True:
        text = "\n".join([safe(tagline), ""] * bool(tagline) + lines)
        if units(text) <= UPDATER_LIMIT or len(lines) == 1:
            return text
        lines.pop()


# -------------------------------------------------------------- Telegram ----

TAGS = {"b", "strong", "i", "em", "u", "ins", "s", "strike", "del", "a", "code", "pre",
        "blockquote", "tg-spoiler"}


class _TelegramHtml(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=False)
        self.open, self.problems = [], []

    def handle_starttag(self, tag, attrs):
        if tag not in TAGS:
            self.problems.append(f"<{tag}> is not a Telegram tag")
        for key, value in attrs:
            if tag != "a" or key != "href" or not re.match(r"https?://", value or ""):
                self.problems.append(f"<{tag} {key}> is not allowed")
        self.open.append(tag)

    def handle_startendtag(self, tag, attrs):
        self.problems.append(f"<{tag}/> is not a Telegram tag")

    def handle_endtag(self, tag):
        if not self.open or self.open.pop() != tag:
            self.problems.append(f"</{tag}> does not close the last tag")

    def handle_entityref(self, name):
        if name not in ("lt", "gt", "amp", "quot"):
            self.problems.append(f"&{name}; is not known to Telegram")

    def handle_comment(self, data):
        self.problems.append("a comment")

    def handle_data(self, data):
        if "<" in data or ">" in data or "&" in data:
            self.problems.append(f"not escaped: {data.strip()[:40]}")


def html_problems(text):
    """Why Telegram would refuse this HTML; empty when it would not."""
    parser = _TelegramHtml()
    parser.feed(text)
    parser.close()
    return parser.problems + [f"<{t}> is not closed" for t in parser.open]


def md_to_tg(markdown):
    text = html.escape(markdown, quote=False)
    text = re.sub(r"\[([^\]]+)\]\((https?://[^)\s\"]+)\)", r'<a href="\2">\1</a>', text)
    text = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", text)
    text = re.sub(r"(?<![*\w])\*(?!\s)(.+?)(?<!\s)\*(?![*\w])", r"<i>\1</i>", text)
    text = re.sub(r"`([^`]+)`", r"<code>\1</code>", text)
    return html.escape(plain(markdown), quote=False) if html_problems(text) else text


def visible_length(caption_html):
    """What Telegram counts against the limit: text without tags, in UTF-16 units."""
    return units(html.unescape(re.sub(r"<[^>]+>", "", caption_html)))


def on_release(names, version, pattern):
    """The file the pattern means, or None. `names` None: every file is expected."""
    pattern = pattern.replace("{version}", version)
    if names is None:
        return pattern
    return next((n for n in names if fnmatch.fnmatchcase(n, pattern)), None)


def platforms(names, version):
    out = [label for pattern, label in app.PLATFORMS if on_release(names, version, pattern)]
    return out or [label for _, label in app.PLATFORMS]


def page_url(tag):
    return f"https://github.com/{app.REPO}/releases/tag/{tag}"


def caption(version, tagline, lines, tag="", names=None):
    link = html.escape(page_url(tag or f"v{version}"))
    out = [f"{app.MARK} <b>{html.escape(app.NAME)} {html.escape(version)} is out!</b>", ""]
    if tagline:
        out.append(f"<i>{html.escape(plain(tagline), quote=False)}</i>")
    return "\n".join([
        *out, *("- " + md_to_tg(l) for l in lines), "",
        f"<b>All files</b> (<i>{', '.join(platforms(names, version))}</i>): <a href=\"{link}\">Link</a>", "",
        f"<b>{html.escape(app.OTHER)}</b>: <a href=\"{html.escape(app.OTHER_URL)}\">Link</a>", "",
        f"💬 Discord: {DISCORD}", f"🛟 <b>{html.escape(app.HELP)}</b>"])


def caption_plain(caption_html):
    """The same post without HTML: the last resort if Telegram refuses the other two."""
    text = re.sub(r'<a href="([^"]+)">Link</a>', r"\1", caption_html)
    text = re.sub(r'<a href="([^"]+)">(.*?)</a>', r"\2 (\1)", text)
    return html.unescape(re.sub(r"<[^>]+>", "", text))


def buttons(version, tag="", names=None):
    tag = tag or f"v{version}"
    files = f"https://github.com/{app.REPO}/releases/download/{tag}/"
    downloads = [{"text": label, "url": files + name} for pattern, label in app.DOWNLOAD_BUTTONS
                 if (name := on_release(names, version, pattern))]
    rows = [downloads,
            [{"text": "📦 All files", "url": page_url(tag)}, {"text": app.OTHER_BUTTON, "url": app.OTHER_URL}],
            [{"text": "💬 Discord", "url": DISCORD}]]
    return {"inline_keyboard": [r for r in rows if r]}


# ------------------------------------------------------------------- CLI ----

def write_post(root, out, version, tag, notes_text, items, names, intro=""):
    """caption.html, post.txt, buttons.json, updater.txt, banner.svg and, with a browser, banner.png."""
    from release_banner import still_banner, tagline_of
    from release_preview import svg_to_png

    out.mkdir(parents=True, exist_ok=True)
    tagline, lines = words(version, notes_text, items, intro, tagline_of(version, notes_text))
    left = block_words(notes_text)[1][len(lines):]
    if left:
        print(f"::warning title=The post is full::left out: {' | '.join(plain(l) for l in left)}")
    post = caption(version, tagline, lines, tag, names)
    (out / "caption.html").write_text(post, encoding="utf-8")
    (out / "post.txt").write_text(caption_plain(post), encoding="utf-8")
    (out / "buttons.json").write_text(json.dumps(buttons(version, tag, names), ensure_ascii=False), encoding="utf-8")
    (out / "updater.txt").write_text(updater_text(tagline, lines), encoding="utf-8")
    try:
        (out / "banner.svg").write_text(still_banner(root, version, read_notes(root, version), items, names),
                                        encoding="utf-8")
        svg_to_png(out / "banner.svg", out / "banner.png")
    except Exception as e:
        print(f"::warning title=No picture::the post goes out as text: {e}")
    for problem in html_problems(post):
        print(f"::warning title=Post::{problem}")
    print(f"{visible_length(post)} of {CAPTION_LIMIT} characters, {len(lines)} lines → {out}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=".")
    sub = parser.add_subparsers(dest="command", required=True)
    log = sub.add_parser("log", help="write the log to --out, print the previous release")
    log.add_argument("--sha", default="HEAD")
    log.add_argument("--tag", default="")
    log.add_argument("--out", required=True)
    take = sub.add_parser("claim")
    take.add_argument("--version", required=True)
    take.add_argument("--previous", default="")
    at = sub.add_parser("at", help="take the notes and pictures of a release that is out")
    at.add_argument("--tag", required=True)
    updater = sub.add_parser("updater")
    updater.add_argument("--version", required=True)
    updater.add_argument("--log", default="")
    updater.add_argument("--intro", default="")
    build = sub.add_parser("build")
    build.add_argument("--release", required=True, help="gh release view TAG --json tagName,body,assets")
    build.add_argument("--log", default="")
    build.add_argument("--out", required=True)
    build.add_argument("--preview", action="store_true", help="also draw the post as Telegram shows it")
    preview = sub.add_parser("preview")
    preview.add_argument("--version", default="", help="default: the next minor version")
    preview.add_argument("--intro", default="")
    preview.add_argument("--out", default="build/release-post")
    args = parser.parse_args()
    root = Path(args.root).resolve()

    if args.command == "log":
        previous = previous_release(root, args.sha, args.tag, published_tags())
        Path(args.out).write_text(merged_since(root, previous, args.sha), encoding="utf-8")
        print(previous)
    elif args.command == "claim":
        print(claim(root, args.version, args.previous))
    elif args.command == "at":
        take_from(root, args.tag)
    elif args.command == "updater":
        from release_banner import tagline_of
        notes = read_notes(root, args.version)
        print(updater_text(*words(args.version, notes, changes(read_log(args.log)), args.intro,
                                  tagline_of(args.version, notes))))
    elif args.command == "build":
        release = json.loads(Path(args.release).read_text(encoding="utf-8"))
        tag, body = release["tagName"], release.get("body") or ""
        version = version_of(tag)
        notes = body if block_words(body)[1] else read_notes(root, version)
        out = Path(args.out)
        write_post(root, out, version, tag, notes, changes(read_log(args.log)),
                   [a["name"] for a in release.get("assets") or []])
        if args.preview:
            from release_preview import draw
            draw(out)
    else:
        from release_preview import draw
        version = args.version
        if not version:
            file, pattern = app.VERSION_IN
            now = number(re.search(pattern, (root / file).read_text(encoding="utf-8")).group(1))
            version = f"{now[0]}.{now[1] + 1}.0"
        previous = previous_release(root, "HEAD", f"v{version}")
        items = changes(parse_log(merged_since(root, previous, "HEAD")))
        out = root / args.out if not Path(args.out).is_absolute() else Path(args.out)
        write_post(root, out, version, "", read_notes(root, version), items, None, args.intro)
        draw(out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
