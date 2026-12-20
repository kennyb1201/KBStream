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
    "Log.", "GuideTrace", "UiFrameTrace", "FrameTrace", "TrackFocusSteps",
    "TrackScrollFrames", "Timber.", "println(", "printStackTrace",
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
                # Conditional branches inside a UI argument or Text(...).
                cond = masked[max(0, start - 320):start]
                m = re.search(
                    r"(?<![A-Za-z0-9_])([A-Za-z_]\w*)\s*=\s*(?:if|when)\b",
                    cond,
                )
                if m and m.group(1) in UI_PARAMS:
                    param = m.group(1)
                    shape = f"named:{param}"
                elif re.search(r"\bText\s*\([^;]*\b(?:if|when)\b", cond):
                    shape = "Text"
                elif re.search(
                    r"\bif\s*\([^)]*(?:==|!=)\s*1\b", cond
                ) and "Text(" in cond:
                    shape = "Text"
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


def kotlin_unescape(text: str, raw: bool) -> str:
    if raw:
        return text
    out = []
    i = 0
    while i < len(text):
        ch = text[i]
        if ch == "\\" and i + 1 < len(text):
            nxt = text[i + 1]
            mapping = {"n": "\n", "t": "\t", "r": "\r", "\\": "\\", '"': '"', "'": "'", "$": "$"}
            if nxt in mapping:
                out.append(mapping[nxt])
                i += 2
                continue
            if nxt == "u" and i + 5 < len(text):
                try:
                    out.append(chr(int(text[i + 2:i + 6], 16)))
                    i += 6
                    continue
                except ValueError:
                    pass
            out.append(nxt)
            i += 2
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def has_interpolation(text: str, raw: bool) -> bool:
    if raw:
        return "$" in text
    return re.search(r"(?<!\\)\$", text) is not None


def android_xml_escape(value: str) -> str:
    value = value.replace("\\", "\\\\")
    value = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    value = value.replace("\n", "\\n").replace("\t", "\\t")
    value = value.replace("'", "\\'").replace('"', '\\"')
    value = value.replace("%", "%%")
    if value != value.strip():
        value = f'"{value}"'
    return value


NONCOMPOSABLE_LAMBDA_RE = re.compile(
    r"(?:\b(?:on[A-Z]\w*|remember|rememberSaveable|LaunchedEffect|DisposableEffect|"
    r"produceState|derivedStateOf|snapshotFlow|clickable|pointerInput)\s*(?:\([^)]*\))?\s*"
    r"|\bwithContext\s*\([^)]*\)\s*|\.launch\s*(?:\([^)]*\))?\s*)=\s*$"
)
NONCOMPOSABLE_SIMPLE_RE = re.compile(
    r"(?:\b(?:LaunchedEffect|DisposableEffect|remember|rememberSaveable|derivedStateOf|"
    r"produceState|snapshotFlow)\s*(?:\([^)]*\))?\s*|"
    r"\.(?:launch)\s*(?:\([^)]*\))?\s*|\bpointerInput\s*\([^)]*\)\s*|\bclickable\s*\([^)]*\)\s*)$"
)


def brace_pairs(masked: str):
    stack = []
    pairs = []
    for idx, ch in enumerate(masked):
        if ch == "{":
            stack.append(idx)
        elif ch == "}" and stack:
            pairs.append((stack.pop(), idx))
    return pairs


def build_ranges(source: str, masked: str):
    lines = masked.splitlines(keepends=True)
    line_starts = []
    pos = 0
    for line in lines:
        line_starts.append(pos)
        pos += len(line)

    def line_index_at(offset):
        lo, hi = 0, len(line_starts) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if line_starts[mid] <= offset:
                lo = mid
            else:
                hi = mid - 1
        return lo

    functions = []
    noncomposable = []
    for open_pos, close_pos in brace_pairs(masked):
        pre = masked[max(0, open_pos - 280):open_pos]
        line_idx = line_index_at(open_pos)
        current_line = lines[line_idx] if line_idx < len(lines) else ""
        before_brace = pre.split("\n")[-1]
        is_noncomp = False
        if NONCOMPOSABLE_LAMBDA_RE.search(before_brace) or NONCOMPOSABLE_LAMBDA_RE.search(pre.split("\n")[-2] if pre.count("\n") >= 2 else ""):
            is_noncomp = True
        if NONCOMPOSABLE_SIMPLE_RE.search(before_brace):
            is_noncomp = True
        window_start = max(0, open_pos - 2600)
        window = masked[window_start:open_pos]
        fn_matches = list(re.finditer(
            r"\bfun\s+(?:[A-Za-z_]\w*\.)*([A-Za-z_]\w*)\s*\(", window
        ))
        for fn_match in reversed(fn_matches):
            abs_open_paren = window_start + fn_match.end() - 1
            depth = 0
            close_paren = -1
            j = abs_open_paren
            while j < open_pos:
                if masked[j] == "(":
                    depth += 1
                elif masked[j] == ")":
                    depth -= 1
                    if depth == 0:
                        close_paren = j
                        break
                j += 1
            if close_paren < 0:
                continue
            tail = masked[close_paren + 1:open_pos]
            if "{" in tail or "}" in tail or len(tail) > 300:
                continue
            decl_start = window_start + fn_match.start()
            decl_line = line_index_at(decl_start)
            composed = False
            for back in range(0, 8):
                if decl_line - back < 0:
                    break
                if "@Composable" in lines[decl_line - back]:
                    composed = True
                    break
                if back > 0 and lines[decl_line - back].strip() and not lines[decl_line - back].lstrip().startswith("@"):
                    break
            functions.append((decl_start, open_pos, close_pos, composed))
            if not composed:
                is_noncomp = True
            break
        if is_noncomp:
            noncomposable.append((open_pos, close_pos))
    return functions, noncomposable


