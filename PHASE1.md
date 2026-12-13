# Phase 1 status

Experimental EPUB reader using Readium Kotlin 3.1.2. The library keeps imported EPUB files and existing preferences in their original locations. Readium locators are saved per book; when opening a book without one, its previously saved section is used as the starting location. Pixel scroll offsets from the old renderer cannot be translated to a semantic locator.

The reader uses Readium's paginated EPUB navigator, directional edge taps, the publication table of contents, and saved typography and theme preferences. Two-page landscape is optional. The application does not request Internet access. The existing bounded import and protection checks remain in place. The Android CI job still uploads the debug APK as an artifact ZIP.

Readium enables JavaScript for its navigator; unlike the previous renderer, this integration does not yet isolate publication-provided scripts from Readium's scripts. Device and accessibility testing, including pagination and transitions across representative EPUBs, remains outstanding. Do not close issue #1 yet.
