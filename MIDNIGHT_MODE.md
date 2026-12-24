# Midnight Reading Mode (alpha.46)

In an EPUB, open Reading settings → Midnight mode. Set the mode to Automatic, choose bedtime and morning, and save. The default schedule is 22:00–07:00 local device time. Midnight is off by default until enabled. A start equal to the end disables the scheduled window. Same-day and overnight windows are supported; start is inclusive and end is exclusive.

The reader evaluates the schedule on opening, resuming, regaining focus and every 15 seconds while foregrounded and focused. No background service, exact alarm, location or network permission is needed. A schedule transition while a dialog is open is deferred until the reader regains focus. Manual Off and Always on persist until Automatic is selected again.

The EPUB page and chrome use pure black with adjustable amber/soft amber/copper ink (45–100% intensity), per-window brightness (3–100%) and a black extra-dim overlay (0–55%). The ordinary theme and brightness remain separate. Existing theme indices are untouched. The preview shows the ink and extra-dim appearance; hardware brightness applies on Save. Reader dialogs use a dark Android theme, matching custom reader panels, and reader-window brightness/dimming. When leaving the reader, no global display setting has been modified. System keyboard, selection UI, notifications and separate library/vocabulary activities are controlled outside the EPUB reader; they are not guaranteed to match the amber palette.

To recover from an uncomfortable setting, leave focused reading with a center tap, then long-press the reader Settings button to turn Midnight off and restore normal appearance. Alternatively use Exit now in Midnight settings. The reader launches against black to reduce bright startup flashes; actual WebView and system transitions require device verification.

Settings are stored locally and included in the existing backup preferences. This is a nighttime OLED comfort feature, not a claim that OLED becomes e-ink.

## Acceptance checks (issue #51)

- Set a short schedule spanning the current local time; verify auto activation and deactivation without restarting. Test midnight rollover, local time changes, resume and deferred transitions with an open dialog.
- Confirm normal theme, normal brightness and current book position are preserved when toggling.
- Test pure black and warm ink on Galaxy A55 and Tab S9, portrait and landscape, focused mode, page turns and highlights.
- Check settings, progress, notes, contents, search, Codex and Lexicon dialogs, plus keyboard and selection behavior. Verify startup/transition flashes on real devices.
- Verify emergency exit at minimum brightness, minimum ink and maximum extra dim, and after restart.
- Check backup/restore and signed upgrade. JVM tests cover schedule and palette rules; Android CI and device acceptance remain required.
