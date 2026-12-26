# Reading room: GoblinReader design direction

GoblinReader is the place to read, BookGoblin is the place to catalogue physical and digital collections, GoblinEngine owns shared capabilities and data. Local sources and offline reading remain first class; no new dependencies, telemetry or accounts.

## Implemented in this pass
- Cover-led home, one resume CTA, distinct in-progress and additional shelves, loading and empty states.
- Paper/Night/System library appearance, independent of EPUB paper and Midnight; night remains default.
- Phone bottom navigation, tablet rail at 720dp, stable navigation tags, Sources before Settings.
- Collapsible library filters, explicit selection mode, compact cover actions, progress and empty states.
- Direct theme/font choice and grouped reader settings; comic chrome uses dark reading-room palette.
- Correct import-to-open flow (previous busy guard prevented opening).

## Review gates
- Verify phone at 320/360/411dp and Tab S9 portrait/landscape, enlarged system font, TalkBack and dark/light system bars.
- Resume EPUB and comics; verify locator/page, focus center tap, swipes, zoom, Midnight brightness and original paper preferences.
- Check empty/loading/error, search, folder creation and bulk selection, grid/list/compact, import and removal.
- Verify SMB/Kavita and standalone/engine sync navigation, local ZIP restore, BookGoblin bridge, personal/Living Codex and spoiler limits; no engine or storage behavior is intended to change.
- Future visual work: Sources connection flow, native dialog family (Codex, notes, vocabulary), full comic settings, screen captures and accessibility audit. Do not call this a finished redesign until these are reviewed on a device.
