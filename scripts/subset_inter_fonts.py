#!/usr/bin/env python3
"""Subset the bundled Inter statics to Latin + UI punctuation/symbols (F15).

The four full Inter statics were 1.67 MB, 80.6% of Android res bytes. The app
is English-first and any character outside these ranges already falls back to
the system font. Run this after changing the ranges, then commit the four TTFs:

    python3 -m pip install fonttools
    python3 scripts/subset_inter_fonts.py
    python3 scripts/subset_inter_fonts.py --check

See docs/inter_font_subset.md for the glyph ranges and acceptance checks.
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FONT_DIR = ROOT / "app/src/main/res/font"
WEIGHTS = ("regular", "medium", "semibold", "bold")

# Latin + Latin Extended (A/B), spacing modifiers, general punctuation,
# currency, superscripts, arrows, math, technical/media symbols, geometric
# shapes, misc symbols, dingbats and variation selectors.
UNICODE_RANGES = (
    "U+0020-007E",
    "U+00A0-024F",
    "U+02B0-02FF",
    "U+2000-206F",
    "U+20A0-20CF",
    "U+2070-209F",
    "U+2190-21FF",
    "U+2200-22FF",
    "U+2300-23FF",
    "U+25A0-25FF",
    "U+2600-26FF",
    "U+2700-27BF",
    "U+FE00-FE0F",
)
UNICODES = ",".join(UNICODE_RANGES)

# The acceptance sample from the spec plus the UI symbols the app draws as text.
REQUIRED = "éñ—’★·…→✓♪≈≤≥❤"


def find_pyftsubset() -> str:
    found = shutil.which("pyftsubset")
    if not found:
        candidate = Path.home() / ".local/bin/pyftsubset"
        if candidate.is_file():
            found = str(candidate)
    if not found:
        sys.exit("pyftsubset not found: python3 -m pip install fonttools")
    return found


def subset() -> None:
    pyftsubset = find_pyftsubset()
    for weight in WEIGHTS:
        path = FONT_DIR / f"inter_{weight}.ttf"
        if not path.is_file():
            sys.exit(f"missing font: {path}")
        before = path.stat().st_size
        fd, tmp = tempfile.mkstemp(suffix=".ttf", dir=str(FONT_DIR))
        os.close(fd)
        try:
            subprocess.run(
                [
                    pyftsubset,
                    str(path),
                    f"--unicodes={UNICODES}",
                    "--layout-features=*",
                    "--glyph-names",
                    "--symbol-cmap",
                    "--legacy-cmap",
                    "--notdef-glyph",
                    "--notdef-outline",
                    "--recommended-glyphs",
                    "--name-IDs=*",
                    "--name-legacy",
                    "--name-languages=*",
                    "--drop-tables+=DSIG",
                    f"--output-file={tmp}",
                ],
                check=True,
            )
            os.replace(tmp, path)
            os.chmod(path, 0o644)
        finally:
            if os.path.exists(tmp):
                os.unlink(tmp)
        after = path.stat().st_size
        print(f"{path.name}: {before} -> {after} bytes")


def check() -> None:
    from fontTools.ttLib import TTFont

    total = 0
    for weight in WEIGHTS:
        path = FONT_DIR / f"inter_{weight}.ttf"
        font = TTFont(path)
        cmap = font.getBestCmap()
        missing = [ch for ch in REQUIRED if ord(ch) not in cmap]
        if missing:
            sys.exit(f"{path.name} missing required glyphs: {''.join(missing)}")
        total += path.stat().st_size
        print(f"{path.name}: {path.stat().st_size} bytes, {len(cmap)} codepoints")
    print(f"total {total} bytes")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify only, no rewrite")
    args = parser.parse_args()
    check() if args.check else subset()


if __name__ == "__main__":
    main()
