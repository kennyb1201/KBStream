# Inter font subset (F15)

The four bundled static Inter files (`inter_regular.ttf`, `inter_medium.ttf`,
`inter_semibold.ttf`, `inter_bold.ttf`) were full font files: 1.67 MB together,
80.6% of Android `res` bytes. They are now subset to the scripts and symbols
the English-first UI draws, saving about 840 KB of resources per APK.

## Kept Unicode ranges

| Range | Contents |
| --- | --- |
| `U+0020-007E` | Basic Latin (ASCII letters, digits, punctuation) |
| `U+00A0-024F` | Latin-1 Supplement, Latin Extended-A and Latin Extended-B (é, ñ, …) |
| `U+02B0-02FF` | Spacing Modifier Letters |
| `U+2000-206F` | General Punctuation (—, ’, “, ”, •, …, ‹, ›) |
| `U+20A0-20CF` | Currency Symbols (€, £, ¥) |
| `U+2070-209F` | Superscripts and Subscripts (⁴) |
| `U+2190-21FF` | Arrows (→, ↓, ↔, ⇄) |
| `U+2200-22FF` | Mathematical Operators (−, ∞, ≈, ≠, ≤, ≥) |
| `U+2300-23FF` | Miscellaneous Technical (media symbols) |
| `U+25A0-25FF` | Geometric Shapes (▲, ▼, ◀, ▶) |
| `U+2600-26FF` | Miscellaneous Symbols (★, ♪, ♫, ⚠) |
| `U+2700-27BF` | Dingbats (✓, ❤) |
| `U+FE00-FE0F` | Variation Selectors (❤️, ⚠️) |

Every unsupported script (Greek, Cyrillic, CJK, Arabic, emoji, …) falls back to
the Android system font, which was already the behaviour for glyphs Inter did
not contain. Layout features (`--layout-features='*'`), glyph names, cmap
variants and the `.notdef` outline are retained so shaping, kerning and missing
glyph boxes are unchanged.

## Regenerate

```sh
python3 -m pip install fonttools
python3 scripts/subset_inter_fonts.py
python3 scripts/subset_inter_fonts.py --check
```

`--check` verifies that every weight contains the acceptance sample
`é ñ — ’ ★` and the UI symbols `· … → ✓ ♪ ≈ ≤ ≥ ❤`. Commit the four rewritten
TTFs with any range change. The OFL licence stays in
`app/src/main/assets/fonts/OFL.txt`; the font family names and weights in
`ui/theme/Theme.kt` are unchanged.

## Acceptance checks

- Screenshot review of Settings, Home, Detail and the player in all four weights
  (`Regular`, `Medium`, `SemiBold`, `Bold`): no tofu for `é`, `ñ`, `—`, `’`,
  `★` or the other kept symbols.
- Weight/outline appearance is unchanged for kept characters: the subset only
  removes unused glyphs; it does not redraw or re-encode them.
- Release APK `res` bytes drop by the font delta (measured in the F15 build-size
  table). The visual screenshot check requires a device/emulator, so it is
  reviewed when the release build is captured.
