# Goblin Lexicon dictionary packs

English continues to use the existing optional WordNet 3.0 pack and installation path. Dutch (nl), German (de), French (fr), Spanish (es) and Italian (it) use monolingual Wiktionary data extracted by Kaikki/Wiktextract.

## Publishing the data

After merging the multilingual dictionary PR, open Actions → Dictionary packs → Run workflow on main. This is separate from Android CI and needs to run once before the five new download options are usable. The workflow builds each language independently. It creates a separate prerelease, `lexicon-packs-v1`, which is not the latest APK release. It uploads each content-versioned gzip database before its per-language manifest. Existing published packs are retained when a new build fails.

Repeat the workflow to publish refreshed source data. In the app, use Check / install update for the relevant installed language. English retains its existing fixed WordNet release.

The generator downloads native-language raw extracts from https://kaikki.org/ using the links on the corresponding rawdata pages, selects matching language entries, and stores headwords, parts of speech and sense glosses in an indexed SQLite database. The database is compressed for distribution. No book contents or selected words are sent to the data provider. Actual download sizes depend on source data; large packs may require substantial storage and Wi-Fi is recommended.

## Integrity and storage

Manifests specify the format, language, content version, archive name, SHA-256, compressed and expanded size, and entry count. The app accepts only expected release URLs, HTTPS redirects to GitHub asset hosts, bounded downloads and matching hashes. It verifies database metadata and uses atomic replacement after validation. The hash checks integrity against the repository-published manifest, not an independently signed upstream dataset. Installed packs are read-only and optional; deleting a pack does not delete saved vocabulary. Packs are re-downloadable and excluded from library backup; saved vocabulary and dictionary language overrides are included.

Native-language lookup uses an indexed, normalized exact-headword search. Inflected forms are available where the source includes them; full morphological analysis and custom imports are future work. The original English WordNet lookup remains unchanged.

## Data attribution

- WordNet 3.0: Princeton University, https://wordnet.princeton.edu/license-and-commercial-use. Original license is included in the installed English archive.
- Native-language packs: Wiktionary contributors, https://nl.wiktionary.org/, https://de.wiktionary.org/, https://fr.wiktionary.org/, https://es.wiktionary.org/, https://it.wiktionary.org/. Extracted using Kaikki/Wiktextract (https://kaikki.org/, https://github.com/tatuylonen/wiktextract), reformatted and selected for offline lookup. CC BY-SA 4.0: https://creativecommons.org/licenses/by-sa/4.0/. Original article histories are available on the respective Wiktionary editions. Derived dictionary data remains under CC BY-SA 4.0; this is separate from application source code. The app and vocabulary CSV retain dictionary attribution.
- Wiktextract reference: Tatu Ylönen, “Wiktextract: Wiktionary as Machine-Readable Structured Data,” LREC 2022.

## Acceptance checks

- Confirm English survives upgrading without reinstalling.
- Publish all five packs and inspect their manifests and archive sizes.
- Install one pack at a time; look up accented headwords in airplane mode.
- Check automatic EPUB language selection and manual per-book override.
- Confirm vocabulary saves the correct language and source attribution.
- Test interrupted downloads, insufficient storage, checksum mismatch and updates with an already installed pack.
- Verify pack removal, backup restoration of language preferences and retained vocabulary.
- Confirm APK update detection ignores the dictionary-data prerelease.

CI fixtures and JVM tests cover generator output, index usage, language selection, normalization and manifest validation. Real pack publication, native-language coverage and device installation require acceptance testing.
