package player.features

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import player.core.domain.CreditGroup
import player.core.domain.FileNotes
import player.core.domain.Lyrics
import player.core.domain.SpotifyException
import player.core.dsp.EqualizerSettings
import player.designsystem.AppTheme
import player.designsystem.DetailSentence
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.LookSwitch
import player.designsystem.PlayerIcons
import player.designsystem.Waiting
import player.designsystem.film
import player.designsystem.look
import player.features.spotify.rememberSpotifyLink

/** O que já foi buscado sobre cada música, para trocar de seção sem perguntar de novo. */
internal class Findings {
    val lyrics = mutableStateMapOf<String, Lyrics>()
    val credits = mutableStateMapOf<String, List<CreditGroup>>()
}

private sealed interface Answer<out T> {
    data object Loading : Answer<Nothing>
    data class Found<T>(val value: T) : Answer<T>
    data class Missing(val message: String) : Answer<Nothing>
}

/** Espera o arquivo ser aberto, para ler o que está guardado nele. */
private suspend fun NowPlaying.notes(): FileNotes? {
    repeat(FILE_ATTEMPTS) {
        actions.services.notes()?.let { return it }
        delay(300)
    }
    return null
}

@Composable
internal fun LyricsSection(now: NowPlaying, findings: Findings) {
    val track = now.track
    var attempt by remember { mutableIntStateOf(0) }
    val answer by produceState<Answer<Lyrics>>(findings.lyrics[track.uri]?.let { Answer.Found(it) } ?: Answer.Loading, track.uri, now.account.canReadLyrics, attempt) {
        value = findings.lyrics[track.uri]?.let { Answer.Found(it) } ?: Answer.Loading
        if (value is Answer.Found) return@produceState
        value = try {
            val found = when {
                !track.isSpotify -> now.notes()?.lyrics
                now.account.canReadLyrics -> now.actions.services.spotifyPlayer.lyrics(track)
                else -> return@produceState run { value = Answer.Missing("As letras do Spotify só chegam pelo librespot. Você pode trocar para ele em Conta e som.") }
            }
            found?.let { findings.lyrics[track.uri] = it; Answer.Found(it) }
                ?: Answer.Missing(if (track.isSpotify) "O Spotify não tem a letra desta música." else "Este arquivo não traz a letra da música.")
        } catch (e: SpotifyException) {
            Answer.Missing(e.message.orEmpty())
        }
    }
    when (val shown = answer) {
        Answer.Loading -> Centered { Waiting() }
        is Answer.Missing -> Centered {
            Text(shown.message, color = look.colors.muted, textAlign = TextAlign.Center)
            if (track.isSpotify && now.account.canReadLyrics) TextButton({ attempt++ }) { Text("Tentar de novo", style = look.type.button) }
            else if (track.isSpotify) TextButton(now::openSoundSetup) { Text("Abrir Conta e som", style = look.type.button) }
        }
        is Answer.Found -> LyricsList(shown.value, now)
    }
}

@Composable
private fun LyricsList(lyrics: Lyrics, now: NowPlaying) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val look = look
    val current by remember(lyrics) { derivedStateOf { lyrics.lineAt(now.position.value + AHEAD_MS) } }
    val list = rememberLazyListState(lyrics.lineAt(now.position.value).coerceAtLeast(0))
    // Quem rolou a letra quer ler: ela só volta a acompanhar depois de um tempo.
    var follow by remember(lyrics) { mutableStateOf(true) }
    val touched by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(touched) {
        if (touched) follow = false
        else if (!follow) { delay(RESUME_FOLLOW_MS); follow = true }
    }
    val lead = with(LocalDensity.current) { (maxHeight * 0.32f).roundToPx() }
    LaunchedEffect(current, follow) { if (follow && lyrics.synced) list.animateScrollToItem(current.coerceAtLeast(0), if (current > 0) -lead else 0) }
    LazyColumn(Modifier.fillMaxSize().fadingEdges(), list, PaddingValues(start = MARGIN + 4.dp, end = MARGIN + 4.dp, top = 24.dp, bottom = 80.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val on = i == current || !lyrics.synced
            val shade by animateFloatAsState(if (on) 1f else 0.42f, tween(260))
            Text(
                line.text.ifEmpty { if (lyrics.synced) "♪" else " " },
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .then(line.startMs?.let { start -> Modifier.clickable(onClickLabel = "Tocar deste verso") { now.player.seekTo(start); follow = true } } ?: Modifier)
                    .graphicsLayer { alpha = shade }.semantics { if (i == current) stateDescription = "Verso atual" }.padding(vertical = if (lyrics.synced) 9.dp else 3.dp),
                style = look.type.item.copy(fontSize = if (lyrics.synced) 25.sp else 19.sp, lineHeight = if (lyrics.synced) 31.sp else 26.sp, fontWeight = FontWeight.Bold),
            )
        }
        lyrics.provider?.let { item { DetailText("Letra de $it", Modifier.padding(top = 20.dp)) } }
    }
}

