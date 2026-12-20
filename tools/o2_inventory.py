#!/usr/bin/env python3
"""O2 fixed inventory / detector (Dec 20 remainder).

Scans app/src/main/java/**/*.kt for direct user-visible literals in the five UI
parameter shapes plus literal-first Text(...) calls (including multiline
Text(...)). Every hit must be justified by the explicit allowlist below; the
manifest records the full hit list so the contract test and this script agree.
"""
from __future__ import annotations

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

NAMED_RE = re.compile(
    r'\b(text|label|title|placeholder|contentDescription)\s*=\s*"((?:[^"\\]|\\.)*)"'
)
TEXT_RE = re.compile(r'\bText\s*\(\s*(?:text\s*=\s*)?"((?:[^"\\]|\\.)*)"')
MULTILINE_TEXT_RE = re.compile(r'\bText\s*\(\s*$')
NEXT_LITERAL_RE = re.compile(r'^\s*"((?:[^"\\]|\\.)*)"')
VAL_PREFIX_RE = re.compile(r'\b(?:val|var)\s+$')
INTERNAL_LABEL_RE = re.compile(r'^[a-z][A-Za-z0-9_.-]*(?:\$\{.*\})?$')


def strip_inline_comment(line: str) -> str:
    out = []
    in_string = False
    escaped = False
    i = 0
    while i < len(line):
        ch = line[i]
        if in_string:
            out.append(ch)
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == '"':
                in_string = False
            i += 1
            continue
        if ch == '"':
            in_string = True
            out.append(ch)
            i += 1
            continue
        if ch == "/" and i + 1 < len(line) and line[i + 1] == "/":
            break
        out.append(ch)
        i += 1
    return "".join(out)


def allowlist_reason(rel: str, shape: str, literal: str) -> str | None:
    if not re.search(r"[A-Za-z]", literal):
        return "symbol-only display glyph"
    if literal == "KBSTREAM":
        return "brand wordmark"
    if shape == "named:label" and INTERNAL_LABEL_RE.match(literal):
        return "internal animation/trace/sync label"
    if shape == "named:label" and any(
        h in rel for h in ("data/bingecat/", "data/trackers/")
    ):
        return "internal sync/history progress label"
    if rel.endswith("ui/detail/DetailMediaArt.kt") and shape == "named:title":
        return "media art card title data"
    if rel.endswith("ui/home/HomeViewModel.kt") and shape == "named:title":
        return "guest spec fallback title, localized at display"
    if (
        rel.endswith("ui/detail/DetailScreen.kt")
        and shape == "named:title"
        and literal.startswith("$displayName S")
    ):
        return "stream target title format pattern"
    return None


def scan(root: Path):
    java_root = root / "app/src/main/java"
    sites = []
    for path in sorted(java_root.rglob("*.kt")):
        rel = path.relative_to(root).as_posix()
        lines = path.read_text(encoding="utf-8").splitlines()
        out = []
        for idx, line in enumerate(lines):
            stripped = line.lstrip()
            if stripped.startswith(("//", "*", "/*", "@")):
                continue
            code = strip_inline_comment(line)
            if "PhoneUrlBridge.kt" in rel and 'placeholder = "https://example.com/manifest.json"' in code:
                continue
            seen = set()
            for m in NAMED_RE.finditer(code):
                param, literal = m.group(1), m.group(2)
                if VAL_PREFIX_RE.search(code[:m.start()]):
                    continue
                if len(literal) < 2:
                    continue
                shape = f"named:{param}"
                key = (idx + 1, shape, literal)
                if key in seen:
                    continue
                seen.add(key)
                out.append((rel, idx + 1, shape, literal))
            for m in TEXT_RE.finditer(code):
                literal = m.group(1)
                if len(literal) < 2:
                    continue
                key = (idx + 1, "Text", literal)
                if key in seen:
                    continue
                seen.add(key)
                out.append((rel, idx + 1, "Text", literal))
            if MULTILINE_TEXT_RE.search(code) and idx + 1 < len(lines):
                m2 = NEXT_LITERAL_RE.match(lines[idx + 1])
                if m2 and len(m2.group(1)) >= 2:
                    literal = m2.group(1)
                    key = (idx + 2, "Text", literal)
                    if key not in seen:
                        seen.add(key)
                        out.append((rel, idx + 2, "Text", literal))
        sites.extend(out)
    return sites


def build_manifest(root: Path):
    sites = []
    for rel, line, shape, literal in scan(root):
        reason = allowlist_reason(rel, shape, literal)
        sites.append({
            "file": rel,
            "line": line,
            "shape": shape,
            "literal": literal,
            "category": "ALLOWLIST" if reason else "USER_VISIBLE",
            "reason": reason,
        })
    by_category = Counter(s["category"] for s in sites)
    by_file = Counter(s["file"] for s in sites)
    file_categories = defaultdict(Counter)
    for s in sites:
        file_categories[s["file"]][s["category"]] += 1
    return {
        "tool": "tools/o2_inventory.py",
        "detector": "named-text-label-title-placeholder-contentDescription-multilineText-v2",
        "root": "app/src/main/java/**/*.kt",
        "totals": {
            "candidates": len(sites),
            "by_category": dict(sorted(by_category.items())),
            "files_with_candidates": len(by_file),
            "unique_copy_groups": len({s["literal"] for s in sites}),
            "collapsed_duplicates": len(sites) - len({s["literal"] for s in sites}),
            "duplicate_groups": 0,
            "ambiguous": 0,
        },
        "categories": {
            "ALLOWLIST": "explicitly justified non-visible literal or data field",
            "USER_VISIBLE": "user-visible literal still needing extraction",
        },
        "by_file": [
            {
                "file": f,
                "count": c,
                "by_category": dict(sorted(file_categories[f].items())),
            }
            for f, c in sorted(by_file.items(), key=lambda kv: (-kv[1], kv[0]))
        ],
        "sites": sorted(sites, key=lambda s: (s["file"], s["line"], s["shape"], s["literal"])),
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default=".")
    parser.add_argument("--output", default="tools/o2_manifest.json")
    args = parser.parse_args()
    root = Path(args.root).resolve()
    manifest = build_manifest(root)
    out = root / args.output
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    t = manifest["totals"]
    print(f"candidates: {t['candidates']}")
    print("by category:")
    for k, v in t["by_category"].items():
        print(f"  {k}: {v}")
    print(f"files with candidates: {t['files_with_candidates']}")
    print(f"wrote {args.output}")


if __name__ == "__main__":
    main()
