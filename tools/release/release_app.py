"""What the release tools need to know about the TV apps.

release_post.py, release_preview.py, send_release_post.sh and their test are the
same files in sozo (tool/) and sozo-tv (tools/release/). This one is what differs.
"""

NAME = "Sozo TV"
MARK = "📺"
REPO = "professorDeveloper/sozo-tv"

NOTES = "release/notes"
PICTURES = "release/images"
BANNER = "release/banners/v{version}.svg"
VERSION_IN = ("app/build.gradle.kts", r'versionName\s*=\s*"([\d.]+)"')

# (file on the release, what the post calls it), in the order of the post.
PLATFORMS = (
    ("sozo-tv-{version}-*.apk", "Android TV"),
    ("sozo-tv-{version}-appletv.ipa", "Apple TV"),
    ("sozo-tv-{version}-webos.ipk", "LG webOS"),
)
# The other two need a guide more than a link; it is on the release page.
DOWNLOAD_BUTTONS = (("sozo-tv-{version}-*.apk", "⬇️ Android TV"),)
# The app this post sends people on to.
OTHER = "Phone & desktop"
OTHER_BUTTON = "📱 Phone & desktop"
OTHER_URL = "https://github.com/professorDeveloper/sozo/releases/latest"
HELP = "Need help? In the phone app: Profile → Help & Support"