@Composable
internal fun QueueSection(now: NowPlaying) {
    val state = now.state
    val entries = state.queue.entries
    val radio = state.radioOf
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = MARGIN + 4.dp, end = 10.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (radio != null) "Rádio de $radio" else "Fila", Modifier.weight(1f).semantics { heading() }, style = look.type.section, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.canEditQueue && entries.isNotEmpty()) TextButton({ now.actions.addToPlaylist(entries.map { it.track }) }) { Text("Salvar em playlist", style = look.type.button) }
        }
        if (radio != null && entries.size < 2 && state.error == null) return@Column Centered {
            Waiting()
            Text("Montando a rádio", Modifier.padding(top = 12.dp), look.colors.muted)
        }
        ReorderableList(
            items = entries, key = { it.id }, onMove = now.player::moveInQueue, modifier = Modifier.fillMaxSize().fadingEdges(),
            state = rememberLazyListState(state.queue.index), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        ) { entry, rowModifier, handle ->
            TrackRow(entry.track, entry.id == state.queue.current?.id, { now.player.skipTo(entry.id) }, rowModifier) {
                if (state.canEditQueue) {
                    IconButton({ now.player.removeFromQueue(entry.id) }) { Icon(PlayerIcons.Close, "Tirar ${entry.track.title} da fila") }
                    DragHandle(entry.track, handle)
                }
            }
        }
    }
}