def function_has_context(source: str, functions, open_pos, token_pos):
    enclosing = [f for f in functions if f[1] < token_pos < f[2]]
    for decl_start, f_open, f_close, _ in sorted(enclosing, key=lambda f: f[1], reverse=True):
        decl_prefix = source[max(0, decl_start - 300):f_open]
        if "val context = LocalContext.current" in source[decl_start:token_pos]:
            return True
        if re.search(r"\bcontext\s*:\s*(?:android\.content\.)?Context\b", decl_prefix):
            return True
    return False


def apply_file_batch(root: Path, target: str, dry_run: bool, report_path: str | None):
    manifest = build_manifest(root)
    matches = [f for f in manifest["by_file"] if f["file"].endswith(target)]
    if len(matches) != 1:
        raise SystemExit(f"expected one file for {target}, got {len(matches)}")
    rel = matches[0]["file"]
    path = root / rel
    source = path.read_text(encoding="utf-8")
    masked, tokens = strip_comments_and_collect_strings(source)
    token_by_start = {t["start"]: i for i, t in enumerate(tokens)}
    functions, noncomp_ranges = build_ranges(source, masked)

    xml_path = root / "app/src/main/res/values/strings.xml"
    xml = xml_path.read_text(encoding="utf-8")
    existing_values = load_existing_strings(root)
    xml_values = {}
    for elem in ET.parse(xml_path).getroot():
        if elem.tag == "string" and elem.attrib.get("name"):
            xml_values[elem.attrib["name"]] = android_unescape(elem.text or "")

    sites = [s for s in manifest["sites"] if s["file"] == rel]
    planned = []
    deferred = []
    added_keys = []
    added_values = {}
    reused_keys = []

    for site in sites:
        line_no = site["line"]
        literal = site["literal"]
        if site["category"] == "ALLOWLIST":
            continue
        if site["category"] in ("PLURAL", "CANVAS", "PLAYER_NOTIFICATION_WIDGET_A11Y"):
            deferred.append({**site, "defer_reason": f"manual {site['category']} bucket"})
            continue
        candidates = [t for t in tokens if t["line"] == line_no and t["text"] == literal]
        if not candidates:
            deferred.append({**site, "defer_reason": "token not located"})
            continue
        first_idx = token_by_start.get(candidates[0]["start"])
        if first_idx is None:
            deferred.append({**site, "defer_reason": "token index missing"})
            continue
        chain = [tokens[first_idx]]
        # Extend forward over literal + literal concatenations.
        idx = first_idx
        while idx + 1 < len(tokens):
            between = masked[tokens[idx]["end"]:tokens[idx + 1]["start"]]
            if re.fullmatch(r"\s*\+\s*", between):
                chain.append(tokens[idx + 1])
                idx += 1
            else:
                break
        # Extend backward too (site starts at first literal normally).
        while first_idx > 0:
            between = masked[tokens[first_idx - 1]["end"]:tokens[first_idx]["start"]]
            if re.fullmatch(r"\s*\+\s*", between):
                chain.insert(0, tokens[first_idx - 1])
                first_idx -= 1
            else:
                break
        if any(has_interpolation(t["text"], t["raw"]) for t in chain):
            deferred.append({**site, "defer_reason": "interpolation requires format resource"})
            continue
        value = "".join(kotlin_unescape(t["text"], t["raw"]) for t in chain)
        start_pos = chain[0]["start"]
        end_pos = chain[-1]["end"]
        # Pure string chains are AUTO copy even when inventory flagged FORMAT.
        if site["category"] == "FORMAT" and len(chain) == 1:
            deferred.append({**site, "defer_reason": "format expression"})
            continue
        # Reuse an existing exact-value key when unique.
        key = None
        same_keys = existing_values.get(value, [])
        if len(same_keys) == 1:
            key = same_keys[0]
        elif same_keys:
            key = sorted(same_keys)[0]
        if key is None:
            if literal in added_values or value in added_values:
                key = added_values.get(value)
            else:
                area = area_for(rel, site["function"])
                base = f"{area}_{key_slug(value, False)}"
                candidate = base
                suffix = 2
                while candidate in xml_values or candidate in added_keys:
                    if xml_values.get(candidate) == value:
                        break
                    candidate = f"{base}_{suffix}"
                    suffix += 1
                key = candidate
                added_keys.append(key)
                added_values[value] = key
        else:
            if key not in reused_keys:
                reused_keys.append(key)

        if site["shape"] == "Text":
            expr = f"stringResource(R.string.{key})"
        elif site["shape"] == "contentDescription" or site["shape"].startswith("named:") or site["shape"] in ("setText",):
            in_noncomp = any(a < start_pos < b for a, b in noncomp_ranges)
            if in_noncomp:
                if function_has_context(source, functions, start_pos, start_pos):
                    expr = f"context.getString(R.string.{key})"
                else:
                    deferred.append({**site, "defer_reason": "non-composable context lacks context"})
                    continue
            else:
                expr = f"stringResource(R.string.{key})"
        elif site["shape"] == "toast":
            expr = f"context.getString(R.string.{key})"
        else:
            deferred.append({**site, "defer_reason": f"unsupported shape {site['shape']}"})
            continue
        planned.append({
            "site": site,
            "key": key,
            "value": value,
            "start": start_pos,
            "end": end_pos,
            "expr": expr,
        })

    # Drop duplicate planned edits at the same range (conditional token capture).
    unique_planned = {}
    for p in planned:
        unique_planned[(p["start"], p["end"])] = p
    planned = sorted(unique_planned.values(), key=lambda p: p["start"], reverse=True)

    new_source = source
    for p in planned:
        new_source = new_source[:p["start"]] + p["expr"] + new_source[p["end"]:]

    need_string_resource = any("stringResource(" in p["expr"] for p in planned)
    need_r = any("R.string." in p["expr"] for p in planned)
    if need_string_resource and "import androidx.compose.ui.res.stringResource" not in new_source:
        anchor = re.search(r"^import androidx\.compose\.ui\..*$", new_source, re.M)
        line = "import androidx.compose.ui.res.stringResource\n"
        if anchor:
            new_source = new_source[:anchor.start()] + line + new_source[anchor.start():]
        else:
            pkg = re.search(r"^package .*\n", new_source, re.M)
            new_source = new_source[:pkg.end()] + "\n" + line + new_source[pkg.end():]
    if need_r and "import com.kennyb1201.kbstream.R\n" not in new_source:
        anchor = re.search(r"^import com\.kennyb1201\.kbstream\..*$", new_source, re.M)
        line = "import com.kennyb1201.kbstream.R\n"
        if anchor:
            new_source = new_source[:anchor.start()] + line + new_source[anchor.start():]
        else:
            pkg = re.search(r"^package .*\n", new_source, re.M)
            new_source = new_source[:pkg.end()] + "\n" + line + new_source[pkg.end():]

    keys_to_add = []
    seen = set()
    for p in sorted(planned, key=lambda x: (x["key"], x["start"])):
        k = p["key"]
        if k in seen:
            continue
        seen.add(k)
        if k in xml_values:
            continue
        keys_to_add.append((k, p["value"]))

    new_xml = xml
    if keys_to_add:
        lines = ["", f"    <!-- Batch O2: {rel.split('/')[-1]} -->"]
        for k, v in keys_to_add:
            lines.append(f'    <string name="{k}">{android_xml_escape(v)}</string>')
        block = "\n".join(lines) + "\n"
        new_xml = xml.replace("</resources>", block + "</resources>")

    report = {
        "file": rel,
        "dry_run": dry_run,
        "candidates_before": len(sites),
        "candidates_after": len(sites) - len(planned),
        "rewritten_sites": len(planned),
        "keys_added": len(keys_to_add),
        "keys_reused": len(reused_keys),
        "added_keys": [k for k, _ in keys_to_add],
        "reused_keys": reused_keys,
        "deferred": [
            {
                "line": d.get("line"),
                "category": d.get("category"),
                "shape": d.get("shape"),
                "literal": d.get("literal"),
                "reason": d.get("defer_reason"),
            }
            for d in deferred
        ],
    }
    if report_path:
        rp = Path(report_path)
        if not rp.is_absolute():
            rp = root / rp
        rp.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if not dry_run:
        path.write_text(new_source, encoding="utf-8")
        xml_path.write_text(new_xml, encoding="utf-8")
    print(json.dumps({
        "file": rel,
        "dry_run": dry_run,
        "candidates_before": report["candidates_before"],
        "candidates_after": report["candidates_after"],
        "rewritten_sites": report["rewritten_sites"],
        "keys_added": report["keys_added"],
        "keys_reused": report["keys_reused"],
        "deferred": len(report["deferred"]),
    }, ensure_ascii=False, indent=2))
    return report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default=".")
    parser.add_argument("--output", default="tools/o2_manifest.json")
    parser.add_argument("--apply-file", default=None)
    parser.add_argument("--report", default=None)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    root = Path(args.root).resolve()
    if args.apply_file:
        apply_file_batch(root, args.apply_file, args.dry_run, args.report)
        return
    manifest = build_manifest(root)
    out = root / args.output
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print_totals(manifest)
    print(f"wrote {args.output}")


if __name__ == "__main__":
    main()
