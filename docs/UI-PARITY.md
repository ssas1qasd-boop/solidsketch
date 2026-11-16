# UI parity: native vs web v27 (phase 2, status before applying the theme)

| Part | Web v27 | Native now | Fix in the theme |
|---|---|---|---|
| Theme | CSS variables, light + dark | `MaterialTheme(lightColorScheme())`, light only, colors inline | `SsTheme` with the token table, light + dark (follows system) |
| Panel | translucent, radius 16, 1 px border, shadow 0 4 18 | `Surface` tonalElevation 3 dp, Material medium shape | `SsPanel` |
| Top bar | one floating bar: title + engine, count, Undo, Redo, 🗑, ⋮ | custom top row | `SsTopBar` |
| Buttons | text buttons (accent, 14/600) and chips (999 radius, 13.5/500) | Material `Button` / `OutlinedButton` | `SsChip`, `SsTextButton` |
| Tool strip | scrolling chips, selected = accent fill | `ToolButton` Material buttons | `SsChip` row |
| Hint | pill, 12.5, translucent | plain text / card | `SsHint` |
| Slider | label left, value button right, accent track | Material slider | `SsSlider` |
| Number entry | value button → inline field; keypad in fillet | `BendField` (text field) | `SsNumberPad` (needed by 8.2b) |
| Toast | dark pill, radius 12, slides from top | Android Toast / snackbar | `SsToast` |
| Menu ⋮ | popup radius 12, shadow, 10 items | Material dropdown | `SsMenu` |
| Dark mode | yes | no | included |

Differences that stay by decision: touch targets at least 48 dp (CLAUDE.md), native file pickers, no Ctrl shortcuts.
This table is updated after the mockup is approved and again at 8.2c (screenshots APK vs web).

## Applied (phase 2, APK `dist/solidsketch-m8.2t-theme-2026-11-16-arm64.apk`)
Done: `SsTheme.kt` (tokens, Material colors/shapes/typography from them, so dialogs, menu, slider inherit), `SsChip`, `SsTextButton`, `SsPanel`, `SsHint`, `SsTopBar`.
Layout now as web: top bar (title, count, Undo, Redo, delete, menu), panel above the tool strip at the bottom. Status readout and toast use the tokens.
Still different: dark theme (tokens listed, not wired; the GL canvas is light), keypad and fillet UI (8.2b), hint pill not yet used (native shows hints elsewhere), icons are text glyphs (same as web).
