"""Tests of release_post.py and send_release_post.sh. Same file in sozo and sozo-tv."""
import html
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

TOOLS = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS))
import release_app as app
import release_post as post
import release_preview as preview

ROOT = Path(subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=TOOLS, capture_output=True,
                           text=True).stdout.strip() or TOOLS.parent)


def record(title, body="", files=("lib/a.dart",)):
    return f"\x1e{title}\x1f{body}\x1f\n" + "".join(f"\n{f}" for f in files) + "\n"


class Folder(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def notes(self, name, text="Body"):
        path = self.root / app.NOTES / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        return path


class LogTest(Folder):
    def test_a_merge_commit_is_known_by_its_pull_request(self):
        log = post.parse_log(record("Merge pull request #12 from o/feat/x", "\nPlayer: louder\n\nMore words"))
        self.assertEqual(post.changes(log), [("Player", "Louder", "12")])

    def test_squash_titles_and_plain_logs_still_work(self):
        self.assertEqual(post.changes(post.parse_log(record("Player: louder (#12)", "Merge pull request text"))),
                         [("Player", "Louder", "12")])
        self.assertEqual(post.changes(post.parse_log("Player: louder (#12)\nfix a typo\n")),
                         [("Improvements", "Fix a typo", None), ("Player", "Louder", "12")])

    def test_repository_work_stays_out(self):
        for change in (record("Merge pull request #1 from o/x", "Faster checks", [".github/workflows/ci.yml"]),
                       record("Steadier checks", files=["test/a_test.dart", "app/src/test/java/A.kt"]),
                       record("It builds again", files=["windows/CMakeLists.txt"]),
                       record("Merge pull request #1 from o/x", "All of it came before", []),
                       record("Merge pull request #1 from o/x", ""),
                       record("Merge pull request #1 from o/x", "Release: a new banner"),
                       record("Download tests wait for the queue"),
                       record("Merge branch 'master' into x"),
                       record("chore: 1.2.3+4")):
            self.assertEqual(post.changes(post.parse_log(change)), [], change)

    def test_an_internal_only_release_has_a_line_to_show(self):
        items = post.changes(post.parse_log(record("CI: faster (#1)", files=[".github/a.yml"])))
        self.assertEqual(post.words("1.2.3", "", items, fallback="T"), ("T", [post.GENERIC]))

    def test_a_subject_used_for_several_commits_is_one_change(self):
        log = post.parse_log(record("Player: Bigger text") + record("Add icons") + record("Add icons"))
        self.assertEqual(post.changes(log), [("Improvements", "Add icons", None), ("Player", "Bigger text", None)])

    @unittest.skipUnless(shutil.which("git"), "no git")
    def test_from_a_real_repository(self):
        def git(*args):
            return subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false",
                                   *args], cwd=self.root, check=True, capture_output=True, text=True).stdout

        def commit(name, *message):
            (self.root / name).parent.mkdir(parents=True, exist_ok=True)
            (self.root / name).write_text(name)
            git("add", name)
            git("commit", "-q", *(a for m in message for a in ("-m", m)))

        git("init", "-q", "-b", "master")
        commit("lib/a", "first")
        git("tag", "v1.0.0")
        git("switch", "-q", "-c", "feat")
        commit("lib/b", "work in progress")
        git("switch", "-q", "master")
        git("merge", "-q", "--no-ff", "feat", "-m", "Merge pull request #7 from o/feat", "-m", "Folders in My List")
        git("tag", "v1.1.0")
        commit("tool/c", "Tidy up")

        # v1.1.0 is a tag a failed run left: only v1.0.0 was published.
        self.assertEqual(post.previous_release(self.root, "HEAD", "v1.2.0", ["v9.0.0", "v1.0.0"]), "v1.0.0")
        self.assertEqual(post.previous_release(self.root, "HEAD", "v1.2.0"), "v1.1.0")
        self.assertEqual(post.previous_release(self.root, "HEAD", "v1.1.0", ["v1.1.0"]), "v1.0.0")
        log = post.parse_log(post.merged_since(self.root, "v1.0.0", "HEAD"))
        self.assertEqual(post.changes(log), [("Improvements", "Folders in My List", "7")])

    @unittest.skipUnless(shutil.which("git"), "no git")
    def test_an_older_release_is_not_posted_with_the_words_of_the_next(self):
        def git(*args):
            subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false",
                            *args], cwd=self.root, check=True, capture_output=True)

        def keep(message, tag=""):
            git("add", "-A")
            git("commit", "-q", "-m", message)
            if tag:
                git("tag", tag)

        git("init", "-q", "-b", "master")
        (self.root / "app").write_text("1")
        keep("no notes yet", "v1.0.0")
        self.notes("next.md", "Second")
        keep("cut without claiming its notes", "v1.1.0")
        self.notes("next.md", "Third")
        picture = self.root / app.PICTURES / "next/a.jpg"
        picture.parent.mkdir(parents=True)
        picture.write_text("a")
        keep("what comes next")

        post.take_from(self.root, "v1.0.0")
        self.assertEqual(post.read_notes(self.root, "1.0.0"), "")
        self.assertFalse(picture.exists())
        post.take_from(self.root, "v1.1.0")
        self.assertEqual(post.read_notes(self.root, "1.1.0"), "Second")


