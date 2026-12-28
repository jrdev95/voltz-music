package player.platform.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import player.core.domain.DeviceLibrary
import player.core.domain.ScannedTrack

/** Lê o índice de músicas do Android. Nada sai do aparelho. */
class MediaStoreLibrary(private val context: Context) : DeviceLibrary {
    private var lastVersion: String? = null

    override val changes: Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(COLLECTION, true, observer)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()

    override suspend fun scan(): List<ScannedTrack>? = withContext(Dispatchers.IO) {
        if (!hasAudioPermission(context)) return@withContext null
        // Lido antes da consulta: o que mudar durante a leitura será visto na próxima.
        val version = libraryVersion()
        if (version != null && version == lastVersion) return@withContext null
        try {
            context.contentResolver.query(COLLECTION, COLUMNS, "${Media.IS_MUSIC} != 0", null, null)
                ?.use(::read)
                ?.also { lastVersion = version }
        } catch (e: RuntimeException) {
            // Leitura pela metade marcaria músicas boas como sumidas, então é descartada inteira.
            Log.w("Biblioteca", "A leitura das músicas falhou", e)
            null
        }
    }

    /** Muda quando algum arquivo muda ou um cartão é montado. O Android 10 não oferece. */
    private fun libraryVersion(): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return MediaStore.getExternalVolumeNames(context).sorted().joinToString { volume ->
            "$volume ${MediaStore.getVersion(context, volume)} ${MediaStore.getGeneration(context, volume)}"
        }
    }

    private fun read(cursor: Cursor): List<ScannedTrack> {
        val column = COLUMNS.associateWith(cursor::getColumnIndexOrThrow)
        fun text(name: String): String? =
            cursor.getString(column.getValue(name))?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }
        fun number(name: String) = cursor.getLong(column.getValue(name))
        fun positive(name: String) = number(name).toInt().takeIf { it > 0 }

        return buildList(cursor.count) {
            while (cursor.moveToNext()) {
                val volume = text(Media.VOLUME_NAME) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                val fileName = text(Media.DISPLAY_NAME).orEmpty()
                // O Android junta disco e faixa em um número só: 2005 é a faixa 5 do disco 2.
                val discAndTrack = positive(Media.TRACK) ?: 0
                add(
                    ScannedTrack(
                        uri = ContentUris.withAppendedId(Media.getContentUri(volume), number(Media._ID)).toString(),
                        path = "$volume/${text(Media.RELATIVE_PATH).orEmpty()}$fileName",
                        sizeBytes = number(Media.SIZE),
                        title = text(Media.TITLE) ?: fileName.substringBeforeLast('.').ifEmpty { "Sem título" },
                        artist = text(Media.ARTIST),
                        album = text(Media.ALBUM),
                        albumId = number(Media.ALBUM_ID).takeIf { it != 0L },
                        albumArtist = if (Build.VERSION.SDK_INT >= 30) text(Media.ALBUM_ARTIST) else null,
                        discNumber = (discAndTrack / 1000).takeIf { it > 0 },
                        trackNumber = (discAndTrack % 1000).takeIf { it > 0 },
                        year = positive(Media.YEAR),
                        durationMs = number(Media.DURATION),
                        addedAtSeconds = number(Media.DATE_ADDED),
                    ),
                )
            }
        }
    }

    companion object {
        private val COLLECTION: Uri = Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

        private val COLUMNS = listOfNotNull(
            Media._ID, Media.VOLUME_NAME, Media.RELATIVE_PATH, Media.DISPLAY_NAME, Media.SIZE,
            Media.TITLE, Media.ARTIST, Media.ALBUM, Media.ALBUM_ID, Media.TRACK, Media.YEAR,
            Media.DURATION, Media.DATE_ADDED,
            if (Build.VERSION.SDK_INT >= 30) Media.ALBUM_ARTIST else null,
        ).toTypedArray()

        val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

        fun hasAudioPermission(context: Context) =
            context.checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}
