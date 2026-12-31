import datetime as dt
import re
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from release_banner import banner_text, render, still
from release_page import compose, generate
from release_post import block_words, changes, read_log
from release_post_test import *  # noqa: F403 CI runs this one file

SHA = "abc123"
REPO = "o/r"
RAW = f"https://raw.githubusercontent.com/{REPO}/{SHA}/"
LOG = changes([
    "Player: keep focus on the seek bar (#40)",
    "chore: 1.0.4 (4)",
    "Release: a banner and a Telegram post (#41)",
    "Search: clearing the error is not an error",
])


class PageTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root / "release/notes").mkdir(parents=True)
        (self.root / "release/banners").mkdir(parents=True)
        self.assets = self.root / "dist"
        self.assets.mkdir()
        for name in ("sozo-tv-1.0.4-4.apk", "SHA256SUMS", "sozo-tv-1.0.4-release.json"):
            (self.assets / name).write_bytes(b"x")
        self.warnings = []

    def test_written_notes_get_the_banner_and_the_apk(self):
        (self.root / "release/banners/v1.0.4.svg").write_text("<svg/>")
        (self.root / "release/notes/v1.0.4.md").write_text("<!-- banner\nline1: Hi\n-->\nBody\n\n<!-- downloads -->\n")
        out = compose("1.0.4", SHA, REPO, "v1.0.4", self.assets, self.root, self.warnings.append)
        self.assertTrue(out.startswith(f'<p align="center">\n  <img src="{RAW}release/banners/v1.0.4.svg"'))
        self.assertIn("releases/download/v1.0.4/sozo-tv-1.0.4-4.apk", out)
        self.assertIn("SHA256SUMS", out)
        self.assertNotIn("release.json", out)
        self.assertNotIn("line1", out)

    def test_no_notes_file(self):
        self.assertIsNone(compose("1.0.4", SHA, REPO, "v1.0.4", self.assets, self.root, self.warnings.append))

    def test_generated_page(self):
        out = generate("1.0.4", SHA, REPO, "v1.0.4", "1.0.2", self.assets, self.root, LOG, "Hotfix.")
        for part in ("Sozo TV v1.0.4 is a patch release", "Hotfix.", "### ▶️ Player",
                     "[#40](https://github.com/o/r/pull/40)", "sozo-tv-1.0.4-4.apk",
                     "How to install it on an Android TV", "compare/1.0.2...v1.0.4", "sozo-tv?style"):
            self.assertIn(part, out)
        self.assertNotIn("macOS", out)
        self.assertNotIn("Apple TV", out)
        self.assertNotIn("a banner and a Telegram post", out)

    def test_all_three_tvs(self):
        for name in ("sozo-tv-1.0.4-webos.ipk", "sozo-tv-1.0.4-appletv.ipa"):
            (self.assets / name).write_bytes(b"x")
        out = generate("1.0.4", SHA, REPO, "v1.0.4", "", self.assets, self.root, LOG)
        apk, ipa, ipk = (out.index(f"sozo-tv-1.0.4-{n}") for n in ("4.apk", "appletv.ipa", "webos.ipk"))
        self.assertLess(apk, ipa)
        self.assertLess(ipa, ipk)
        for part in ("install it on an Android TV", "install it on an Apple TV",
                     "install it on an LG TV", "ares-install --device tv sozo-tv-1.0.4-webos.ipk"):
            self.assertIn(part, out)
        self.assertEqual(block_words(out)[1], ["**Search.** Clearing the error is not an error",
                                               "**Player.** Keep focus on the seek bar"])

    def test_the_real_log_since_1_0_4(self):
        # Merge commits: this used to come out empty.
        self.assertEqual(changes(read_log(Path(__file__).parent / "testdata/merged_since_v1.0.4.txt")), [
            ("Android TV", "No more closing by itself, more sources, real Continue Watching", "49"),
            ("LG webOS", "VixSrc plays again, eleven more sources, and clear reasons", "50"),
            ("Apple TV", "VixSrc and the phone sources play, and a dead link is replaced by itself", "51"),
        ])

    def test_install_guides_only_for_what_is_attached(self):
        (self.root / "release/notes/next.md").write_text("Sozo TV v{version}\n\n<!-- install -->\n")
        (self.assets / "sozo-tv-1.0.4-webos.ipk").write_bytes(b"x")
        out = compose("1.0.4", SHA, REPO, "v1.0.4", self.assets, self.root, self.warnings.append)
        self.assertTrue(out.startswith("Sozo TV v1.0.4\n"))
        self.assertIn("install it on an Android TV", out)
        self.assertIn("ares-install --device tv sozo-tv-1.0.4-webos.ipk", out)
        self.assertNotIn("install it on an Apple TV", out)


TEMPLATE = Path(__file__).resolve().parent / "banner-template.svg"


class BannerTest(unittest.TestCase):
    def test_tv_words(self):
        t = banner_text("1.0.4", "", [], dt.date(2026, 11, 14))
        self.assertEqual(t["eyebrow"], "ANDROID TV · NOVEMBER 2026")
        self.assertEqual(t["version"], "v1.0.4")
        self.assertEqual(t["line2"], "on the big screen.")
        self.assertEqual(t["chips"], ["Android TV", "Google TV · Shield"])
        self.assertEqual(banner_text("2.0.0", "", ["Player"])["line1"], "Everything new in Sozo TV 2.0.0,")
        all3 = banner_text("1.0.4", "", ["Player"], dt.date(2026, 11, 14), ["androidtv", "appletv", "webos"])
        self.assertEqual(all3["eyebrow"], "SMART TV · NOVEMBER 2026")
        self.assertEqual(all3["chips"], ["Android TV", "Apple TV", "LG webOS", "Player"])

    def test_render(self):
        template = TEMPLATE.read_text(encoding="utf-8")
        svg = render(template, banner_text("1.0.4", "", ["Player"]))
        cut = '<g transform="translate(640,0)">'
        self.assertEqual(svg[:svg.index(cut)], re.sub(r"<title>.*?</title>", "<title>Sozo TV v1.0.4</title>", template[:template.index(cut)]))
        self.assertIn(">v1.0.4</text>", svg)
        self.assertIn("ANDROID TV", svg)
        self.assertIn("@media all{", still(svg))


if __name__ == "__main__":
    unittest.main()
