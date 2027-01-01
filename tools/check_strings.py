#!/usr/bin/env python3
"""Checks the translated string resources against the English originals.

    python3 tools/check_strings.py

## Why this exists

Android resolves a missing string by falling back to `values/`, so a gap is a
word in the wrong language rather than a crash — invisible to the build, and to
anyone not reading that language.

A mismatched format specifier is not invisible. `getString(R.string.x, name)`
against a translation that dropped `%1$s`, or turned it into `%1$d`, throws at
the moment that screen renders, and only on a device set to that language.
That is what this fails the build on.

## The two tiers

`en`, `uz` and `ru` are written by the team, so a key missing from them is a
build failure — someone here can fix it before merging. The other seven are
machine-translated and topped up in batches; blocking a PR on them would not
produce seven translations, it would produce seven copies of the English string
pasted in to get the build green. Those are reported instead.

## Text that never reached the resources

A sentence typed straight into a layout or into the call that shows it is the
same gap without a missing key, so both are looked for. This is a net with wide
holes: a text that travels through an exception or a view model gets past it.
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MAIN = Path(__file__).resolve().parent.parent / 'app/src/main'
RES = MAIN / 'res'
CODE = MAIN / 'java/com/saikou'
BLOCKING = {'uz', 'ru'}

# Deliberately the same in every language, so a locale file that omits them is
# correct rather than incomplete. Reporting these would train people to ignore
# the output, which is the one thing a check like this cannot survive.
NEVER_TRANSLATED = {
    # nav-graph destination labels — never drawn on a leanback screen
    'homescreen', 'contactscreen', 'search_screen', 'categories_screen',
    'livetvplayerscreen', 'tv_garden_screen', 'view_all_screen', 'sourcescreen',
    'aniyomi_settings', 'splash_screen', 'detailpage', 'castdetailscreen',
    'trailerplayerscreen', 'episodescreen', 'seriesplayerscreen',
    'my_account_page', 'bookmark_screen', 'historypage', 'anilistscreen',
    'news_page', 'qualit_dialog',
    # brand and proper nouns
    'app_name', 'sozo', 'aniyomi', 'cloudstream', 'telegram', 'anilist', 'mal',
    'poppins', 'eshonov_fakhriyor', 'amp_sozoapp',
    # punctuation, XML entities, layout-preview samples
    'quot', 'amp', 'space', 'g', 'meta_separator', 'stepper_value_sample',
    'news_time_sample', 'episode_2_will_be_released_in',
    'e_g_natsume_yuujinchou', 'plugin_failed_entry', 'plugin_error_other',
    'country_language', 'search_results_for',
}
# Android looks these languages up by the code they had before ISO renamed them,
# so a folder with the present code is never read.
OLD_CODES = {'id': 'in', 'he': 'iw', 'yi': 'ji'}
FORMAT = re.compile(r'%(?:\d+\$)?[.\d]*[a-zA-Z]')

SHOWN_IN_XML = {'{http://schemas.android.com/apk/res/android}' + name
                for name in ('text', 'hint', 'title', 'summary', 'contentDescription')}
SHOWN_IN_CODE = re.compile(
    r'\.(?:text|hint|title|contentDescription)\s*=(?!=)'
    r'|\b(?:text|hint|contentDescription)\s=\s'
    r'|\b(?:setText|setHint|setTitle|setMessage|set(?:Positive|Negative|Neutral)Button'
    r'|setContentTitle|setContentText|setDescription|snackString|showToast|toast|makeText)\(')
LITERAL = re.compile(r'"((?:\\.|\$\{[^{}]*\}|[^"\\])*)"')
TEMPLATE = re.compile(r'\$\{[^{}]*\}|\$\w+')
WORD = re.compile(r'[^\W\d_]{3,}')
# Names and key caps that read the same everywhere.
NOT_TEXT = {'kbps', 'Sozo', 'AniList', 'Telegram', 'DEL', 'CLR'}


def load(directory):
    """name -> every text it stands for: one for a string, one per quantity for a plural."""
    out = {}
    for path in sorted(directory.glob('*.xml')):
        root = ET.parse(path).getroot()
        for node in root.findall('string'):
            out[node.get('name')] = [''.join(node.itertext())]
        for node in root.findall('plurals'):
            items = sorted(node.findall('item'), key=lambda i: i.get('quantity') != 'other')
            if items:
                out[node.get('name')] = [''.join(item.itertext()) for item in items]
    return out


def has_words(text):
    """A sentence or a capitalised word; "party:chat" and "animeTitle" are names in the code."""
    text = TEMPLATE.sub(' ', text).strip()
    return (text[:1].isupper() or ' ' in text) and any(w not in NOT_TEXT for w in WORD.findall(text))


def offered_languages():
    """The languages the system settings list, and the ones the app's own row lists."""
    config = ET.parse(RES / 'xml/locales_config.xml').getroot()
    system = {node.get('{http://schemas.android.com/apk/res/android}name') for node in config}
    page = (CODE / 'sozo_tv/presentation/screens/profile/MyAccountPage.kt').read_text()
    row = page[page.index('SUPPORTED_LOCALES = listOf('):]
    return system, set(re.findall(r'"([a-z]{2})" to "', row[:row.index('\n        )')]))


