package player.core.domain

/** Biblioteca já organizada para as telas. Montar fora da thread principal. */
class LibraryIndex(tracks: List<Track>) {
    val tracks: List<Track> = tracks.sortedWith(compareBy({ sortKey(it.title) }, { it.id }))

    val albums: List<Album> = tracks.filter { it.albumId != null && it.album != null }
        .groupBy { it.albumId!! }
        .map { (id, songs) -> album(id, songs) }
        .sortedWith(compareBy({ sortKey(it.title) }, { it.id }))

    val artists: List<Artist> = tracks.filter { it.artist != null }
        .groupBy { foldText(it.artist!!) }
        .map { (_, songs) ->
            Artist(
                name = songs.first().artist!!,
                tracks = songs.sortedWith(compareBy<Track>({ sortKey(it.album.orEmpty()) }, { it.albumId }).then(ALBUM_ORDER)),
            )
        }
        .sortedBy { sortKey(it.name) }

    /** Só as pastas que têm músicas, cada uma com as que estão direto nela. */
    val folders: List<Folder> = tracks.filter { it.folder != null }
        .groupBy { it.folder!! }
        .map { (path, songs) -> folder(path, songs) }
        .sortedWith(compareBy({ sortKey(it.name) }, { it.path }))

    private val searchable by lazy {
        this.tracks.map { foldText("${it.title} ${it.artist.orEmpty()} ${it.album.orEmpty()}") }
    }

    private val byId = tracks.associateBy { it.id }

    /** Mantém a ordem pedida e ignora as músicas que não estão no aparelho agora. */
    fun tracks(ids: Collection<Long>): List<Track> = ids.mapNotNull(byId::get)

    fun artist(name: String): Artist? = foldText(name).let { key -> artists.firstOrNull { foldText(it.name) == key } }

    fun search(query: String): List<Track> {
        val words = foldText(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return tracks
        return tracks.filterIndexed { i, _ -> words.all { it in searchable[i] } }
    }

    private fun folder(path: String, songs: List<Track>): Folder {
        val volume = if (path.substringBefore('/') == "external_primary") "Armazenamento interno" else "Cartão de memória"
        val inside = path.substringAfter('/', "").trim('/')
        return Folder(
            path = path,
            name = inside.substringAfterLast('/').ifEmpty { volume },
            parent = if (inside.isEmpty()) "" else listOf(volume, inside.substringBeforeLast('/', "")).filter { it.isNotEmpty() }.joinToString("/"),
            tracks = songs.sortedWith(compareBy({ sortKey(it.title) }, { it.id })),
        )
    }

    private fun album(id: Long, songs: List<Track>): Album {
        val credited = songs.firstNotNullOfOrNull { it.albumArtist }
        val artists = songs.mapNotNull { it.artist }.distinctBy(::foldText)
        return Album(
            id = id,
            title = songs.first().album!!,
            artist = credited ?: if (artists.size > 1) VARIOUS_ARTISTS else artists.firstOrNull(),
            year = songs.mapNotNull { it.year }.maxOrNull(),
            tracks = songs.sortedWith(ALBUM_ORDER),
        )
    }

    companion object {
        const val VARIOUS_ARTISTS = "Vários artistas"
        private val ALBUM_ORDER =
            compareBy<Track>({ it.discNumber ?: 1 }, { it.trackNumber ?: Int.MAX_VALUE }, { sortKey(it.title) }, { it.id })
    }
}

/** Letras primeiro, depois números e símbolos, como nas listas de contatos. */
private fun sortKey(text: String): String {
    val folded = foldText(text)
    return if (folded.firstOrNull()?.isLetter() == true) "0$folded" else "1$folded"
}

/** Minúsculas e sem acentos, para que "Ágata" fique perto de "Agora" e a busca aceite "coracao". */
fun foldText(text: String): String = buildString(text.length) {
    for (char in text.trim().lowercase()) {
        val group = ACCENTED.indexOfFirst { char in it }
        append(if (group >= 0) PLAIN[group] else char)
    }
}

private val ACCENTED = listOf("áàâãäå", "éèêë", "íìîï", "óòôõö", "úùûü", "ç", "ñ", "ýÿ")
private const val PLAIN = "aeioucny"
