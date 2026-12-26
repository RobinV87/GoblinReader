package online.goblin.reader

import com.goblinengine.codex.CodexCacheKey

/** Only derived, exact-prefix graphs. Personal entries and overrides are never cached here. */
internal interface PrefixGraphCache {
    fun load(bookKey: String, key: CodexCacheKey, elements: List<IndexedTextElement>): BookBrainData?
    fun save(key: CodexCacheKey, graph: BookBrainData)
}