@Composable
internal fun EqualizerSection(now: NowPlaying) {
    val host = now.actions.services.equalizer
    var settings by remember { mutableStateOf(host.settings) }
    val change = { changed: EqualizerSettings ->
        settings = changed
        host.settings = changed
    }
    Column(Modifier.fillMaxSize().padding(horizontal = MARGIN)) {
        Row(
            Modifier.fillMaxWidth().toggleable(settings.enabled, role = Role.Switch) { change(settings.copy(enabled = it)) }.padding(start = 4.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Equalizador", Modifier.weight(1f), style = look.type.section)
            LookSwitch(settings.enabled)
        }
        if (now.track.isSpotify) DetailSentence("Vale só para as músicas do aparelho. O Spotify não permite mudar o som dele.", Modifier.padding(start = 4.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            for ((name, gains) in PRESETS) {
                val on = settings.gainsDb == gains
                Text(
                    name,
                    Modifier.clip(CircleShape).background(if (on) look.colors.solid else look.film).selectable(on, role = Role.RadioButton) { change(EqualizerSettings(true, gains)) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    if (on) look.colors.onSolid else look.colors.text, style = look.type.button,
                )
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp)) {
            settings.gainsDb.forEachIndexed { band, gain ->
                Band(gain, settings.enabled, EqualizerSettings.FREQUENCIES_HZ[band].toInt(), Modifier.weight(1f)) { change(settings.withGain(band, it).copy(enabled = true)) }
            }
        }
    }
}

/** Uma faixa do equalizador: arrasta para cima ou para baixo, em passos de meio decibel. */
@Composable
private fun Band(gain: Double, enabled: Boolean, hz: Int, modifier: Modifier, onChange: (Double) -> Unit) {
    val look = look
    val latest by rememberUpdatedState(onChange)
    val max = EqualizerSettings.MAX_GAIN_DB.toFloat()
    val fill = if (enabled) look.colors.accent else look.colors.muted
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        val small = look.type.detail.copy(fontSize = 11.sp, letterSpacing = 0.sp)
        Text(gainText(gain), color = look.colors.muted, style = small, maxLines = 1, softWrap = false)
        Canvas(
            Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                val set = { y: Float ->
                    val edge = KNOB.toPx()
                    latest(((1 - 2 * ((y - edge) / (size.height - 2 * edge)).coerceIn(0f, 1f)) * max * 2).roundToInt() / 2.0)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    set(down.position.y)
                    drag(down.id) { it.consume(); set(it.position.y) }
                }
            }.semantics {
                contentDescription = if (hz < 1000) "$hz hertz" else "${hz / 1000} quilohertz"
                stateDescription = "${gainText(gain)} decibéis"
                progressBarRangeInfo = ProgressBarRangeInfo(gain.toFloat(), -max..max, (max * 4).toInt() - 1)
                setProgress { latest((it * 2).roundToInt() / 2.0); true }
            },
        ) {
            val edge = KNOB.toPx()
            val y = edge + (size.height - 2 * edge) * (1 - (gain.toFloat() / max + 1) / 2)
            val thick = 5.dp.toPx()
            drawLine(look.colors.track, Offset(center.x, edge), Offset(center.x, size.height - edge), thick, StrokeCap.Round)
            drawLine(fill, Offset(center.x, center.y), Offset(center.x, y), thick, StrokeCap.Round)
            if (look.theme == AppTheme.HYPER) drawCircle(look.colors.text, edge, Offset(center.x, y))
            else drawRoundRect(fill, Offset(center.x - edge * 1.3f, y - 3.dp.toPx()), Size(edge * 2.6f, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
        }
        Text(if (hz < 1000) "$hz" else "${hz / 1000}k", color = look.colors.muted, style = small, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun CreditsSection(now: NowPlaying, findings: Findings) {
    val track = now.track
    val openLink = rememberSpotifyLink()
    val answer by produceState<Answer<List<CreditGroup>>>(findings.credits[track.uri]?.let { Answer.Found(it) } ?: Answer.Loading, track.uri, now.account.canReadLyrics) {
        value = findings.credits[track.uri]?.let { Answer.Found(it) } ?: Answer.Loading
        if (value is Answer.Found) return@produceState
        val (groups, complete) = if (track.isSpotify) now.spotifyCredits() else now.fileCredits() to true
        // Uma resposta pela metade não fica guardada: ao voltar, tenta de novo.
        if (complete) findings.credits[track.uri] = groups
        value = Answer.Found(groups)
    }
    LazyColumn(Modifier.fillMaxSize().fadingEdges(), contentPadding = PaddingValues(start = MARGIN + 4.dp, end = MARGIN + 4.dp, top = 8.dp, bottom = 40.dp)) {
        item { Text("Créditos", Modifier.semantics { heading() }.padding(bottom = 8.dp), style = look.type.section) }
        when (val shown = answer) {
            is Answer.Found -> items(shown.value) { group ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    DetailText(group.role)
                    group.people.forEach { Text(it, Modifier.padding(top = 2.dp), style = look.type.item.copy(fontSize = 17.sp, lineHeight = 23.sp)) }
                }
            }
            else -> item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() } }
        }
        item {
            FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                if (track.isSpotify) LookButton("Abrir no Spotify", { openLink(track.uri) }, main = false, icon = PlayerIcons.OpenOutside)
                else goTo(track, now.navigator).forEach { LookButton(it.label, it.action, main = false) }
            }
        }
    }
}

/** O que o Spotify conta da música, e se tudo chegou. */
private suspend fun NowPlaying.spotifyCredits(): Pair<List<CreditGroup>, Boolean> = coroutineScope {
    suspend fun <T> tried(read: suspend () -> T): T? = try { read() } catch (_: SpotifyException) { null }
    val people = async { if (account.canReadLyrics) tried { actions.services.spotifyPlayer.credits(track) } else emptyList() }
    val album = tried { actions.services.spotifyCatalog.about(track) }
    val found = people.await()
    val groups = found.orEmpty().ifEmpty { listOf(CreditGroup("Interpretada por", artist.split(", "))) } + listOfNotNull(
        line("Álbum", album?.album ?: track.album), line("Lançamento", album?.released), line("Gravadora", album?.label), line("Direitos", album?.copyright),
        if (state.remoteDevice == null) line("Qualidade do som", actions.services.spotifyQuality()) else null,
    )
    groups to (found != null && album != null)
}

private suspend fun NowPlaying.fileCredits(): List<CreditGroup> {
    val credits = notes()?.credits.orEmpty()
    val performer = if (credits.any { it.role == "Interpretada por" }) null else line("Interpretada por", artist)
    return listOfNotNull(performer) + credits + listOfNotNull(line("Álbum", track.album), line("Arquivo", actions.services.quality()?.summary))
}

private fun line(role: String, text: String?) = text?.let { CreditGroup(role, listOf(it)) }

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp), Arrangement.Center, Alignment.CenterHorizontally, content)

/** O começo e o fim da lista somem aos poucos, em vez de serem cortados. */
private fun Modifier.fadingEdges() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val top = 14.dp.toPx() / size.height
    val bottom = 1 - 34.dp.toPx() / size.height
    if (bottom > top) drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, bottom to Color.Black, 1f to Color.Transparent, endY = size.height), size = Size(size.width, size.height + 2), blendMode = BlendMode.DstIn)
}

private fun gainText(gain: Double): String {
    val half = (abs(gain) * 2).roundToInt()
    return (if (half == 0) "" else if (gain > 0) "+" else "−") + "${half / 2}" + if (half % 2 == 1) ",5" else ""
}

private val PRESETS = listOf(
    "Plano" to List(EqualizerSettings.BAND_COUNT) { 0.0 },
    "Graves profundos" to listOf(7.0, 6.0, 4.0, 1.5, 0.0, -1.5, -1.0, 0.5, 2.0, 3.0),
    "Voz" to listOf(-3.0, -2.0, -1.0, 0.5, 2.0, 3.5, 3.5, 2.0, 0.5, 0.0),
    "Agudos" to listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.5, 2.0, 3.5, 5.0, 5.5),
)
private val KNOB = 8.dp
private const val FILE_ATTEMPTS = 20

/** O verso acende um instante antes de ser cantado. */
private const val AHEAD_MS = 200L
private const val RESUME_FOLLOW_MS = 4_000L
