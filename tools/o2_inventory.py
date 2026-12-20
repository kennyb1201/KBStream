#!/usr/bin/env python3
"""Inventory candidate UI copy literals for Batch O2.

Walks app/src/main/java/**/*.kt, captures literal-bearing UI shapes, classifies
each site into an O2 category, proposes string resource keys, and writes a
deterministic JSON manifest. No source files are modified by this script.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import xml.etree.ElementTree as ET
from collections import Counter, defaultdict
from pathlib import Path

UI_PARAMS = {
    "text", "contentDescription", "title", "label", "subtitle", "hint",
    "placeholder", "message", "description", "prompt", "emptyText",
    "actionLabel", "confirmLabel", "dismissLabel", "heading", "body",
    "caption", "summary", "detail", "errorMessage", "status", "badge",
    "cta", "buttonLabel", "firstLabel", "secondLabel", "includeLabel",
    "excludeLabel", "selectedLabel", "unselectedLabel",
}

PLAYER_FILE_HINTS = (
    "NativePlayerActivity", "MpvPlayerActivity", "ExternalPlayerActivity",
    "Player", "Playback", "Notification", "Widget", "TileService",
)
CANVAS_FILE_HINTS = ("GuideGridView", "Heatmap", "Chart")
AREA_RULES = (
    ("settings", ("/ui/settings/", "SettingsScreen", "Settings")),
    ("guide", ("/ui/guide/", "GuideScreen", "GuideGrid", "Guide")),
    ("sports", ("SportsHub", "Sports")),
    ("addons", ("/ui/addons/", "Addons", "CatalogBuilder", "HomeManager", "HomeManagerDialog")),
    ("detail", ("/ui/detail/", "DetailScreen", "Detail")),
    ("profiles", ("/ui/profiles/", "ProfileEdit", "ProfilePicker", "Profile")),
    ("onboarding", ("Onboarding",)),
    ("bingecat", ("BingeCat",)),
    ("public_lists", ("PublicLists",)),
    ("simkl", ("Simkl",)),
    ("trakt", ("Trakt",)),
    ("sync", ("/ui/sync/", "Sync")),
    ("remote", ("Remote",)),
    ("search", ("Search", "Picker")),
    ("library", ("Library",)),
    ("home", ("/ui/home/", "Home", "Spotlight", "CatalogGrid")),
    ("actor", ("Actor",)),
    ("player", ("/ui/player/", "Player", "Mpv", "NativePlayer", "ExternalPlayer")),
    ("settings", ("Settings",)),
)
ALLOWLIST_LOGGERS = (
    "Log.", "GuideTrace", "Timber.", "println(", "printStackTrace",
    "Log.d(", "Log.e(", "Log.w(", "Log.i(",
)


def strip_comments_and_collect_strings(source: str):
    """Return (masked_source, string_tokens).

    masked_source has comments removed and string contents kept; token records
    carry start/end offsets, line number, raw flag, and decoded-ish text.
    """
    out = list(source)
    tokens = []
    i = 0
    n = len(source)
    line = 1
    while i < n:
        c = source[i]
        if c == "\n":
            line += 1
            i += 1
            continue
        if c == "/" and i + 1 < n and source[i + 1] == "/":
            j = source.find("\n", i)
            if j < 0:
                j = n
            for k in range(i, j):
                out[k] = " "
            i = j
            continue
        if c == "/" and i + 1 < n and source[i + 1] == "*":
            j = source.find("*/", i + 2)
            if j < 0:
                j = n - 2
            for k in range(i, min(n, j + 2)):
                if out[k] != "\n":
                    out[k] = " "
            line += source.count("\n", i, min(n, j + 2))
            i = min(n, j + 2)
            continue
        if c == '"':
            raw = source.startswith('"""', i)
            start = i
            start_line = line
            i += 3 if raw else 1
            buf = []
            while i < n:
                if raw and source.startswith('"""', i):
                    i += 3
                    break
                if not raw and source[i] == '"':
                    i += 1
                    break
                ch = source[i]
                if not raw and ch == "\\" and i + 1 < n:
                    buf.append(source[i:i + 2])
                    if source[i + 1] == "\n":
                        line += 1
                    i += 2
                    continue
                if ch == "\n":
                    line += 1
                buf.append(ch)
                i += 1
            text = "".join(buf)
            tokens.append({
                "start": start,
                "end": i,
                "line": start_line,
                "text": text,
                "raw": raw,
            })
            # Mask the literal body so context regexes see just quotes.
            for k in range(start, min(i, n)):
                if out[k] != "\n":
                    out[k] = " "
            if start < n:
                out[start] = '"'
            if i - 1 < n and i - 1 > start:
                out[i - 1] = '"'
            continue
        i += 1
    return "".join(out), tokens


