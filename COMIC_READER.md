# Comic and manga reader — alpha.47

EPUB is GoblinReader's primary reading experience. Comics remain a supported secondary format. This update polishes the existing renderer rather than adding new document formats or panel detection.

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
The decoder caps input per page at 24 MiB, source dimensions at 100,000 pixels per axis, and sampled output at 6 million pixels / 3072 pixels per axis. Paired pages use a lower resolution. Image cache adapts to heap class (8–48 MiB), decoding is serialized, and only the next reading group is prefetched. Low memory triggers one reduced-resolution attempt; a failed page can be retried. These bounds do not guarantee absence of OOM on every device. Original import/archive size limits are unchanged.

Double-page detection is based on available ComicInfo metadata, not visual detection. Existing CBR conversion does not preserve ComicInfo metadata. Long webtoon strips can be downsampled and lose detail. No PDF, automatic panel navigation, or new fixed-layout EPUB engine is included. Spread progress displays the visible range, while saved progress anchors the selected page rather than the last visible page.

## Acceptance
- Import CBZ and RAR4 CBR; verify natural ordering and damaged page recovery. Check Kavita/SMB download and reopening.
- Read single/spread/RTL; check cover and final page behavior, explicit jump, backwards navigation, orientation change, restart and reading position.
- Scroll naturally without snap-back; jump from slider and thumbnails, including final page.
- Check fit width, pinch zoom, panning, controls, bookmarks, brightness restoration and portrait/landscape on phone and tablet.
- Restore backup to a clean install; verify comic settings and bookmarks.
- Check large image memory pressure and archive limits. JVM tests exercise grouping, reading order, sampling, pan bounds and metadata. Android CI and physical device checks are required.