class NotesTest(Folder):
    def test_next_becomes_the_version_with_its_pictures(self):
        folder = f"../{Path(app.PICTURES).name}" if Path(app.NOTES).parent == Path(app.PICTURES).parent else None
        self.assertIsNotNone(folder, "notes and pictures must be neighbours")
        self.notes("next.md", f'<!-- Notes for the next version\n-->\n\nSozo v{{version}} <img src="{folder}/next/a.jpg">')
        (self.root / app.PICTURES / "next").mkdir(parents=True)
        (self.root / app.PICTURES / "next/a.jpg").write_bytes(b"x")
        self.assertIn("next.md is now v2.0.0.md", post.claim(self.root, "2.0.0"))
        self.assertFalse((self.root / app.NOTES / "next.md").exists())
        self.assertFalse((self.root / app.PICTURES / "next").exists())
        self.assertTrue((self.root / app.PICTURES / "v2.0.0/a.jpg").is_file())
        self.assertEqual(post.read_notes(self.root, "2.0.0"), f'Sozo v2.0.0 <img src="{folder}/v2.0.0/a.jpg">')

    def test_notes_written_for_the_version_win(self):
        self.notes("v2.0.0.md", "Mine")
        self.notes("next.md", "Next")
        self.assertIn("kept", post.claim(self.root, "2.0.0"))
        self.assertEqual(post.read_notes(self.root, "2.0.0"), "Mine")
        self.assertTrue((self.root / app.NOTES / "next.md").is_file())

    def test_next_is_used_even_when_nothing_could_be_committed(self):
        self.notes("next.md", "Sozo {version} {tag}\n{previous}...{tag}")
        self.assertEqual(post.read_notes(self.root, "2.0.0"), "Sozo 2.0.0 v2.0.0")
        self.assertEqual(post.fill("{previous}...{tag}", "2.0.0", "v2.0.0-9", "v1"), "v1...v2.0.0-9")

    def test_notes_of_a_version_that_never_came_out_move_on(self):
        self.notes("v1.0.0.md", "Old")
        self.notes("v1.1.0.md", "Never published")
        post.claim(self.root, "1.1.1", "v1.0.0")
        self.assertEqual(post.read_notes(self.root, "1.1.1"), "Never published")
        post.claim(self.root, "1.1.2", "v1.1.1")
        self.assertEqual(post.read_notes(self.root, "1.1.2"), "")


NOTES = """## ▶️ Watching
| | |
|---|---|
| ⏱️ **No more endless "Video loading"** | A server now has about 25 seconds. |
| 🔌 **Dropped connections** | The player reconnects. |

## ✨ Added
- 🌍 **Vietnamese and Hindi**, so there are 16 languages.
- 📋 **Sort My List** by recently added.
- **Windows:** Anime4K no longer goes black.

## 💬 Join the community
- 📣 **Telegram**: [@sozoapp](https://telegram.me/sozoapp) for news.
"""
BLOCK = """<!-- telegram
tagline: Fixes for what you reported.
- No more endless <video> loading, see [the channel](https://t.me/sozoapp).
- **Corner player** on desktop: press **I**.
-->
"""


