#!/usr/bin/env python3
"""Every text of the app exists in every language it offers.

check-localization.py                 the catalog on its own
check-localization.py <DerivedData>   and against the texts the compiler found in the code
"""
import json, pathlib, re, sys

root = pathlib.Path(__file__).resolve().parent.parent
catalog = json.loads((root / 'Resources/Localizable.xcstrings').read_text())
strings = catalog['strings']
offered = re.findall(r'\("(\w+)", "[^"]+"\)', re.search(r'static let all.*?\n    \]', (root / 'SozoTV/AppLanguage.swift').read_text(), re.S)[0])
languages = [code for code in offered if code != catalog['sourceLanguage']]
problems = []


def specifiers(text):
    """{1: 'lld', 2: '@'}: what each argument is, wherever the sentence puts it."""
    found = re.findall(r'%(?:(\d+)\$)?(lld|@|%)', text)
    return {int(at or number + 1): kind for number, (at, kind) in enumerate(f for f in found if f[1] != '%')}


def values(node):
    if 'stringUnit' in node:
        unit = node['stringUnit']
        return [unit['value'] if unit['state'] == 'translated' else '']
    return [value for forms in node.get('variations', {}).values() for form in forms.values() for value in values(form)]


assert len(languages) > 8, offered
for key, entry in strings.items():
    translations = entry.get('localizations', {})
    for language in languages:
        texts = values(translations.get(language, {}))
        if not texts or not all(text.strip() for text in texts):
            problems.append(f'{language}: no translation of {key!r}')
        problems += [f'{language}: {text!r} does not take the values of {key!r}' for text in texts if specifiers(text) != specifiers(key)]
    problems += [f'{language}: {key!r} is translated, but the app does not offer it' for language in translations if language not in offered]

if len(sys.argv) > 1:
    found = set()
    for file in pathlib.Path(sys.argv[1]).glob('Build/Intermediates.noindex/SozoTV.build/*/SozoTV.build/Objects-normal/*/*.stringsdata'):
        for table in json.loads(file.read_text()).get('tables', {}).values():
            found |= {item['key'] for item in table}
    if not found:
        sys.exit('No texts found: build with SWIFT_EMIT_LOC_STRINGS first')
    problems += [f'In the code, not in the catalog: {key!r}' for key in sorted(found - strings.keys())]
    problems += [f'In the catalog, not in the code: {key!r}' for key in sorted(strings.keys() - found)]

if problems:
    sys.exit('\n'.join(problems))
print(f'PASS: {len(strings)} texts in {len(offered)} languages')
