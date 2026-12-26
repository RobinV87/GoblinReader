# The Reading Den — GoblinReader design v2

The reading experience is the product. A private bookplate, an editorial reading desk, shelves and a world journal are its visual vocabulary. No storefront, engagement pressure, fabricated statistics, telemetry or external art dependencies.

## Implemented
- Phone: book-first Den with editorial typography, custom bookplate, distinct start/continue/open actions, real progress and nonduplicated shelves.
- Tablet: adaptive two-pane reading desk and collection links; rail navigation from the foundation pass.
- Library: cover-led grid, explicit selection and collapsible filters; paper/night/system shell.
- Codex: near-full-height responsive journal, pinned reading scope on normal-height devices, large serif book and profile titles, typographic entity cards, restrained tab selection, clear spoiler state; compact/large-font layouts scroll.
- Margins: reader journal naming and serif heading; Aa shortcut for reading preferences.
- Sources: clear Kavita vs SMB choices, offline-first explanation.
- Existing storage, reader engine, sync, spoiler cutoff and wikiSnapshot rules remain authoritative. No new data path is introduced.

## Before merge
- CI: compile, lint, unit tests, instrumented backup/settings tests.
- A55 and Tab S9: capture actual home, grid/list, Codex overview/profile, Margins, Sources, EPUB and comic controls in paper/night/Midnight.
- Exercise focus, swipe, locators, preview return, search/notes, entity discovery/creation, scope missing and whole-book reveal; verify no future content under shield.
- Test keyboard, landscape, large font and TalkBack; check tab state, scroll, real cover proportions, import, SMB/Kavita and GoblinSync.
- Motion, richer theme previews, relationship visualization, all deeper native screens and release polish remain subject to device review. Do not equate implementation with validated design.