class WordsTest(unittest.TestCase):
    def test_the_written_block_wins_then_bold_titles_then_what_was_merged(self):
        items = [("Player", "Louder", "1"), ("Improvements", "A typo", None)]
        self.assertEqual(post.words("1.0", NOTES + BLOCK, items)[0], "Fixes for what you reported.")
        self.assertEqual(post.words("1.0", NOTES, items, fallback="T"),
                         ("T", ['**No more endless "Video loading"**', "**Vietnamese and Hindi**",
                                "**Dropped connections**", "**Sort My List**"]))
        self.assertEqual(post.words("1.0", "", items)[1], ["**Player.** Louder", "A typo"])

    def test_what_was_typed_into_the_form_is_the_tagline(self):
        self.assertEqual(post.words("1.0", BLOCK, [], " Out today ")[0], "Out today")

    def test_the_list_on_the_page_is_read_back(self):
        tagline, lines = post.words("1.0", BLOCK, [])
        for page in (post.summary(tagline, lines), post.block(tagline, lines)):
            self.assertEqual(post.block_words(f"Top\r\n\r\n{page}\r\n\r\n- below\r\n".replace("\n", "\r\n")),
                             (tagline, lines))
        edited = post.summary("Old", ["Old"]).replace("*Old*", "*New*").replace("- Old", "- **New** line")
        self.assertEqual(post.block_words(edited + BLOCK), ("New", ["**New** line"]))

    def test_a_list_edited_by_hand_keeps_its_lines_whatever_the_bullet(self):
        page = "<!-- summary -->\n*Out now.*\n\n* **One** more\n+ Two\n• Three\n- Four\n<!-- /summary -->"
        self.assertEqual(post.block_words(page), ("Out now.", ["**One** more", "Two", "Three", "Four"]))

    def test_nothing_is_cut_with_dots(self):
        self.assertEqual(post.shorten("**One.** Two sentences. " + "word " * 60, 60), "**One.** Two sentences.")
        self.assertEqual(post.shorten("**Lead**, a clause, " + "word " * 60, 40), "**Lead**, a clause")
        self.assertEqual(post.shorten("word " * 60, 22), "word word word word")
        self.assertEqual(post.shorten("Unfinished...", 60), "Unfinished")
        self.assertLessEqual(len(post.shorten("x" * 400, 60)), 60)


class CaptionTest(unittest.TestCase):
    def build(self, notes, names=None, intro=""):
        tagline, lines = post.words("1.2.0", notes, [], intro, "T")
        return post.caption("1.2.0", tagline, lines, "v1.2.0", names)

    def test_the_shape_the_owner_writes(self):
        out = self.build(BLOCK)
        page = f"https://github.com/{app.REPO}/releases/tag/v1.2.0"
        self.assertEqual(out.split("\n"), [
            f"{app.MARK} <b>{app.NAME} 1.2.0 is out!</b>", "",
            "<i>Fixes for what you reported.</i>",
            '- No more endless &lt;video&gt; loading, see <a href="https://t.me/sozoapp">the channel</a>.',
            "- <b>Corner player</b> on desktop: press <b>I</b>.", "",
            f"<b>All files</b> (<i>{', '.join(l for _, l in app.PLATFORMS)}</i>): <a href=\"{page}\">Link</a>", "",
            f'<b>{html.escape(app.OTHER)}</b>: <a href="{app.OTHER_URL}">Link</a>', "",
            f"💬 Discord: {post.DISCORD}", f"🛟 <b>{html.escape(app.HELP)}</b>"])

    def test_telegram_takes_it(self):
        long = "<!-- telegram\n" + "\n".join(f"- **N{i}** 🎬 & <b> " + "word " * 40 for i in range(40)) + "\n-->"
        for notes in (BLOCK, NOTES, long, "", "<!-- telegram\n- **a *b** c* `x` [y](javascript:1) </i>\n-->",
                      "<!-- telegram\n- " + "long " * 400 + "\n-->"):
            for intro in ("", "word & <i>" * 100):
                out = self.build(notes, intro=intro)
                self.assertEqual(post.html_problems(out), [], out)
                self.assertLessEqual(post.visible_length(out), 1024)
                self.assertNotRegex(out, r"(?m)(?:…|\.\.)$")
                self.assertIn("Discord", out)
                self.assertRegex(out, r"(?m)^- \S")

    def test_the_check_knows_what_telegram_refuses(self):
        for bad in ("<p>x</p>", "<b>x", "<b><i>x</b></i>", "a < b", "a & b", "&nbsp;", "x</b>",
                    '<a href="tg://x">x</a>', '<b class="x">x</b>', "x<br/>", "<!-- x -->"):
            self.assertTrue(post.html_problems(bad), bad)
        self.assertEqual(post.html_problems('<b>a &amp; <i>b</i></b> <a href="https://x.y/?a=1&amp;b=2">c</a> &lt;'), [])

    def test_length_counts_what_telegram_counts(self):
        self.assertEqual(post.visible_length('<a href="https://x.y/very/long">Link</a> &amp; 🎬'), len("Link & ") + 2)

    def test_only_what_was_built_is_offered(self):
        pattern, label = app.PLATFORMS[-1]
        name = pattern.replace("{version}", "1.2.0").replace("*", "7")
        self.assertIn(f"(<i>{label}</i>)", self.build(BLOCK, [name, "SHA256SUMS"]))
        rows = post.buttons("1.2.0", "v1.2.0", [name])["inline_keyboard"]
        urls = [b["url"] for row in rows for b in row]
        offered = [n for n, _ in app.DOWNLOAD_BUTTONS if n == pattern]
        self.assertEqual(sum("/releases/download/" in u for u in urls), len(offered))
        self.assertIn(f"https://github.com/{app.REPO}/releases/tag/v1.2.0", urls)
        self.assertTrue(all(u.startswith("https://") and "{" not in u and "*" not in u for u in urls))

    def test_without_html_the_links_are_written_out(self):
        out = post.caption_plain(self.build(BLOCK))
        self.assertNotRegex(out, r"</?[abi][ >]|&amp;|: Link")
        self.assertIn(f"https://github.com/{app.REPO}/releases/tag/v1.2.0", out)
        self.assertIn("<video> loading, see the channel (https://t.me/sozoapp).", out)


