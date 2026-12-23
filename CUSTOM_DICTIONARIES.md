# Custom dictionaries

Open Settings → Custom dictionaries or Goblin Lexicon → Custom dictionaries. Choose a local file, enter a name, select the headword language, and optionally record its source/author/license. The selected language controls automatic book-language lookup; definitions may be bilingual. Use only material you have permission to use.

## Supported formats

UTF-8 TSV: one headword and definition separated by a tab per line; optional third part-of-speech column. A first-line word/definition header is optional. Blank lines are ignored.

```tsv
word	definition	pos
tenacity	persistence	noun
```

UTF-8 JSON: an array of objects, or an object containing an entries array.

```json
{"entries":[{"word":"tenacity","definition":"persistence","pos":"noun"}]}
```

StarDict: a ZIP containing one matching .ifo, .idx or .idx.gz, and .dict or .dict.dz set (nested directories allowed). Versions 2.4.2 and 3.0.0, 32/64-bit offsets, UTF-8 plain-text sametypesequence=m only. HTML, multimedia, other field sequences and synonym indexes are not supported. Convert unsupported formats to TSV or JSON. Format reference: https://github.com/huzheng001/stardict-3/blob/master/dict/doc/StarDictFileFormat

Personal glossaries can be created by pasting TSV entries in the app. Each custom dictionary can be enabled/disabled, assigned priority (higher appears first), exported to JSON or removed. Lookup uses local indexed headwords. Enabled custom dictionaries matching the selected language appear before built-in dictionary results. Select All installed dictionaries to search all installed languages. No automatic download is triggered.

## Safety and data

Files are parsed as text, never executed or displayed as HTML. ZIP contents are extracted into randomly named temporary files, with traversal/duplicate-path rejection, bounded compressed and expanded bytes, checked offsets and entry counts. SQLite uses parameterized inserts/queries and an index; installation is staged and atomic. Limits: 32 dictionaries, 500,000 entries per dictionary, 16 MiB TSV/JSON, 128 MiB StarDict ZIP, 256 MiB expanded data/database, 32,000 characters per definition. Large imports may take time and need temporary storage.

Custom packs are stored privately and are not currently included in the full library backup. Keep original files. Export individual smaller dictionaries as JSON (16 MiB limit, including metadata); enter the name, language and source attribution again when reimporting. Larger dictionaries should be retained in their original archive format. Vocabulary saved from custom dictionaries is included in library backups and retains attribution even after dictionary removal. Per-book lookup language and all-installed scope are backed up. No third-party dictionary data is bundled by this feature.

## Acceptance checks

- Import TSV and JSON with accented words, and zipped plain-text StarDict including gzip components.
- Verify malformed UTF-8, invalid offsets, path traversal and size violations fail without publishing a partial dictionary.
- Create a glossary, search it offline, switch priority/enablement, and verify all-installed lookup.
- Save a custom meaning into vocabulary, remove the dictionary and verify the meaning/attribution survive.
- Export a small pack to JSON and reimport it; verify original entries.
- Test cancellation, low storage and device restart. Android database and file picker behavior require device acceptance; JVM parser tests cover input handling.
