# GoblinAtlas Phase 2B: Reader Kavita catalogue

Sources > Kavita > GoblinAtlas · Cached catalogue. Connect using the
existing auth-key login; refresh explicitly. Metadata only, no archive
or page request, no reading-progress change. Browse cached rows after
disconnect; a different authenticated account cannot read the old
catalogue through this screen.

The authenticated transport uses Library/libraries, Series/v2 with
PageNumber/PageSize and the Pagination header, and Series/volumes.
See upstream Kavita.Server/Controllers/SeriesController.cs,
LibraryController.cs and Kavita.Common/Helpers/PaginationHeader.cs.
Complete unpaginated libraries/volumes are sliced locally. Series
pagination requires matching page/size/total counts and unique IDs.
Unknown/non-comic series are skipped; known image/archive comics are
indexed. No covers, synopsis, writer enrichment or PDF/EPUB indexing
in this adapter yet. Server format support is advisory. Older servers
without Series/v2 or valid Pagination fail safely; the existing
browser remains available. No server snapshot isolation guarantee.

Use Engine alpha.15 AtlasCatalogueStore. Standalone builds mirror the
shared Atlas contracts/store and a minimal database owner with the
same transaction behavior. Random UUID scope is bound locally to
the existing opaque auth-key-scoped fingerprint, never to a raw
credential. One active cached account; successful new-account refresh
replaces the pointer, old metadata is best-effort removed. Forget
saved login clears catalogue cache too. Route records are generation
specific, staged before metadata commit; only a matching committed
generation may be used later. They are not yet used to open files.
Cache is excluded from explicit backups; Android allowBackup is off.
Process death can leave unused route/DB debris. No cross-store atomic
claim, no automatic scans or incremental refresh yet.

Read-only cached screen shows title, series, issue and known pages,
missing and last scan timestamp. Availability is provisional; after
opening a cached screen it is unverified until an explicit refresh.
Local file links, actual read/download from virtual library,
SMB and continuity follow. No new permissions or app version bump.
Tests cover paged transport and malformed responses; real Kavita
version and physical phone/tablet testing remain necessary.