def enclosing_function(source_lines, line_no):
    for idx in range(line_no - 1, -1, -1):
        line = source_lines[idx]
        m = re.search(r"\bfun\s+(?:[A-Za-z_]\w*\.)?([A-Za-z_]\w*)\s*\(", line)
        if m:
            return m.group(1)
        m = re.search(r"\bclass\s+([A-Za-z_]\w*)", line)
        if m:
            return m.group(1)
    return "<top-level>"


def area_for(rel: str, function: str) -> str:
    haystack = rel + " " + function
    for area, needles in AREA_RULES:
        if any(n in haystack for n in needles):
            return area
    return "app"


def key_slug(literal: str, is_format: bool) -> str:
    if is_format:
        literal = re.sub(r"\$\{[^}]*\}|\$[A-Za-z_]\w*", " value ", literal)
    literal = literal.lower().replace("'", "")
    literal = re.sub(r"[^a-z0-9]+", "_", literal)
    literal = re.sub(r"_+", "_", literal).strip("_")
    words = literal.split("_") if literal else []
    if not words:
        return "copy"
    slug = "_".join(words[:7])
    if len(slug) > 56:
        slug = slug[:56].rstrip("_")
    return slug


def looks_like_log_context(masked_lines, line_idx, function):
    line = masked_lines[line_idx] if line_idx < len(masked_lines) else ""
    if any(tag in line for tag in ALLOWLIST_LOGGERS):
        return True
    if re.search(
        r"(?:^|_)(?:log|logs|logging|trace|debug|diagnostic)(?:_|$)", function
    ):
        return True
    return any(x in function for x in ("GuideTrace", "Debug", "Diagnostic"))


def android_unescape(value: str) -> str:
    value = value.replace("\\'", "'").replace('\\"', '"')
    value = value.replace("\\n", "\n").replace("\\t", "\t")
    value = value.replace("\\\\", "\\")
    return value


def load_existing_strings(root: Path):
    values = defaultdict(list)
    path = root / "app/src/main/res/values/strings.xml"
    if not path.exists():
        return values
    tree = ET.parse(path)
    for elem in tree.getroot():
        if elem.tag == "string" and elem.attrib.get("name"):
            values[android_unescape(elem.text or "")].append(elem.attrib["name"])
    return values


