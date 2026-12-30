# Comic and manga reader — dedicated engine, phase 1

EPUB and comics have separate reading paths. Phase 1 extracts the comic page engine from Compose without changing existing navigation, preferences, or formats.

## Supported features
- CBZ and existing RAR4 CBR conversion; RAR5 requires conversion to CBZ.
- Single, automatic landscape spread, manual spread and continuous vertical scrolling.
- Fixed page groups make forward/back navigation reversible. Separate first page is configurable. ComicInfo DoublePage declarations display alone; Manga=YesAndRightToLeft supplies the initial RTL preference. Existing per-book choices take precedence.
- RTL reverses displayed pair order and swipe/tap direction, not archive numbering. Previous/Next always follow the reading sequence.
- Fit-screen or fit-width, pinch zoom, double-tap zoom and bounded panning using decoded image proportions.
- Existing GoblinPaper color modes, thumbnails, bookmarks and brightness options.
- Open comic and page anchor survive recreation; page navigation and settings remain local.
- Backup exports bookmark arrays explicitly and restores validated per-book comic options, keeping existing preferences when present.

## Bounds and limitations
The decoder caps input per page at 24 MiB, source dimensions at 100,000 pixels per axis, and sampled output at 6 million pixels / normally 3072 pixels per axis (up to 4096 for eligible zoom detail requests). Paired pages use a lower resolution. The total bitmap cache adapts to heap class (8–48 MiB), with one eighth reserved for thumbnails. A lazy ZIP session is reused while a comic is open; bounded two-pass stream decoding avoids buffering whole encoded images. Decoding is serialized, and both pages of the next spread are eligible for prefetch when the reading cache has room. Prefetch does not evict existing cached pages. The budget limits cache residency, not all live bitmap or decoder memory. Low memory triggers one reduced-resolution attempt; a failed page can be retried. These bounds do not guarantee absence of OOM on every device. Original import/archive size limits are unchanged.

Double-page detection is based on available ComicInfo metadata, not visual detection. Existing CBR conversion does not preserve ComicInfo metadata. Long webtoon strips can be downsampled and lose detail. No PDF, automatic panel navigation, or new fixed-layout EPUB engine is included. Spread progress displays the visible range, while saved progress anchors the selected page rather than the last visible page.

## Acceptance
- Import CBZ and RAR4 CBR; verify natural ordering and damaged page recovery. Check Kavita/SMB download and reopening.
- Read single/spread/RTL; check cover and final page behavior, explicit jump, backwards navigation, orientation change, restart and reading position.
- Scroll naturally without snap-back; jump from slider and thumbnails, including final page.
- Check fit width, pinch zoom, panning, controls, bookmarks, brightness restoration and portrait/landscape on phone and tablet.
- Restore backup to a clean install; verify comic settings and bookmarks.
- Check large image memory pressure and archive limits. JVM tests exercise grouping, reading order, sampling, pan bounds and metadata. Android CI and physical device checks are required. Phase 1 also tests cache budgeting, spread prefetch planning and the bounded stream. Open and close comics repeatedly, browse thumbnails, and quickly change pages to exercise cancellation and ZIP session cleanup. Compare responsiveness on large CBZ files and RAR4-converted comics; no measured performance claim is made before device testing.

## Phase 2 — Smart navigation
- Enabled by default for paged comic modes, with an independent per-comic opt-out under Comic controls. Existing tap/swipe switches still apply. The setting is included in backups.
- Center tap always reveals or hides controls. Edge taps walk the zoomed image viewport with 15% overlap, left-to-right or right-to-left, then down a row; they change reading groups only at the end of the artwork. This is geometric navigation, not panel detection.
- Horizontal swipes beginning at a relevant image edge can advance the artwork. A swipe that merely pans to an edge does not change pages. Free drag and pinch remain available.
- Fit-width pages start at the top when going forward and at the bottom when going backward once image dimensions are known. Scroll mode is unchanged. Existing zoom reset on page changes is retained.
- Test phone and tablet, portrait and landscape, manga, fit width, zoom, spreads, end pages, edge taps/swipes, and opt-out. JVM tests cover viewport steps and boundaries; physical gesture testing is still needed.

## Phase 3 — Zoom and image fit
- Pinch and double-tap zoom preserve the artwork point under the gesture, subject to pan bounds. Zoom remains 1–5x and resets between reading groups.
- Paged modes offer Fit Page, Fit Width and Fit Height, with a quick cycling button and explicit settings. Old width preferences migrate automatically; new preferences are included in backups. Mixed-aspect spreads use the actual fitted page dimensions. Extreme canvas dimensions are bounded to avoid Compose constraint failures. Continuous scroll retains its previous fit-width behavior.
- Optional enhanced detail upgrades a single page after sustained zoom (250 ms at 1.8x or above) on devices with at least a 32 MiB comic cache budget. It keeps the old bitmap displayed during the request, retains the upgraded resolution until changing reading groups, and does not raise the six-million-pixel limit or cache budget. Temporary live bitmap memory can increase; OOM fallback remains available. Not every source image benefits, and this is not tiled full-resolution rendering.
- Verify zoom around small off-center speech bubbles, pinch with moving centroid, all fit modes, mixed aspect ratios, rotation, RTL, old preferences and restore, and detail upgrades on eligible hardware. CI and physical testing remain required.

