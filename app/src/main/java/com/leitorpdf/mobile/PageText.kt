package com.leitorpdf.mobile

// aqui é o texto de uma página
class PageText private constructor(val text: String) {

    val isEmpty: Boolean get() = text.isEmpty()

    // aqui acha o começo e o fim da frase
    fun sentenceRange(offset: Int): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val o = offset.coerceIn(0, text.length - 1)
        var start = 0
        var i = o - 1
        while (i >= 1) {
            if (text[i] == ' ' && text[i - 1] in ENDS) {
                start = i + 1
                break
            }
            i--
        }
        var end = text.length
        i = o
        while (i < text.length) {
            if (text[i] in ENDS && (i + 1 == text.length || text[i + 1] == ' ')) {
                end = i + 1
                break
            }
            i++
        }
        return start to end
    }

    companion object {
        private const val ENDS = ".!?…"
        private val WORD = Regex("\\S+")
        val EMPTY = PageText("")

        fun from(raw: String): PageText {
            val joined = WORD.findAll(raw).joinToString(" ") { it.value }
            return if (joined.isEmpty()) EMPTY else PageText(joined)
        }
    }
}
