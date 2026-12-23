package online.goblin.reader

internal object HighlightPalette {
    data class Choice(val id: String, val label: String, val light: Int, val dark: Int)
    val choices = listOf(
        Choice("yellow", "Yellow", 0xFFE9C64D.toInt(), 0xFF947415.toInt()),
        Choice("green", "Green", 0xFF91C878.toInt(), 0xFF467B3B.toInt()),
        Choice("blue", "Blue", 0xFF8FBDF5.toInt(), 0xFF385F9A.toInt()),
        Choice("pink", "Pink", 0xFFECA4BC.toInt(), 0xFF9B4867.toInt()),
        Choice("purple", "Purple", 0xFFC5A8ED.toInt(), 0xFF7553A2.toInt()),
        Choice("orange", "Orange", 0xFFF1B47B.toInt(), 0xFF9F5D25.toInt()),
    )
    fun isValid(id: String): Boolean = choices.any { it.id == id }
    fun tint(id: String, dark: Boolean): Int {
        val choice = choices.firstOrNull { it.id == id } ?: choices.first()
        return if (dark) choice.dark else choice.light
    }
    fun label(id: String): String = choices.firstOrNull { it.id == id }?.label ?: "Yellow"
}
