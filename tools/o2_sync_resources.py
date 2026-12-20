#!/usr/bin/env python3
"""Add/normalize O2 string resources in values, es, de and ja (parity)."""
from __future__ import annotations

import html
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path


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
    root = Path(".").resolve()
    res = root / "app/src/main/res"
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
    lang_old = {lang: parse(res / f"values-{lang}/strings.xml") for lang in ("es", "de", "ja")}
    old_by_value = {}
    for k, v in en_old.items():
        if k in entries:
            continue
        old_by_value.setdefault(v, k)

    missing = []
    for key, value in entries.items():
        if value in translations:
            langs = translations[value]
        elif key in translations:
            langs = translations[key]
        else:
            twin = old_by_value.get(value)
            if twin:
                langs = [lang_old[l].get(twin, value) for l in ("es", "de", "ja")]
            else:
                langs = [value, value, value]
                missing.append((key, value))
        replace_entry(res / "values/strings.xml", key, value)
        for idx, lang in enumerate(("es", "de", "ja")):
            replace_entry(res / f"values-{lang}/strings.xml", key, langs[idx])

    # Remove the unused internal animation key from all languages.
    for lang_path in [res / "values/strings.xml"] + [res / f"values-{l}/strings.xml" for l in ("es", "de", "ja")]:
        p = lang_path.read_text(encoding="utf-8")
        p = re.sub(r'^[ \t]*<string name="app_mobilenavicon_1_value">.*?</string>\r?\n?', "", p, flags=re.M)
        lang_path.write_text(p, encoding="utf-8")

    print(json.dumps({"entries": len(entries), "missing_translations": missing}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
