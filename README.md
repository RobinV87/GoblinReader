# GoblinReader

Offline-first Android reading app for EPUB books, with future comic and manga support. Independent of BookGoblin; optional GoblinEngine integration later.

## Roadmap
- [ ] Phase 1: Android foundation, DRM-free EPUB 2/3 import and rendering, navigation, persistence and CI.
- [ ] Phase 2: Library, metadata, covers, sorting and search.
- [ ] Phase 3: Typography, themes, pagination, tablet layouts and accessibility.
- [ ] Phase 4: Bookmarks, highlights and stable reading locators.
- [ ] Phase 5: Optional GoblinEngine and BookGoblin integration, portable backups.
- [ ] Phase 6: Comics and manga (CBZ, CBR, fixed-layout EPUB; evaluate PDF), zoom, spreads, RTL, vertical scrolling, prefetch and bounded image cache.
- [ ] Phase 7: Release hardening.

## Principles
No accounts, tracking or mandatory network access. User-owned files. Android Storage Access Framework. Prefer a maintained EPUB engine such as Readium Kotlin after dependency validation. Separate publication storage, reading state and rendering so comics can use a dedicated renderer. Never execute untrusted publication scripts or allow unsolicited network requests.

## Status
Experimental Android foundation on Phase 1 branch. See PHASE1.md for outstanding acceptance criteria.