class UpdaterTest(unittest.TestCase):
    def test_tagline_then_a_list(self):
        self.assertEqual(post.updater_text(*post.words("1.0", BLOCK, [])),
                         "Fixes for what you reported.\n\n"
                         "- No more endless ‹video› loading, see the channel.\n"
                         "- **Corner player** on desktop: press **I**.")

    def test_never_taken_for_html_and_never_too_long(self):
        text = post.updater_text("T <b", ["<i>x</i> " + "🎬" * 300] * 8)
        # The phone's release_notes_view.dart looks for this.
        self.assertIsNone(re.search(r"<[a-zA-Z][^>]*>", text))
        self.assertLessEqual(post.units(text), 2000)


class NextNotesTest(unittest.TestCase):
    """The notes waiting in this repository, as they would go out."""

    def setUp(self):
        self.file = ROOT / app.NOTES / "next.md"
        if not self.file.is_file():
            self.skipTest("nothing is waiting")
        self.text = self.file.read_text(encoding="utf-8")

    def test_every_line_fits_and_can_be_scanned(self):
        tagline, lines = post.block_words(self.text)
        self.assertEqual(post.words("10.10.10", self.text, []), (tagline, lines))
        self.assertTrue(tagline)
        for line in lines:
            lead = re.match(r"\*\*(.+?)\*\*", line)
            self.assertTrue(lead and len(lead.group(1)) <= 40, line)
            self.assertLessEqual(len(post.plain(line)), 140, line)
        self.assertEqual(post.html_problems(post.caption("10.10.10", tagline, lines)), [])

    def test_ready_for_any_number(self):
        self.assertEqual(set(re.findall(r"\{(\w+)\}", self.text)) - {"version", "tag", "previous"}, set())
        self.assertIn("<!-- summary -->", self.text)
        self.assertIn("<!-- downloads -->", self.text)
        for src in re.findall(r'src="(\.\./[^"]+)"', self.text):
            picture = (self.file.parent / src).resolve()
            self.assertTrue(picture.is_file(), src)
            self.assertLessEqual(picture.stat().st_size, 300_000, src)


