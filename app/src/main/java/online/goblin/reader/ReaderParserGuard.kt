package online.goblin.reader

import com.goblinengine.security.JsonGuard
import com.goblinengine.security.JsonLimits
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** External JSON must pass structural checks before org.json allocates an object tree. */
internal object ReaderParserGuard {
    private const val MAX_JSON = 16 * 1024 * 1024
    // Serialized preferences may include long JSON strings. Keep the existing document budget.
    private val backupLimits = JsonLimits(maxChars = MAX_JSON, maxTokens = 4_000_000,
        maxStringChars = MAX_JSON, maxNameChars = 4096)
    private val dictionaryLimits = JsonLimits(maxChars = MAX_JSON, maxTokens = 4_000_000,
        maxStringChars = 32_000, maxNameChars = 256)
    private val serverLimits = JsonLimits(maxChars = MAX_JSON, maxTokens = 2_000_000)

    private fun validate(text: String, limits: JsonLimits): String {
        try {
            JsonGuard.inspect(text, limits)
            return text
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid or oversized JSON document")
        }
    }

    private fun utf8(bytes: ByteArray): String {
        require(bytes.size in 1..MAX_JSON) { "JSON exceeds size limit" }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw IllegalArgumentException("Invalid UTF-8 JSON")
        }
    }

    fun backup(bytes: ByteArray): String = validate(utf8(bytes), backupLimits)
    fun server(bytes: ByteArray): String = validate(utf8(bytes), serverLimits)
    fun dictionary(text: String): String {
        require(text.length <= MAX_JSON) { "Dictionary JSON exceeds size limit" }
        return validate(text.removePrefix("\uFEFF").trim(), dictionaryLimits)
    }
}
