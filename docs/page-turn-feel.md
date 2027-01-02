# Page-turn feel

EPUB edge taps and keyboard navigation now request Readium's native animated transition by default, rather than its previous instant transition. Native swipes and link/selection handling are unchanged. Reading settings > Page turning offers smooth edge-tap transitions and optional gentle vibration. Haptics require a recent reading touch and a changed pagination location, so opening a book is not itself a turn.

Comic paged reading slides the new artwork into place over 180 ms, in the correct LTR or RTL direction. Travel is limited to 12 percent of the viewport, capped at 56 dp. The animation settles when the new spread has decoded; another gesture immediately takes control. The existing page engine, prefetch, zoom, panning, cache budgets and streaming paths remain in place. Continuous scroll and guided panel navigation are not animated. The Comic settings > Navigation section provides smooth page turns and optional tactile feedback.

Animation is enabled by default, haptics disabled by default, and Android's disabled-animation setting is respected. Haptics use the standard system feedback API and respect device settings. No new permissions or dependencies are required. No page-curl simulation, page-turn sound, or duplicate bitmap snapshot is introduced.

Acceptance checks: open an EPUB, tap both edges, swipe, select text and follow an internal link; toggle motion/haptics and repeat. In comics, test taps, swipes, rapid turns, first/last page, RTL, spreads, zoom and pan, scroll mode, slow Kavita streams, and Android animations disabled. Confirm progress remains correct and the animation does not block navigation.