class BuildTest(Folder):
    def test_the_page_of_the_release_is_the_post_even_without_a_picture(self):
        body = post.summary("Edited in the draft.", ["**Louder** player"])
        (self.root / "rel.json").write_text(json.dumps({"tagName": "v1.2.0-9", "body": body, "assets": []}))
        argv = ["release_post.py", "--root", str(self.root), "build", "--release", str(self.root / "rel.json"),
                "--out", str(self.root / "out"), "--preview"]
        with mock.patch.object(sys, "argv", argv), mock.patch.object(preview, "browser", lambda: None), \
                mock.patch.object(preview.shutil, "which", lambda _: None), mock.patch("builtins.print"):
            self.assertFalse(post.main())
        out = (self.root / "out/caption.html").read_text(encoding="utf-8")
        self.assertIn(f"{app.NAME} 1.2.0 is out!</b>\n\n<i>Edited in the draft.</i>\n- <b>Louder</b> player", out)
        self.assertIn("/releases/tag/v1.2.0-9", out)
        self.assertEqual((self.root / "out/updater.txt").read_text(), "Edited in the draft.\n\n- **Louder** player")
        self.assertFalse((self.root / "out/banner.png").exists())
        self.assertTrue((self.root / "out/preview.html").is_file())

    def test_lines_that_do_not_fit_are_named(self):
        for count, said in ((post.MOST_LINES, False), (post.MOST_LINES + 1, True)):
            with mock.patch.object(preview, "svg_to_png"), mock.patch("builtins.print") as printed:
                post.write_post(self.root, self.root / "out", "1.2.0", "v1.2.0",
                                post.summary("T", [f"Line {i}" for i in range(count)]), [], None)
            out = "\n".join(str(c.args[0]) for c in printed.call_args_list)
            self.assertEqual(f"left out: Line {post.MOST_LINES}" in out, said, out)


FAKE_CURL = """#!{python}
import json, os, sys
args, box = sys.argv[1:], os.environ["FAKE"]
with open(box + "/calls", "a") as f:
    f.write(json.dumps(args) + "\\n")
plan = open(box + "/plan").read().split("\\n")
step, rest = plan[0], plan[1:]
open(box + "/plan", "w").write("\\n".join(rest))
out = args[args.index("-o") + 1]
for a in args:
    if a.startswith(("photo=@", "caption=<", "text=<", "reply_markup=<")) and not os.path.isfile(a.split("=", 1)[1][1:]):
        sys.exit(26)
if step == "timeout":
    sys.exit(28)
if step.startswith("refuse"):
    code, _, why = step[7:].partition(" ")
    answer = {{"ok": False, "error_code": int(code), "description": why, "parameters": {{"retry_after": 0}}}}
else:
    answer = {{"ok": True}}
open(out, "w").write(json.dumps(answer))
"""
FAKE_GH = """#!{python}
import json, os, sys
args, box = sys.argv[1:], os.environ["FAKE"]
if os.path.exists(box + "/gh-down"):
    sys.exit(1)
assert "repos/o/r/releases/77" in args, args
if "PATCH" in args:
    body = json.load(open(args[args.index("--input") + 1]))["body"]
    open(box + "/page", "w").write(body)
    with open(box + "/calls", "a") as f:
        f.write(json.dumps(["remember", body.rstrip().split("\\n")[-1]]) + "\\n")
else:
    print(open(box + "/page").read())
"""


