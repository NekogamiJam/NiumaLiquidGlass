# Changelog

## 0.1.10

- Added a dedicated shortcut layer for hardware-style key input: `Tab`, `Alt+Down`, `Shift+Tab`, `Esc`, Enter, arrow/page navigation and Delete, plus a one-shot `Ctrl`/`Alt`/`Shift` combination row; `ABC` switches to a full letter layer while keeping the same first row.
- The layer opens from a standalone vector icon in the toolbar, immediately left of the edit button; tapping it again returns to the originating keyboard, and the bottom-left back key still returns to the main letter keyboard.
- Shortcut keys dispatch real Android key events, never text commits or Rime key bindings, so editors and terminals receive Tab and chords directly.
- One-shot modifiers clear after each chord, on editor focus changes, and when the IME hides; Tab-driven focus moves inside the same app keep the layer open.

## 0.1.8

- Physical keyboard support: `;` and `z` select the second/third candidate of the current page in the niuma_glass schema; a fold control collapses the key caps while an external full-size keyboard is attached, and restores them on detach.
- Numeric keypad redesign: a scrollable common-symbol strip sits left of the digit rows, the bottom row is a full-width `back | symbols | 0 | . | enter` row with `0` exactly centered, Enter spans the last two rows, and all digit/utility columns share exact pixel edges.
- The numeric keypad pins the engine's ascii mode, so `.` always commits an ASCII period; leaving the pad restores the previous mode.
- Toolbar order: the clipboard entry now sits immediately left of the favorites entry.
- Palette fixes: the side symbol strip, the keyboard fold button, and previously opened emoji/symbol boards now follow dark/light scheme switches immediately instead of keeping stale cached colors.

## 0.1.0

- Added Niuma code-hint candidates; remaining code hints are tappable (for example, `zt` exposes the `⊙ h` and `☯ j` continuations).
- Four-code candidates can roll over as another letter is typed, including Z-prefix candidates; selecting a hint early resolves the documented rare `zjian` fifth-letter ambiguity.
- Added symbol/number swipe-up actions, emoji-toolbar cleanup, period candidate commit behavior, and Caps Lock support.
- Added a translucent glass-style keyboard surface, candidate appearance controls, gesture editing, candidate associations, and local English completion.
- Added opt-in offline speech recognition with explicit transcript confirmation, plus staging/build tools and source contract tests.

The CodeHints 0.1.0 release was installed and tested on the authorized vivo device before this public source publication; the device's IME settings were preserved. This repository does not contain private device snapshots or serial identifiers.
