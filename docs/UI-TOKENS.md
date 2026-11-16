# UI tokens (from web v27, `reference/solidsketch_v27.html`)

Extracted by grep (CSS lines 8–70, keep-prompt 11701, fit-all 8179). One Compose theme (`SsTheme`) must carry exactly these.

## Colors
| Token | Light | Dark |
|---|---|---|
| bg | #EEF1F5 | #1C1E23 |
| panel | rgba(255,255,255,.92) | rgba(34,37,44,.94) |
| panel2 (hint pill) | rgba(255,255,255,.80) | rgba(34,37,44,.82) |
| fg | #1A1D24 | #EEF0F4 |
| muted | #5B6270 | #A2A9B6 |
| chip | #E2E6EC | #2F333C |
| chipFg | #1A1D24 | #EEF0F4 |
| chipSel = accent | #2F6FED | #5C9EED |
| chipSelFg | #FFFFFF | #0E1420 |
| border | rgba(0,0,0,.08) | rgba(255,255,255,.08) |
| toast / toastFg | #1A1D24 / #FFF | #EEF0F4 / #1A1D24 |
| snaptip bg | #2B3140 (text #FFF) | same |
| live label border | #2F6FED | |

## Shape and shadow
| Element | Radius | Border | Shadow |
|---|---|---|---|
| top bar `.bar` | 16 | 1 border | 0 4 18 rgba(0,0,0,.12), blur 8 |
| bottom panel `#panel` | 16 | 1 border | same |
| hint pill `#hint` | 999 | 1 border | none (blur 8) |
| chip | 999 | 1 border | none |
| menu `#menu` | 12 (min w 190, pad 6) | 1 border | 0 8 30 rgba(0,0,0,.25) |
| menu item | 8 | none | none |
| toast | 12 | none | none |
| value button `.slider .val` | 8 | none | none |
| number field `.slider input.num` | 8 | 1 accent | none |
| fil/dim/gizmo labels | 7 (dim 6) | 1.5 #2F6FED | none |
| dialog `.card` / input | 10 (input) | 1 border | |

## Spacing and size (CSS px = dp)
- Safe-area top + 8 above bar; side margin 10; max width 720, centered.
- Bar: padding 6/6/6/14, gap 4. Icon button 40×40, glyph 18. Text button 14/600, padding 8×10, radius 10, color accent (disabled muted, 50 % opacity).
- Title: "SolidSketch" 15/700, engine line 11 muted. Count 12 muted.
- Panel: padding 12×14, gap 8. Row: gap 6, wraps. Note text 12 muted.
- Chip: 13.5/500, padding 9×14 (height about 38). Tools strip: gap 6, horizontal scroll, no scrollbar.
- Hint pill: 12.5, padding 6×14, max width 92 vw, centered text.
- Slider label row 13; value button 600, padding 2×10. Range accent = accent.
- Toast: top safe+72, padding 10×16, 13.5, slides down 10 px, fade.
- Fit all: top 84, 14/600, padding 7×14, accent text, shown only when the view is lost.
- Keypad (fillet/dims): RADIUS label, 7 8 9 ± / 4 5 6 / 1 2 3 / . 0 C, tall green ✓ (spec from the owner's video; CSS not in the file, built by JS).

## Fonts
- UI: system sans (-apple-system, Segoe UI, Roboto) → Android `FontFamily.Default` (Roboto).
- Numbers and on-canvas labels: monospace 600 / 12.5 → `FontFamily.Monospace`.
- Sizes used: 11, 12, 12.5, 13, 13.5, 14, 15, 18.

## Icons (text glyphs in web, no icon font)
Undo / Redo (text), 🗑 delete, ⋮ more, ▴ ▾ fold, ⌃ options, ⚙ gear. Native keeps the same glyphs (no vector icon set).

## Rules
- Buttons are text on a transparent ground; chips carry the selection (filled accent).
- Panels float over the 3D view with a translucent panel color; the view stays visible.
- Touch target: native keeps at least 48 dp tap area (CLAUDE.md) even where the web look is 38–40 (invisible padding, same look).
