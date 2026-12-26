# Persistent GoblinCodex (beta.3)

Reader is the canonical local analysis owner. Existing EPUB text is retained in book_brain.db; exact spoiler-safe graph checkpoints now persist in the existing graph tables under a separate namespace. The latest three scopes per EPUB are retained, with a successful load refreshing retention. No database schema migration. No duplicate extracted text. Personal notes, overrides, and full-book graph are untouched by checkpoint pruning. Rebuild Book Brain clears the derived prefixes.

Same exact completed element boundary + SHA-256 + engine analysis version + mode yields a hit after process restart. A changed boundary may build a new prefix; this is not incremental analysis. No whole-book inference is exposed through safe mode. Failed disk writes fall back to in-memory analysis.

Dependency: GoblinEngine alpha.9 must be published before engine-enabled CI/release. Standalone source includes identical shared key contract. Reader version 0.1.0-beta.3 (68).

Device test: open an EPUB with enough read text, Discover entities, close process, reopen at the same location and open Discover again. Expect "Loaded saved spoiler-safe analysis" rather than rebuilding the prefix. Change position, including backwards, and verify only the correct prefix. Test Rebuild, personal journal preservation, exact edition changes, and whole-book reveal separately.

## BookGoblin bridge
The previously missing PREVIEW_CODEX and OPEN_CODEX receivers now exist. Preview requires the official BookGoblin certificate pinned from the immutable reference release in signed Reader CI, Android's calling-package identity, exact linked EPUB hash, a currently matching saved locator and explicit user consent. Open the Codex once at the current page; the Reader saves a derived scope checkpoint only for ordinary reading (not a selected-text or temporary passage lookup). The bridge revalidates the scope and index, computes only the approved prefix and returns bounded journal records and suggestions. It never exports the raw graph or book. A moved reading position invalidates the previous scope until refreshed. Debug builds without a configured official pin deliberately reject preview calls. No network sync or background sharing.