def unread_languages():
    system, row = offered_languages()
    if system != row:
        yield f'the settings offer {sorted(system)}, the app itself {sorted(row)}'
    folders = {path.name[len('values-'):] for path in RES.glob('values-*')}
    wanted = {OLD_CODES.get(code, code) for code in system - {'en'}}
    for folder in sorted(wanted - folders):
        yield f'a language is offered whose texts are not in values-{folder}'
    for folder in sorted(folders - wanted):
        yield f'values-{folder} is never read: no language on offer uses it'


def typed_into_xml():
    for folder in ('layout', 'menu', 'xml'):
        for path in sorted((RES / folder).glob('*.xml')):
            for node in ET.parse(path).iter():
                for name, value in node.attrib.items():
                    if name in SHOWN_IN_XML and value[:1] not in '@?' and has_words(value):
                        yield f'{path.relative_to(MAIN)}: "{value}"'


def typed_into_code():
    for path in sorted(CODE.rglob('*.kt')):
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if line.lstrip().startswith(('//', '*', '/*')):
                continue
            shown = SHOWN_IN_CODE.search(line)
            for text in LITERAL.findall(line, shown.end()) if shown else ():
                if has_words(text):
                    yield f'{path.relative_to(CODE)}:{number}: "{text}"'


def main():
    english = {k: v for k, v in load(RES / 'values').items()
               if k not in NEVER_TRANSLATED}
    if not english:
        print(f'No string resources under {RES}/values', file=sys.stderr)
        return 2

    failures = 0
    advisory = 0

    for directory in sorted(RES.glob('values-*')):
        locale = directory.name[len('values-'):]
        if not (directory / 'strings.xml').exists():
            continue
        translated = load(directory)

        # 1. A format specifier that changed shape is a crash on that locale.
        for name, texts in translated.items():
            if name not in english:
                print(f'✗ {locale}: "{name}" is not in values/')
                failures += 1
                continue
            want = sorted(FORMAT.findall(english[name][0]))
            for text in texts:
                got = sorted(FORMAT.findall(text))
                if want != got:
                    print(f'✗ {locale}/{name}: format {got} does not match English {want}')
                    failures += 1

        # 2. A missing key falls back to English — a gap, not a crash.
        missing = sorted(set(english) - set(translated))
        if missing:
            blocks = locale in BLOCKING
            mark = '✗' if blocks else '·'
            print(f'{mark} {locale}: {len(missing)} string(s) still in English'
                  f'{"" if blocks else " (advisory)"}')
            for name in missing[:15]:
                print(f'      {name}')
            if len(missing) > 15:
                print(f'      … and {len(missing) - 15} more')
            if blocks:
                failures += len(missing)
            else:
                advisory += len(missing)

    # 3. Text nobody could translate, because it never became a string.
    for where in [*typed_into_xml(), *typed_into_code()]:
        print(f'✗ typed in: {where}')
        failures += 1

    # 4. A language on offer that Android cannot find, or texts nobody can choose.
    for problem in unread_languages():
        print(f'✗ {problem}')
        failures += 1

    locales = len(list(RES.glob('values-*')))
    print(f'\n{locales} translated locale(s), {len(english)} string(s) in values/.')
    if advisory:
        print(f'{advisory} advisory gap(s) — those render in English until the '
              f'next translation pass.')
    if failures:
        print(f'✗ {failures} problem(s).')
        return 1
    print('✓ Every translation matches the English format specifiers.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