## Phase 4 — Artwork-first comic interface
- Comics open with controls hidden. A one-time center-tap hint introduces immersive mode; the top bar includes an explicit hide action. Android system bars stay immersive during the reading session and can be revealed transiently by system gestures; exiting restores them. This avoids resizing artwork when toggling reader chrome.
- Dedicated dark comic toolbar, accessible outline actions, responsive navigation and fit controls, visible spread progress, and explicit zoom reset. Scrubbing previews a page number; the actual page jump occurs on release, not for each slider tick.
- Responsive page browser includes current-page highlighting, lazy thumbnails, bookmark filtering, and validated one-based direct page entry. Selecting a page returns to artwork. Settings use the existing GoblinReader grouped settings components with comic-specific layout, navigation, artwork and bookmarks sections.
- Test phone/tablet, portrait/landscape, enlarged font, talkback, system back, one-time hint, thumbnail jump, bookmark filter, slider release, and zoom retention when toggling chrome. JVM tests and instrumented Compose tests added; device validation and CI still required. No release version change in this PR.

## Phase 5 — Comic shelf and issue order
- Library → Comics opens a cover-led comic collection using existing library data. Series cards show issue count and completed count; issues default to numerical series order. Continue resumes an in-progress issue or opens the first unread issue in the current filtered shelf.
- ComicInfo series, issue and positive volume metadata are read from CBZ. Missing series/issue can be inferred from explicit #/Issue notation or zero-padded trailing numbers; a parenthesized year separates inferred runs. Manual edits override guesses. Unknown issues remain accessible; filename inference is heuristic. RAR4 conversion still does not preserve ComicInfo; filenames may provide fallback metadata.
- At the final visible page/spread, controls offer the next available local issue when the series/run and numbers are unambiguous. Opening it explicitly saves the last page and resumes the next issue. No silent advances or downloads; duplicate issue numbers suppress ambiguous navigation. Gaps may exist.
- Test library filters, metadata overrides, series volumes, filenames, resume and next issue across local comics, final spreads and standalone issues. JVM tests added; CI and device testing pending. No new dependencies or version bump.

## Phase 6 — Kavita streaming (initial integration)
- Connect using a Kavita auth key and select Stream comic from a browsed chapter. Validate chapter-info before opening (image/archive formats only). Reuse the same comic renderer and memory cache; image requests use authenticated headers and the documented apiKey query parameter for compatibility, with redirects disabled. The server may log query credentials; use a trusted HTTPS server and a revocable auth key. No credentials are persisted by this change.
- Fetch encoded pages on demand, cache up to 64 MiB per live stream in the app-private Android cache, with 24 MiB per-page limit and existing decoded pixel caps. Thumbnail requests may download a full encoded page. Temporary download space can exceed the resident cache cap by one page. Session files are removed on normal reader close; OS cache can remain after abrupt termination. Cached pages can be reread during a temporary outage; reopening offline is not supported. Download & read remains the durable offline option.
- Streamed titles do not enter the local bookshelf. Local progress uses a separate opaque server/auth-key/chapter identity; remote position is read at opening unless local changes are unsynced. The reader controls offer explicit Sync position to Kavita; no automatic server writes. Sync failure retains local progress. No automatic mark-finished or conflict reconciliation. Reconnecting is required after activity/process recreation and when returning to the existing server browser. Password-mode downloads remain available; streaming requires auth key.
- API contracts: Kavita Reader/chapter-info, Reader/image, Reader/get-progress and Reader/progress; verified against upstream develop controller and API docs, not a live server. Test authenticated streaming, unsupported format, progress sync, page retry, cache bounds and local reader regression against actual Kavita releases. No dependency or version bump. CI and device testing pending.

## Phase 7 — GoblinVision (experimental)
- Opt in per comic under Comic settings → Navigation. Paged mode temporarily uses single pages and fit-page geometry; continuous scroll is unchanged. No cloud, OCR, model download or pre-indexing. Analyze only the displayed bitmap on a worker thread at at most 384 pixels per axis. The result is session-local; only the preference is backed up.
- Detect conservative light/dark gutters, recursively split rows then columns, reverse column order for RTL. Edge taps advance or reverse panel focus, then change pages. Toolbar shows panel count; normal page controls remain available. Drag/pinch/double-tap suspend guided focus for the current page; Resume panels restores it. Ambiguous or borderless pages use normal geometric navigation. A page may be misclassified; turn GoblinVision off for irregular artwork. No semantic panel recognition or guarantee of correct reading order.
- Tests use synthetic layouts, RTL, blank/borderless pages and zoom geometry. Real-comic testing, Android CI and physical-device validation are pending. No new dependencies or release version bump.