def build_manifest(root: Path):
    java_root = root / "app/src/main/java"
    existing_by_value = load_existing_strings(root)
    reserved_existing = {
        name for names in existing_by_value.values() for name in names
    }
    used_new_keys = {}
    sites = []

    for path in sorted(java_root.rglob("*.kt")):
        rel = path.relative_to(root).as_posix()
        source = path.read_text(encoding="utf-8")
        masked, tokens = strip_comments_and_collect_strings(source)
        source_lines = source.splitlines()
        masked_lines = masked.splitlines()
        for token in tokens:
            literal = token["text"]
            if not literal.strip():
                continue
            if token["raw"]:
                literal_for_lookup = literal
            else:
                literal_for_lookup = literal
            start = token["start"]
            prefix = masked[max(0, start - 240):start]
            line_no = token["line"]
            # Shape match against the text directly before the literal.
            shape = None
            param = None
            m = re.search(r"\bText\s*\(\s*(?:text\s*=\s*)?$", prefix)
            if m:
                shape = "Text"
            elif re.search(r"\bcontentDescription\s*=\s*$", prefix):
                shape = "contentDescription"
            else:
                m = re.search(r"(?<![A-Za-z0-9_])([A-Za-z_]\w*)\s*=\s*$", prefix)
                if m and m.group(1) in UI_PARAMS:
                    param = m.group(1)
                    shape = f"named:{param}"
                elif re.search(r"\b(?:showToast|toast|snackbar)\s*\(\s*$", prefix, re.I):
                    shape = "toast"
                elif re.search(r"Toast\.makeText\s*\([^;]*,\s*$", prefix):
                    shape = "toast"
                elif re.search(r"\.setText\s*\(\s*$", prefix):
                    shape = "setText"
            if not shape:
                continue

            function = enclosing_function(source_lines, line_no)
            line_idx = line_no - 1
            current_line = source_lines[line_idx] if line_idx < len(source_lines) else ""
            # Skip obvious non-visible or debug-only shapes.
            before_on_line = current_line[:max(0, start - (source.rfind("\n", 0, start) + 1))]
            if any(tag in before_on_line for tag in ("import ", "@file:", "@Suppress(", "@OptIn(")):
                continue
            if any(tag in before_on_line for tag in ALLOWLIST_LOGGERS):
                continue

            is_format = (not token["raw"] and re.search(r"(?<!\\)\$", literal) is not None)
            after_pos = token["end"]
            after = masked[after_pos:after_pos + 80]
            before_nonspace = prefix.rstrip()
            if before_nonspace.endswith("+"):
                is_format = True
            if re.match(r"\s*\+", after):
                is_format = True
            plural = False
            nearby = "\n".join(source_lines[max(0, line_idx - 2):min(len(source_lines), line_idx + 2)])
            if re.search(r"\bif\s*\([^)]*(?:==|!=)\s*1\b", nearby) or re.search(
                r"\bif\s*\([^)]*\.size\s*==\s*1\b", nearby
            ):
                plural = True

            category = "AUTO"
            reason = None
            ambiguous = False
            note = None
            if literal == "KBSTREAM":
                category = "ALLOWLIST"
                reason = "brand wordmark"
            elif looks_like_log_context(masked_lines, line_idx, function):
                category = "ALLOWLIST"
                reason = "log or diagnostics literal"
            elif shape in ("contentDescription",):
                category = "PLAYER_NOTIFICATION_WIDGET_A11Y"
            elif any(h in rel for h in PLAYER_FILE_HINTS):
                category = "PLAYER_NOTIFICATION_WIDGET_A11Y"
            elif any(h in rel or h in function for h in CANVAS_FILE_HINTS):
                category = "CANVAS"
            elif plural:
                category = "PLURAL"
            elif is_format:
                category = "FORMAT"

            if shape.startswith("named:") and not any(
                h in rel for h in ("ui/",)
            ):
                ambiguous = True
                note = "named UI parameter outside ui/ directory; review"
            if not re.search(r"[A-Za-z]", literal) and category == "AUTO":
                category = "ALLOWLIST"
                reason = "symbol-only display glyph"

            area = area_for(rel, function)
            group_literal = literal
            normalized_literal = re.sub(r"\s+", " ", group_literal)
            duplicate_group = hashlib.sha1(
                f"{category}|{normalized_literal}".encode("utf-8")
            ).hexdigest()[:10]

            existing_key = None
            if category in ("AUTO", "FORMAT", "PLURAL", "CANVAS"):
                names = existing_by_value.get(literal, [])
                if len(names) == 1:
                    existing_key = names[0]
                elif len(names) > 1:
                    existing_key = sorted(names)[0]
                    ambiguous = True
                    note = "literal matches multiple existing resources; review reuse"

            proposed_key = existing_key
            if proposed_key:
                duplicate_group = f"existing:{existing_key}"
                reuse = "existing"
            else:
                reuse = "new"
                base = f"{area}_{key_slug(literal, is_format)}"
                if base in reserved_existing or (
                    base in used_new_keys and used_new_keys[base] != literal
                ):
                    suffix = 2
                    candidate = f"{base}_{suffix}"
                    while candidate in reserved_existing or (
                        candidate in used_new_keys and used_new_keys[candidate] != literal
                    ):
                        suffix += 1
                        candidate = f"{base}_{suffix}"
                    base = candidate
                elif base in used_new_keys and used_new_keys[base] == literal:
                    reuse = "reused-new"
                used_new_keys[base] = literal
                proposed_key = base
                if reuse != "reused-new":
                    reuse = "new"

            sites.append({
                "file": rel,
                "line": line_no,
                "function": function,
                "shape": shape,
                "literal": literal,
                "category": category,
                "proposed_key": proposed_key,
                "key_status": reuse,
                "duplicate_group": duplicate_group,
                "ambiguous": ambiguous,
                "reason": reason or note,
            })

    by_category = Counter(s["category"] for s in sites)
    by_file = Counter(s["file"] for s in sites)
    file_categories = defaultdict(Counter)
    for s in sites:
        file_categories[s["file"]][s["category"]] += 1
    groups = defaultdict(list)
    for s in sites:
        groups[s["duplicate_group"]].append(s)
    duplicate_groups = [
        {
            "id": gid,
            "literal": members[0]["literal"],
            "category": members[0]["category"],
            "count": len(members),
            "files": sorted({m["file"] for m in members}),
            "proposed_key": members[0]["proposed_key"],
        }
        for gid, members in sorted(groups.items())
        if len(members) > 1
    ]
    manifest = {
        "tool": "tools/o2_inventory.py",
        "root": "app/src/main/java/**/*.kt",
        "totals": {
            "candidates": len(sites),
            "by_category": dict(sorted(by_category.items())),
            "files_with_candidates": len(by_file),
            "unique_copy_groups": len(groups),
            "collapsed_duplicates": len(sites) - len(groups),
            "duplicate_groups": len(duplicate_groups),
            "ambiguous": sum(1 for s in sites if s["ambiguous"]),
        },
        "categories": {
            "AUTO": "plain literal UI copy; codemod may rewrite",
            "FORMAT": "interpolation or concatenation; manual format string",
            "PLURAL": "count-bearing English plural logic; manual plurals resource",
            "CANVAS": "drawText / guide-cell / chart canvas copy; manual resolution",
            "PLAYER_NOTIFICATION_WIDGET_A11Y": "player, notification, widget, menu or a11y surface",
            "ALLOWLIST": "never extract; see reason on each site",
        },
        "by_file": [
            {
                "file": f,
                "count": c,
                "by_category": dict(sorted(file_categories[f].items())),
            }
            for f, c in sorted(by_file.items(), key=lambda kv: (-kv[1], kv[0]))
        ],
        "duplicate_groups": duplicate_groups,
        "sites": sorted(sites, key=lambda s: (s["file"], s["line"])),
    }
    return manifest


def print_totals(manifest):
    t = manifest["totals"]
    print(f"candidates: {t['candidates']}")
    print("by category:")
    for k, v in t["by_category"].items():
        print(f"  {k}: {v}")
    print(f"files with candidates: {t['files_with_candidates']}")
    print(f"unique copy groups: {t['unique_copy_groups']}")
    print(f"collapsed duplicates: {t['collapsed_duplicates']}")
    print(f"duplicate groups: {t['duplicate_groups']}")
    print(f"ambiguous: {t['ambiguous']}")
    print("top files:")
    for row in manifest["by_file"][:15]:
        print(f"  {row['count']:4d}  {row['file']}")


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
    print_totals(manifest)
    print(f"wrote {args.output}")


if __name__ == "__main__":
    main()
