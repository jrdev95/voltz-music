package player.core.domain

/** Um verso. [startMs] é nulo quando a letra não acompanha a música. */
data class LyricLine(val startMs: Long?, val text: String)

data class Lyrics(
    val lines: List<LyricLine>,
    /** Quem forneceu a letra, para dar o crédito. */
    val provider: String? = null,
) {
    val synced: Boolean get() = lines.any { it.startMs != null }

    /** O verso que está sendo cantado, ou -1 antes do primeiro e em letras sem tempo. */
    fun lineAt(positionMs: Long): Int = if (synced) lines.indexOfLast { it.startMs != null && it.startMs <= positionMs } else -1

    companion object {
        private val TIME = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
        private val LABEL = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val WORD_TIME = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")

        /** Lê uma letra comum ou no formato LRC, com o tempo de cada verso. Nula se não há texto. */
        fun parse(text: String): Lyrics? {
            val rows = text.lines().map { it.trim().removePrefix("\uFEFF") }.filterNot(LABEL::matches)
            val timed = rows.flatMap { row ->
                var rest = row
                val starts = buildList {
                    while (true) {
                        val time = TIME.matchAt(rest, 0) ?: break
                        val (minutes, seconds, fraction) = time.destructured
                        add(minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong())
                        rest = rest.substring(time.range.last + 1).trimStart()
                    }
                }
                starts.map { LyricLine(it, rest.replace(WORD_TIME, "").trim()) }
            }.sortedBy { it.startMs }
            if (timed.any { it.text.isNotEmpty() }) return Lyrics(timed)
            return rows.map { LyricLine(null, it) }.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }.ifEmpty { null }?.let { Lyrics(it) }
        }
    }
}

/** Quem fez a música, por função: compositores, produtores. */
data class CreditGroup(val role: String, val people: List<String>)

/** O que o próprio arquivo conta sobre a música. */
data class FileNotes(val lyrics: Lyrics?, val credits: List<CreditGroup>)