@unittest.skipUnless(shutil.which("jq") and shutil.which("bash"), "needs bash and jq")
class SendTest(Folder):
    """send_release_post.sh with a curl that only writes down what it was asked."""

    def setUp(self):
        super().setUp()
        for name, source in (("curl", FAKE_CURL), ("gh", FAKE_GH), ("sleep", "#!/bin/sh\n")):
            path = self.root / "bin" / name
            path.parent.mkdir(exist_ok=True)
            path.write_text(source.format(python=sys.executable) if "{python}" in source else source)
            path.chmod(0o755)
        self.post = self.root / "post"
        self.post.mkdir()
        for name in ("banner.png", "caption.html", "post.txt", "buttons.json"):
            (self.post / name).write_text(name)
        (self.root / "release.json").write_text('{"databaseId": 77}')
        self.page = self.root / "page"
        self.page.write_text("Notes\n\nby hand")

    def send(self, *plan, chats="111", **env):
        (self.root / "calls").write_text("")
        (self.root / "plan").write_text("\n".join(plan))
        done = subprocess.run(
            ["bash", str(TOOLS / "send_release_post.sh"), str(self.post), str(self.root / "release.json")],
            capture_output=True, text=True,
            env={**os.environ, "PATH": f"{self.root / 'bin'}:{os.environ['PATH']}", "FAKE": str(self.root),
                 "GH_REPO": "o/r", "TELEGRAM_BOT_TOKEN": "SECRET", "TELEGRAM_CHAT_IDS": chats, **env})
        self.output = done.stdout + done.stderr
        self.assertNotIn("SECRET", self.output)
        self.assertNotIn("111", self.output)
        calls = [json.loads(l) for l in (self.root / "calls").read_text().splitlines()]
        return done.returncode, [c[1] if c[0] == "remember" else
                                 next(a for a in c if "/bot" in a).rsplit("/", 1)[1] for c in calls], calls

    def test_the_picture_with_text_and_buttons_once(self):
        code, did, calls = self.send()
        self.assertEqual((code, did), (0, ["<!-- telegram-post 1 -->", "sendPhoto"]))
        for part in ("chat_id=111", "parse_mode=HTML", f"photo=@{self.post}/banner.png",
                     f"caption=<{self.post}/caption.html", f"reply_markup=<{self.post}/buttons.json"):
            self.assertIn(part, calls[1])
        self.assertEqual(self.page.read_text(), "Notes\n\nby hand\n\n<!-- telegram-post 1 -->\n")
        self.assertEqual(self.send()[:2], (0, []))
        self.assertIn("Already posted", self.output)
        self.assertEqual(self.send(AGAIN="true")[:2], (0, ["<!-- telegram-post 1 -->", "sendPhoto"]))
        self.assertEqual(self.page.read_text().count("telegram-post"), 1)

    def test_a_refused_picture_or_html_falls_back_to_text(self):
        code, did, calls = self.send("refuse 400 PHOTO_INVALID", "ok")
        self.assertEqual((code, did[1:]), (0, ["sendPhoto", "sendMessage"]))
        self.assertIn(f"text=<{self.post}/caption.html", calls[2])
        self.assertIn(f"reply_markup=<{self.post}/buttons.json", calls[2])
        self.page.write_text("")
        code, did, calls = self.send("refuse 400 can't parse entities", "refuse 400 can't parse entities", "ok")
        self.assertEqual((code, did[1:]), (0, ["sendPhoto", "sendMessage", "sendMessage"]))
        self.assertIn(f"text=<{self.post}/post.txt", calls[3])
        self.assertNotIn("parse_mode=HTML", calls[3])

    def test_no_picture(self):
        (self.post / "banner.png").unlink()
        self.assertEqual(self.send()[:2], (0, ["<!-- telegram-post 1 -->", "sendMessage"]))

    def test_no_answer_is_not_sent_again(self):
        code, did, _ = self.send("timeout")
        self.assertEqual((code, did), (1, ["<!-- telegram-post 1 -->", "sendPhoto"]))
        self.assertEqual(self.send()[:2], (0, []))

    def test_refused_by_everything_can_be_tried_again(self):
        code, did, _ = self.send(*["refuse 403 bot was blocked"] * 3)
        self.assertEqual(code, 1)
        self.assertEqual(self.page.read_text(), "Notes\n\nby hand\n")
        self.assertEqual(self.send()[:2], (0, ["<!-- telegram-post 1 -->", "sendPhoto"]))

    def test_waits_when_telegram_asks_to(self):
        self.assertEqual(self.send("refuse 429 Too Many Requests", "ok")[1][1:], ["sendPhoto", "sendPhoto"])

    def test_every_chat_has_its_own_mark(self):
        code, did, _ = self.send("ok", *["refuse 403 blocked"] * 3, chats="111, 222,111,")
        self.assertEqual(code, 1)
        self.assertIn("<!-- telegram-post 1 -->", self.page.read_text())
        code, did, calls = self.send(chats="111, 222,111,")
        self.assertEqual((code, did), (0, ["<!-- telegram-post 1 2 -->", "sendPhoto"]))
        self.assertIn("chat_id=222", calls[1])

    def test_nothing_goes_out_without_a_mark(self):
        (self.root / "gh-down").write_text("")
        self.assertEqual(self.send()[:2], (1, []))


if __name__ == "__main__":
    unittest.main()
