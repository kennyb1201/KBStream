#!/usr/bin/env python3
"""O2 finish codemod: rewrite UI literals in the detector's shapes to string resources.

Handles named `text=`, `label=`, `title=`, `placeholder=`, `contentDescription=`
arguments, `Text("...")` / `Text(text = "...")` (including multiline), simple
string concatenations, `$var` / `${expr}` interpolation and `.format(...)`.
Whole-file edits; deterministic keys. Writes es/de/ja parity entries.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import o2_inventory as inv  # noqa: E402

PARAMS = ("text", "label", "title", "placeholder", "contentDescription")

INTERNAL_DATA_FILES = (
    "data/bingecat/",
    "data/trackers/",
    "data/reporting/",
)
INTERNAL_LITERAL_RE = re.compile(r"^[a-z][A-Za-z0-9_.-]*$")
INTERNAL_LABEL_CONTEXT = (
    "TrackScrollFrames(",
    "TrackFocusSteps(",
    "UiFrameTrace.",
    "rememberInfiniteTransition(",
)
ACTIVITY_RE = re.compile(
    r"\bclass\s+\w+[^\n{]*:\s*[^\n{]*(?:ComponentActivity|AppCompatActivity|Activity|Service|BroadcastReceiver|AppWidgetProvider)"
)


def kotlin_unescape_keep_interp(text: str, raw: bool) -> str:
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


def split_template(value: str):
    """Return (format_value, [arg expressions]) for a Kotlin string body.

    Uses %1$s-style placeholders. Returns None for a complex template.
    """
    args = []
    pieces = []
    i = 0
    n = len(value)
    while i < n:
        ch = value[i]
        if ch != "$":
            if ch == "%":
                pieces.append("%%")
            else:
                pieces.append(ch)
            i += 1
            continue
        if i + 1 < n:
            if value[i + 1] == "{":
                depth = 1
                j = i + 2
                quote = None
                while j < n and depth > 0:
                    c = value[j]
                    if quote:
                        if c == "\\":
                            j += 2
                            continue
                        if c == quote:
                            quote = None
                    elif c in ('"', "'"):
                        quote = c
                    elif c == "{":
                        depth += 1
                    elif c == "}":
                        depth -= 1
                    j += 1
                if depth != 0:
                    return None
                expr = value[i + 2:j - 1].strip()
                if not expr:
                    return None
                args.append(expr)
                pieces.append(f"%{len(args)}$s")
                i = j
                continue
            m = re.match(r"[A-Za-z_][A-Za-z0-9_]*", value[i + 1:])
            if m:
                args.append(m.group(0))
                pieces.append(f"%{len(args)}$s")
                i += 1 + len(m.group(0))
                continue
        # A literal dollar not starting a valid template.
        pieces.append("$")
        i += 1
    return "".join(pieces), args


def find_matching_paren(source: str, open_idx: int) -> int:
    depth = 0
    i = open_idx
    quote = None
    while i < len(source):
        c = source[i]
        if quote:
            if c == "\\":
                i += 2
                continue
            if c == quote:
                quote = None
        elif c in ('"', "'"):
            quote = c
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def format_args_to_value(value: str) -> str:
    """Turn a Java format literal into an Android positional format string."""
    out = []
    idx = 1
    i = 0
    while i < len(value):
        if value[i] == "%":
            if i + 1 < len(value) and value[i + 1] == "%":
                out.append("%%")
                i += 2
                continue
            m = re.match(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?([a-zA-Z])", value[i:])
            if m:
                spec = m.group(0)
                conv = m.group(1)
                flags = spec[1:spec.rfind(conv)]
                flags = re.sub(r"^\d+\$", "", flags)
                out.append(f"%{idx}${flags}{conv}")
                idx += 1
                i += len(spec)
                continue
            out.append("%%")
            i += 1
            continue
        out.append(value[i])
        i += 1
    return "".join(out)


def lookup_existing(root: Path):
    values = {}
    xml_path = root / "app/src/main/res/values/strings.xml"
    for elem in ET.parse(xml_path).getroot():
        if elem.tag == "string" and elem.attrib.get("name"):
            values.setdefault(inv.android_unescape(elem.text or ""), []).append(elem.attrib["name"])
    existing_names = {n for ns in values.values() for n in ns}
    return values, existing_names


def add_string(path: Path, key: str, value: str):
    xml = path.read_text(encoding="utf-8")
    escaped = inv.android_xml_escape(value)
    entry = f'    <string name="{key}">{escaped}</string>\n'
    if f'name="{key}"' in xml:
        return
    xml = xml.replace("</resources>", entry + "</resources>")
    path.write_text(xml, encoding="utf-8")


def translation_for(value: str, existing: dict):
    """Return (es, de, ja). Filled from existing parity when the key existed."""
    return existing.get("es") or value, existing.get("de") or value, existing.get("ja") or value


def load_lang_values(root: Path, lang: str):
    path = root / f"app/src/main/res/values-{lang}/strings.xml"
    if not path.exists():
        return {}
    res = {}
    for elem in ET.parse(path).getroot():
        if elem.tag == "string" and elem.attrib.get("name"):
            res[elem.attrib["name"]] = inv.android_unescape(elem.text or "")
    return res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=".")
    ap.add_argument("--apply", action="store_true")
    ap.add_argument("--limit", default=None)
    args = ap.parse_args()
    root = Path(args.root).resolve()
    res_dir = root / "app/src/main/res"
    xml_path = res_dir / "values/strings.xml"
    existing_values, existing_names = lookup_existing(root)
    added = {}
    used_keys = set(existing_names)
    reports = []

    files = sorted((root / "app/src/main/java").rglob("*.kt"))
    if args.limit:
        files = [p for p in files if p.name == args.limit]

    for path in files:
        rel = path.relative_to(root).as_posix()
        source = path.read_text(encoding="utf-8")
        masked, tokens = inv.strip_comments_and_collect_strings(source)
        if not tokens:
            continue
        functions, noncomp_ranges = inv.build_ranges(source, masked)
        is_activity_file = bool(ACTIVITY_RE.search(source))
        edits = []
        i = 0
        while i < len(tokens):
            token = tokens[i]
            literal = token["text"]
            if token["raw"] or not literal.strip() or not re.search(r"[A-Za-z]", literal):
                i += 1
                continue
            start = token["start"]
            prefix = masked[max(0, start - 500):start]
            # Local declaration `val text =` is not a UI argument.
            if re.search(r"\b(?:val|var)\s+(?:text|label|title|placeholder|contentDescription)\s*=\s*$", prefix):
                i += 1
                continue
            shape = None
            param = None
            if re.search(r"\bText\s*\(\s*(?:text\s*=\s*)?$", prefix):
                shape = "Text"
            else:
                m = re.search(r"(?<![A-Za-z0-9_])(text|label|title|placeholder|contentDescription)\s*=\s*$", prefix)
                if m:
                    param = m.group(1)
                    shape = f"named:{param}"
            if not shape:
                i += 1
                continue
            # Skip continuation tokens; the chain starts at the first literal.
            prev_between = ""
            if i > 0:
                prev_between = masked[tokens[i - 1]["end"]:start]
            if re.fullmatch(r"\s*\+\s*", prev_between) and tokens[i - 1]["text"].strip():
                i += 1
                continue

            # Chain of literal + literal concatenations.
            chain = [i]
            end_i = i
            while end_i + 1 < len(tokens):
                between = masked[tokens[end_i]["end"]:tokens[end_i + 1]["start"]]
                if re.fullmatch(r"\s*\+\s*", between) and not tokens[end_i + 1]["raw"]:
                    chain.append(end_i + 1)
                    end_i += 1
                else:
                    break
            if any(tokens[c]["raw"] for c in chain):
                i = end_i + 1
                continue
            body_parts = [kotlin_unescape_keep_interp(tokens[c]["text"], False) for c in chain]
            # Complex template syntax with escaped quotes or nested templates is left manual.
            combined_body = "".join(body_parts)
            split = split_template(combined_body)
            if split is None:
                reports.append({"file": rel, "line": token["line"], "skip": "complex-template", "literal": literal})
                i = end_i + 1
                continue
            value, fmt_args = split
            start_pos = tokens[chain[0]]["start"]
            end_pos = tokens[chain[-1]]["end"]
            expr_args = fmt_args

            # Handle trailing `.format(...)`.
            after = source[end_pos:end_pos + 200]
            mfmt = re.match(r"\s*\.format\s*\(", after)
            if mfmt:
                open_idx = end_pos + after.find("(")
                close_idx = find_matching_paren(source, open_idx)
                if close_idx > 0:
                    fmt_actual = source[open_idx + 1:close_idx]
                    value = format_args_to_value(value.replace("%%", "%"))
                    # literal `%` in body_parts was doubled; restore non-format percent
                    expr_args = [fmt_actual.strip()] if fmt_actual.strip() else []
                    end_pos = close_idx + 1
                    shape = shape
                else:
                    reports.append({"file": rel, "line": token["line"], "skip": "format-parse", "literal": literal})
                    i = end_i + 1
                    continue

            # Decide allowlisted non-visible literals.
            display_literal = "".join(
                inv.kotlin_unescape(tokens[c]["text"], False) for c in chain
            )
            skip_reason = None
            if display_literal == "KBSTREAM":
                skip_reason = "brand wordmark"
            elif any(h in rel for h in INTERNAL_DATA_FILES) and shape == "named:label":
                skip_reason = "internal sync/history label"
            elif shape == "named:label" and INTERNAL_LITERAL_RE.match(display_literal):
                skip_reason = "internal animation/trace label"
            elif shape == "named:label" and any(ctx in prefix[-160:] for ctx in INTERNAL_LABEL_CONTEXT):
                skip_reason = "internal trace label"
            elif shape == "named:label" and "HomeLayoutRules.kt" in rel:
                skip_reason = "layout data label (localized at display)"
            elif shape == "named:title" and "HomeViewModel.kt" in rel:
                skip_reason = "guest spec data title (localized at display)"
            elif shape == "named:title" and "DetailMediaArt.kt" in rel:
                skip_reason = "media tab data title (localized at display)"
            elif shape == "named:label" and "KBFolderLayouts.kt" in rel:
                skip_reason = "folder layout data label (localized at display)"
            elif shape == "named:title" and "BingeCatPublicListsViewModel.kt" in rel:
                skip_reason = "viewmodel breadcrumb title (localized at display)"
            elif shape == "named:title" and "StreamsViewModel.kt" in rel:
                skip_reason = "direct channel stream title (localized at display)"
            if skip_reason:
                reports.append({"file": rel, "line": token["line"], "allow": skip_reason, "literal": display_literal})
                i = end_i + 1
                continue

            # Determine expression wrapper.
            in_composable = any(
                composed and open_p < start_pos < close_p
                for decl_start, open_p, close_p, composed in functions
            )
            # Non-composable nested lambdas inside a composable are still composable
            # unless they are explicitly non-composable (remember/LaunchedEffect/etc.).
            in_noncomp_lambda = any(a < start_pos < b for a, b in noncomp_ranges)
            in_fn = any(open_p < start_pos < close_p for decl_start, open_p, close_p, _ in functions)
            if in_noncomp_lambda:
                in_composable = False
            if not in_fn:
                in_composable = in_composable and False
            if in_composable:
                expr = (
                    f"stringResource(R.string.__KEY_PLACEHOLDER__, {', '.join(expr_args)})"
                    if expr_args
                    else "stringResource(R.string.__KEY_PLACEHOLDER__)"
                )
            elif is_activity_file and "import androidx.compose.runtime.Composable" not in source:
                expr = (
                    f"getString(R.string.__KEY_PLACEHOLDER__, {', '.join(expr_args)})"
                    if expr_args
                    else "getString(R.string.__KEY_PLACEHOLDER__)"
                )
            else:
                reports.append({
                    "file": rel, "line": token["line"], "skip": "no-context",
                    "shape": shape, "literal": display_literal,
                })
                i = end_i + 1
                continue

            # Reuse existing exact English value when unique, else allocate.
            key = None
            same = existing_values.get(value, [])
            if len(same) == 1:
                key = same[0]
            elif same:
                key = sorted(same)[0]

            if key is None:
                area = inv.area_for(rel, inv.enclosing_function(source.splitlines(), token["line"]))
                base = f"{area}_{inv.key_slug(value, bool(expr_args))}"
                if base in added:
                    key = added[base]["key"]
                else:
                    key = base
                    suffix = 2
                    while key in used_keys:
                        key = f"{base}_{suffix}"
                        suffix += 1
                    used_keys.add(key)
                    added[base] = {"key": key, "value": value, "file": rel}
            # Key is resolved after collection? Edits can reference key immediately.
            expr = expr.replace("__KEY_PLACEHOLDER__", key)
            edits.append({
                "start": start_pos, "end": end_pos, "expr": expr, "key": key,
                "value": value, "line": token["line"], "shape": shape,
                "literal": display_literal,
            })
            i = end_i + 1

        if not edits:
            continue
        # Dedupe identical ranges, apply from end.
        uniq = {}
        for e in edits:
            uniq[(e["start"], e["end"])] = e
        edits = sorted(uniq.values(), key=lambda e: e["start"], reverse=True)
        new_source = source
        for e in edits:
            new_source = new_source[:e["start"]] + e["expr"] + new_source[e["end"]:]
        need_sr = any("stringResource(" in e["expr"] for e in edits)
        need_r = any("R.string." in e["expr"] for e in edits)
        if need_sr and "import androidx.compose.ui.res.stringResource" not in new_source:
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
        if "stringResource(" in new_source and "import androidx.compose.ui.res.stringResource" not in new_source:
            pass
        reports.append({
            "file": rel, "rewritten": len(edits),
            "keys": sorted({e["key"] for e in edits}),
        })
        if args.apply:
            path.write_text(new_source, encoding="utf-8")

    # Collect added keys actually referenced.
    refs_by_file = {}
    for path in files:
        s = path.read_text(encoding="utf-8")
        refs_by_file[path] = s
    if args.apply:
        # Only add keys not yet in XML (some might have been reused existing).
        for base, info in sorted(added.items()):
            key, value = info["key"], info["value"]
            if f'name="{key}"' in xml_path.read_text(encoding="utf-8"):
                continue
            add_string(xml_path, key, value)
            for lang in ("es", "de", "ja"):
                add_string(res_dir / f"values-{lang}/strings.xml", key, value)
        stats = []
        for base, info in sorted(added.items()):
            stats.append(info)
        (root / "tools/o2_new_keys.json").write_text(
            json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
    print(json.dumps({
        "apply": args.apply,
        "new_keys": len(added),
        "reports": reports,
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
