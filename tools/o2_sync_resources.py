#!/usr/bin/env python3
"""Add/normalize O2 string resources for any target locale list (parity)."""
from __future__ import annotations

import argparse
import html
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

DEFAULT_LOCALES = ("es", "de", "ja")

# Required CLDR cardinal categories per language; extend as locales flip FULL.
CLDR_CATEGORIES = {
    "en": {"one", "other"}, "es": {"one", "other"}, "de": {"one", "other"},
    "ja": {"other"}, "ko": {"other"}, "zh-Hans": {"other"}, "zh-Hant": {"other"},
    "th": {"other"}, "vi": {"other"}, "id": {"other"}, "ms": {"other"},
    "fr": {"one", "other"}, "it": {"one", "other"}, "pt": {"one", "other"},
    "nl": {"one", "other"}, "sv": {"one", "other"}, "da": {"one", "other"},
    "fi": {"one", "other"}, "el": {"one", "other"}, "tr": {"one", "other"},
    "hi": {"one", "other"}, "bn": {"one", "other"}, "ta": {"one", "other"},
    "te": {"one", "other"}, "mr": {"one", "other"}, "pa": {"one", "other"},
    "ml": {"one", "other"}, "kn": {"one", "other"}, "fil": {"one", "other"},
    "ro": {"one", "few", "other"},
    "ru": {"one", "few", "many", "other"}, "uk": {"one", "few", "many", "other"},
    "pl": {"one", "few", "many", "other"}, "cs": {"one", "few", "many", "other"},
    "he": {"one", "two", "many", "other"},
    "ar": {"zero", "one", "two", "few", "many", "other"},
    "ur": {"zero", "one", "two", "few", "many", "other"},
    "fa": {"one", "other"},
}

PLACEHOLDER = re.compile(r"%(?:\d+\$)?[a-zA-Z%]")


def placeholders(value: str) -> list[str]:
    return sorted(x for x in PLACEHOLDER.findall(value) if x != "%%")


def validate_plural_categories(locale: str, plural_quantities: dict[str, set[str]]) -> list[str]:
    want = CLDR_CATEGORIES.get(locale)
    if not want:
        return []
    return sorted(
        f"{name}: expected {sorted(want)}, got {sorted(got)}"
        for name, got in plural_quantities.items()
        if got != want
    )


def xml_escape(value: str) -> str:
    value = value.replace("\\", "\\\\")
    value = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    value = value.replace("\n", "\\n").replace("\t", "\\t")
    value = value.replace("'", "\\'").replace('"', '\\"')
    if value != value.strip():
        value = f'"{value}"'
    return value


def unescape(text: str) -> str:
    text = text.replace("\\'", "'").replace('\\"', '"')
    text = text.replace("\\n", "\n").replace("\\t", "\t")
    text = text.replace("\\\\", "\\")
    return text


def parse(path: Path):
    root = ET.parse(path).getroot()
    vals = {}
    for elem in root:
        if elem.tag == "string" and elem.attrib.get("name"):
            vals[elem.attrib["name"]] = unescape(elem.text or "")
    return vals


def replace_entry(path: Path, key: str, value: str):
    p = path.read_text(encoding="utf-8")
    escaped = xml_escape(value)
    entry = f'    <string name="{key}">{escaped}</string>'
    pat = re.compile(rf'^[ \t]*<string name="{re.escape(key)}">.*?</string>[ \t]*$', re.M)
    if pat.search(p):
        p = pat.sub(lambda _: entry, p, count=1)
    else:
        p = p.replace("</resources>", entry + "\n</resources>")
    path.write_text(p, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--locales", default=",".join(DEFAULT_LOCALES))
    parser.add_argument("--root", default=".")
    parser.add_argument("--migrate-store", action="store_true")
    args = parser.parse_args()
    locales = tuple(x.strip() for x in args.locales.split(",") if x.strip())
    root = Path(args.root).resolve()
    res = root / "app/src/main/res"
    if args.migrate_store:
        tpath = root / "tools/o2_translations.json"
        raw = json.loads(tpath.read_text(encoding="utf-8"))
        legacy = ("es", "de", "ja")
        migrated = {}
        for key, value in raw.items():
            if isinstance(value, list):
                migrated[key] = {legacy[i]: value[i] for i in range(min(len(legacy), len(value)))}
            else:
                migrated[key] = value
        tpath.write_text(json.dumps(migrated, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"migrated_store_entries": len(migrated)}))
        return
    entries = {}
    new_path = root / "tools/o2_new_keys.json"
    if new_path.exists():
        for item in json.loads(new_path.read_text()):
            if item["key"] == "app_mobilenavicon_1_value":
                continue
            entries[item["key"]] = item["value"]
    for item in json.loads((root / "tools/o2_extra_keys.json").read_text()):
        entries[item["key"]] = item["value"]
    translations = {}
    tpath = root / "tools/o2_translations.json"
    if tpath.exists():
        translations = json.loads(tpath.read_text())

    # Load pre-existing translations for exact values to reuse when available.
    en_old = parse(res / "values/strings.xml")
    lang_old = {
        lang: parse(res / f"values-{lang}/strings.xml")
        for lang in locales if (res / f"values-{lang}/strings.xml").exists()
    }
    old_by_value = {}
    for k, v in en_old.items():
        if k in entries:
            continue
        old_by_value.setdefault(v, k)

    def lookup(raw, lang: str, default: str) -> tuple[str, bool]:
        if isinstance(raw, dict):
            if lang in raw:
                return raw[lang], False
            return default, True
        names = ("es", "de", "ja")
        if lang in names:
            return raw[names.index(lang)], False
        return default, True

    missing = []
    placeholder_mismatches = []
    for key, value in entries.items():
        source = translations.get(value)
        if source is None:
            source = translations.get(key)
        replace_entry(res / "values/strings.xml", key, value)
        for lang in locales:
            target = res / f"values-{lang}/strings.xml"
            if source is not None:
                translated, unresolved = lookup(source, lang, value)
            else:
                twin = old_by_value.get(value)
                if twin:
                    translated = lang_old.get(lang, {}).get(twin, value)
                    unresolved = False
                else:
                    translated, unresolved = value, True
            if unresolved:
                missing.append((key, value, lang))
            if placeholders(translated) != placeholders(value):
                placeholder_mismatches.append((lang, key, placeholders(value), placeholders(translated)))
            replace_entry(target, key, translated)

    # Remove the unused internal animation key from all languages.
    for lang_path in [res / "values/strings.xml"] + [res / f"values-{l}/strings.xml" for l in locales]:
        p = lang_path.read_text(encoding="utf-8")
        p = re.sub(r'^[ \t]*<string name="app_mobilenavicon_1_value">.*?</string>\r?\n?', "", p, flags=re.M)
        lang_path.write_text(p, encoding="utf-8")

    print(json.dumps({
        "entries": len(entries),
        "locales": locales,
        "missing_translations": missing,
        "placeholder_mismatches": placeholder_mismatches,
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
