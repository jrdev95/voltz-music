package player.platform.audio

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import player.core.domain.CreditGroup
import player.core.domain.FileNotes
import player.core.domain.Lyrics

/** Letra e créditos guardados no próprio arquivo: ID3 no MP3, Vorbis no FLAC e no Opus, e as marcas do M4A. */
@OptIn(UnstableApi::class)
internal fun readNotes(metadata: List<Metadata>): FileNotes {
    val lyrics = mutableListOf<String>()
    val credits = LinkedHashMap<String, MutableSet<String>>()
    fun credit(field: String, values: List<String>) {
        val role = ROLES[field.uppercase()] ?: return
        credits.getOrPut(role) { linkedSetOf() } += values.map { it.trim() }.filter { it.isNotEmpty() }
    }
    for (entry in metadata.flatMap { list -> (0 until list.length()).map(list::get) }) when (entry) {
        is BinaryFrame -> if (entry.id == "USLT") readUnsynced(entry.data)?.let(lyrics::add)
        // O Media3 entrega assim a letra dos arquivos M4A.
        is TextInformationFrame -> if (entry.id == "USLT") lyrics += entry.values else credit(entry.id, entry.values)
        is VorbisComment -> if (entry.key.uppercase() in LYRICS) lyrics += entry.value else credit(entry.key, listOf(entry.value))
    }
    val order = ROLES.values.distinct()
    return FileNotes(
        // Com mais de uma, vale a que acompanha a música.
        lyrics = lyrics.mapNotNull(Lyrics::parse).let { found -> found.firstOrNull { it.synced } ?: found.firstOrNull() },
        credits = credits.filterValues { it.isNotEmpty() }.map { (role, people) -> CreditGroup(role, people.toList()) }.sortedBy { order.indexOf(it.role) },
    )
}

/** Codificação, idioma em três letras, uma descrição e a letra. */
internal fun readUnsynced(data: ByteArray): String? {
    if (data.size < 5) return null
    val (charset, wide) = when (data[0].toInt()) {
        0 -> Charsets.ISO_8859_1 to false
        1 -> Charsets.UTF_16 to true
        2 -> Charsets.UTF_16BE to true
        else -> Charsets.UTF_8 to false
    }
    val step = if (wide) 2 else 1
    var at = 4
    while (at + step <= data.size && (0 until step).any { data[at + it] != 0.toByte() }) at += step
    val start = at + step
    return if (start >= data.size) null else String(data, start, data.size - start, charset).trimEnd('\u0000').ifBlank { null }
}

private val LYRICS = setOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS")

private val ROLES = linkedMapOf(
    "TPE1" to "Interpretada por", "ARTIST" to "Interpretada por",
    "TCOM" to "Composta por", "COMPOSER" to "Composta por",
    "TEXT" to "Letra de", "LYRICIST" to "Letra de",
    "TPE3" to "Regida por", "CONDUCTOR" to "Regida por",
    "TPE4" to "Remix de", "REMIXER" to "Remix de",
    "PRODUCER" to "Produzida por", "ARRANGER" to "Arranjo de",
    "TPUB" to "Gravadora", "LABEL" to "Gravadora", "ORGANIZATION" to "Gravadora", "PUBLISHER" to "Gravadora",
    "TCOP" to "Direitos", "COPYRIGHT" to "Direitos",
)
