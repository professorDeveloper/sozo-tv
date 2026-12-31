"""Pictures for a release post: the banner as PNG, and the post as Telegram shows it.

Everything is drawn from files on this computer; the browser is told to stay offline.
Same file in sozo and sozo-tv.
"""
import html
import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

import release_app as app

BROWSERS = ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser",
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
            "/Applications/Chromium.app/Contents/MacOS/Chromium")


def browser():
    return next((found for name in BROWSERS if (found := shutil.which(name))), None)


def run_browser(*args):
    """What the browser printed, or None without a browser that answers."""
    found = browser()
    if not found:
        return None
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as profile:
        command = [
            found, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars",
            "--no-first-run", "--disable-extensions", "--disable-sync", "--disable-component-update",
            "--disable-background-networking", "--host-resolver-rules=MAP * ~NOTFOUND",
            "--allow-file-access-from-files", f"--user-data-dir={profile}", *args]
        try:
            return subprocess.run(command, capture_output=True, text=True, timeout=120).stdout
        except (OSError, subprocess.TimeoutExpired):
            return None


def screenshot(page, picture, width, height):
    run_browser(f"--window-size={width},{height}", "--force-device-scale-factor=2",
                f"--screenshot={picture.resolve()}", page.resolve().as_uri())
    return picture.is_file() and picture.stat().st_size > 0


def svg_to_png(svg, png):
    png.unlink(missing_ok=True)
    if screenshot(svg, png, 1280, 640):
        return
    if shutil.which("rsvg-convert"):
        subprocess.run(["rsvg-convert", "-w", "2560", "-h", "1280", svg, "-o", png], check=True)
        return
    raise RuntimeError("nothing here could draw the banner")


STYLE = """
body { margin: 0; padding: 28px; width: 1004px; box-sizing: border-box; background: #0e1621; color: #f5f5f5;
       font: 15px/1.38 -apple-system, "Segoe UI", Inter, Roboto, sans-serif; display: flex; gap: 44px; align-items: flex-start }
h4 { margin: 0 0 10px; font-size: 13px; font-weight: 500; color: #7f91a4 }
.post { width: 480px } .bubble { background: #182533; border-radius: 14px; overflow: hidden }
.bubble img { display: block; width: 100%; aspect-ratio: 2 }
.text { padding: 9px 14px 12px; white-space: pre-wrap; overflow-wrap: anywhere }
a { color: #6ab3f3; text-decoration: none } code { font-family: ui-monospace, monospace; color: #9ccc65 }
.row { display: flex; gap: 4px; margin-top: 4px }
.row a { flex: 1; position: relative; text-align: center; padding: 9px 4px; border-radius: 9px; background: #24364a; color: #fff; font-size: 14px }
.row a::after { content: "↗"; position: absolute; right: 7px; top: 2px; font-size: 10px; color: #9fb3c8 }
.dialog { width: 380px; background: #1c1c1e; border-radius: 16px; padding: 22px 24px; box-sizing: border-box; font-size: 14px; line-height: 1.45; color: #b3b3b3 }
.dialog b { color: #fff } .dialog h3 { margin: 0 0 14px; font-size: 20px; color: #fff } .dialog p { margin: 0 0 8px }
.dialog ul { margin: 0; padding-left: 20px } .dialog li { margin-bottom: 4px }
"""


def dialog(text):
    out, items = [], []
    for line in filter(str.strip, text.splitlines()):
        shown = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", html.escape(line, quote=False))
        if line.startswith("- "):
            items.append(f"<li>{shown[2:]}</li>")
        else:
            out.append(f"<p>{shown}</p>")
    return "".join(out) + f"<ul>{''.join(items)}</ul>"


def draw(folder):
    """preview.html and, with a browser, preview.png from what `write_post` left in the folder."""
    from release_post import CAPTION_LIMIT, UPDATER_LIMIT, units, visible_length

    read = lambda name: (folder / name).read_text(encoding="utf-8")
    caption, updater = read("caption.html"), read("updater.txt")
    picture = next((n for n in ("banner.png", "banner.svg") if (folder / n).is_file()), None)
    shown = re.sub(r'(?<!")(https?://[^\s<]+)', r'<a href="\1">\1</a>', caption)
    rows = "".join('<div class="row">' + "".join(
        f'<a href="{html.escape(b["url"])}">{html.escape(b["text"])}</a>' for b in row) + "</div>"
        for row in json.loads(read("buttons.json"))["inline_keyboard"])
    page = folder / "preview.html"
    page.write_text(f"""<!DOCTYPE html>
<html><head><meta charset="utf-8"><title>{app.NAME}: release post</title><style>{STYLE}</style></head><body>
<div class="post"><h4>Telegram · {visible_length(caption)} of {CAPTION_LIMIT} characters</h4>
<div class="bubble">{f'<img src="{picture}" alt="">' if picture else ''}<div class="text">{shown}</div></div>{rows}</div>
<div><h4>In-app updater · {units(updater)} of {UPDATER_LIMIT} characters</h4>
<div class="dialog"><h3>Update available</h3>{dialog(updater)}</div></div>
<script>document.documentElement.dataset.height = document.body.scrollHeight</script>
</body></html>
""", encoding="utf-8")
    measured = re.search(r'data-height="(\d+)"', run_browser(
        "--window-size=1004,600", "--virtual-time-budget=3000", "--dump-dom", page.resolve().as_uri()) or "")
    if measured and screenshot(page, folder / "preview.png", 1004, int(measured.group(1))):
        print(f"{folder / 'preview.png'}")
    print(f"{page}")
