package player.features

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.RepeatMode
import player.core.domain.SpotifyState
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.DetailText
import player.designsystem.NavItem
import player.designsystem.PlayerIcons
import player.designsystem.SectionBar
import player.designsystem.SeekBar
import player.designsystem.SmallButton
import player.designsystem.TransportButton
import player.designsystem.film
import player.designsystem.look
import player.designsystem.playerSurface
import player.designsystem.soften

/** O que as partes do player mostram, já resolvido. */
internal class NowPlaying(val track: Track, val state: PlayerState, val account: SpotifyState, val actions: TrackActions, val position: State<Long>) {
    val player: PlayerController get() = actions.player
    val navigator get() = actions.navigator
    val artist get() = track.artist ?: UNKNOWN_ARTIST
    val device get() = state.remoteDevice ?: account.deviceName

    /** Começa a rádio e já mostra o que vem nela. */
    fun startRadio() {
        if (!account.canPlay) return openSoundSetup()
        actions.services.spotifyPlayer.playRadio(track)
        navigator.section = PlayerSection.QUEUE
    }

    fun openSoundSetup() {
        navigator.closePlayer()
        navigator.open(Screen.SpotifySetup)
    }
}

@Composable
internal fun NowPlayingScreen(state: PlayerState, account: SpotifyState, actions: TrackActions) {
    val track = state.current
    if (track == null) {
        Column(Modifier.statusBarsPadding()) {
            TopBar("Tocando agora", actions.navigator)
            EmptyMessage("Nada na fila.")
        }
        return
    }
    val now = NowPlaying(track, state, account, actions, rememberPosition(state, actions.player))
    val section = actions.navigator.section
    val findings = remember { Findings() }
    var choosingDevice by remember { mutableStateOf(false) }
    val controlsTop = remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        CoverBackground(track, section == PlayerSection.PLAYER, wide) { controlsTop.floatValue }
        val main: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.fillMaxSize().statusBarsPadding()) {
                Header(now) { choosingDevice = true }
                SectionContent(now, findings, Modifier.weight(1f).fillMaxWidth())
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            main(Modifier.weight(1f))
            Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()), Arrangement.Center) { Controls(now, true) }
        } else Column(Modifier.fillMaxSize()) {
            main(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().onGloballyPositioned { controlsTop.floatValue = it.positionInParent().y }.navigationBarsPadding()) { Controls(now, section == PlayerSection.PLAYER) }
        }
    }
    if (choosingDevice) DeviceSheet(now) { choosingDevice = false }
}

/** A posição, relida quatro vezes por segundo enquanto a tela estiver acesa. */
@Composable
internal fun rememberPosition(state: PlayerState, player: PlayerController): State<Long> {
    val position = remember { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(state.queue.current?.id, state.isPlaying) {
        while (true) {
            // Os quadros param com a tela apagada, e esta leitura para junto.
            withFrameMillis { }
            position.longValue = player.positionMs
            delay(250)
        }
    }
    return position
}

/**
 * A capa de ponta a ponta, que se dissolve nas próprias cores. Nas outras seções restam só as cores.
 * [controlsTop] é onde os controles começam, em pontos da tela.
 */
@Composable
private fun CoverBackground(track: Track, showCover: Boolean, wide: Boolean, controlsTop: () -> Float) {
    val look = look
    val shown by animateFloatAsState(if (showCover) 1f else 0f, tween(if (look.lite) 150 else 380))
    Crossfade(track.cover(), animationSpec = tween(450)) { cover ->
        val image = rememberArtwork(cover, large = true)
        val soft by produceState<ImageBitmap?>(null, image, look.theme) {
            // Só o HyperOS colore a tela inteira: o Nothing é liso e o Material já tira o tema da capa.
            value = if (image == null || look.theme != AppTheme.HYPER) null else withContext(Dispatchers.Default) { soften(image) }
        }
        val veil = look.colors.background
        Canvas(Modifier.fillMaxSize()) {
            val colors = soft ?: return@Canvas
            val end = if (wide) size.height else coverEnd(controlsTop())
            val (from, part) = fillPart(colors, Size(size.width, end))
            drawImage(colors, from, part, dstSize = IntSize(size.width.toInt(), end.toInt() + 1), filterQuality = FilterQuality.Medium)
            // Abaixo da capa, as cores da borda escorrem até o fim da tela.
            drawImage(colors, IntOffset(from.x, colors.height - 1), IntSize(part.width, 1), IntOffset(0, end.toInt()), IntSize(size.width.toInt(), (size.height - end).toInt() + 1), filterQuality = FilterQuality.Medium)
            val top = end / size.height
            val strong = if (look.dark) 0.86f else 0.8f
            drawRect(Brush.verticalGradient(0f to veil.copy(alpha = 0.3f), top * 0.8f to veil.copy(alpha = 0.3f), (top + 0.2f).coerceAtMost(0.95f) to veil.copy(alpha = 0.7f), 1f to veil.copy(alpha = strong)))
            drawRect(veil, alpha = 0.58f * (1 - shown))
        }
        if (shown > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                val space = if (wide) Size(size.width / 2, size.height) else Size(size.width, coverEnd(controlsTop()))
                if (image == null) drawRect(look.colors.cardHigh, size = space) else {
                    val (from, part) = fillPart(image, space)
                    // Acaba antes da máscara, que na última linha deixaria um risco.
                    drawImage(image, from, part, dstSize = IntSize(space.width.toInt(), space.height.toInt() - 3), filterQuality = FilterQuality.Medium)
                }
                drawRect(Brush.verticalGradient(0f to Color(0x73000000), 1f to Color.Transparent, endY = 150.dp.toPx()), size = Size(space.width, 150.dp.toPx()))
                drawRect(
                    Brush.verticalGradient(0.7f to Color.Black, 0.8f to Color(0xC8000000), 0.9f to Color(0x50000000), 0.985f to Color.Transparent, endY = space.height),
                    size = Size(space.width, space.height + 2), blendMode = BlendMode.DstIn,
                )
            }
            if (image == null) Icon(PlayerIcons.Note, null, Modifier.align(BiasAlignment(if (wide) -0.6f else 0f, -0.45f)).size(120.dp), look.colors.muted)
        }
    }
}

/** A capa passa um pouco por trás do nome da música. */
private fun DrawScope.coverEnd(controlsTop: Float) = (controlsTop + 48.dp.toPx()).coerceIn(size.width * 0.5f, size.height)

/** O pedaço da imagem que enche [space] sem esticar. */
private fun fillPart(image: ImageBitmap, space: Size): Pair<IntOffset, IntSize> {
    val scale = maxOf(space.width / image.width, space.height / image.height)
    val wide = (space.width / scale).toInt().coerceIn(1, image.width)
    val tall = (space.height / scale).toInt().coerceIn(1, image.height)
    return IntOffset((image.width - wide) / 2, (image.height - tall) / 2) to IntSize(wide, tall)
}

@Composable
private fun Header(now: NowPlaying, chooseDevice: () -> Unit) {
    val look = look
    val onCover = now.navigator.section == PlayerSection.PLAYER
    val tint = if (onCover) Color.White else look.colors.text
    val fill = if (onCover) Color(0x4D1A1A1A) else look.film
    val shade = if (onCover) Shadow(Color(0x99000000), Offset(0f, 1f), 8f) else null
    Row(
        Modifier.fillMaxWidth().then(LocalSheetDrag.current).padding(horizontal = MARGIN - 3.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        SmallButton(PlayerIcons.Collapse, "Minimizar o player", now.navigator::closePlayer, fill = fill, tint = tint, size = 44.dp, iconSize = 28.dp)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            if (onCover) Text(
                "Reproduzindo em ${now.device}", color = tint, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = look.type.item.copy(fontSize = 15.sp, lineHeight = 19.sp, shadow = shade),
            ) else {
                Text(now.track.title, Modifier.semantics { heading() }, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                DetailText(now.artist)
            }
        }
        val away = now.state.remoteDevice != null
        SmallButton(PlayerIcons.Devices, "Escolher onde tocar", chooseDevice, fill = fill, tint = if (away) ELSEWHERE else tint, size = 44.dp, iconSize = 24.dp)
    }
}

@Composable
private fun SectionContent(now: NowPlaying, findings: Findings, modifier: Modifier) {
    val lite = look.lite
    AnimatedContent(
        now.navigator.section, modifier,
        transitionSpec = {
            val way = if (targetState > initialState) 1 else -1
            val enter = fadeIn(tween(240, 70)) + if (lite) EnterTransition.None else slideInHorizontally(tween(380, easing = EASE_OUT)) { way * it / 10 }
            enter togetherWith fadeOut(tween(100)) using null
        },
    ) { section ->
        when (section) {
            // A capa é desenhada por trás de tudo. Aqui fica só o lugar para arrastar o player.
            PlayerSection.PLAYER -> Box(Modifier.fillMaxSize().then(LocalSheetDrag.current))
            PlayerSection.LYRICS -> LyricsSection(now, findings)
            PlayerSection.QUEUE -> QueueSection(now)
            PlayerSection.EQUALIZER -> EqualizerSection(now)
            PlayerSection.CREDITS -> CreditsSection(now, findings)
        }
    }
}

@Composable
private fun Controls(now: NowPlaying, showInfo: Boolean) = Column(Modifier.padding(horizontal = MARGIN), horizontalAlignment = Alignment.CenterHorizontally) {
    AnimatedVisibility(showInfo, enter = expandVertically(tween(300, easing = EASE)) + fadeIn(tween(200, 80)), exit = shrinkVertically(tween(300, easing = EASE)) + fadeOut(tween(100))) { Info(now) }
    Seek(now, Modifier.padding(top = 16.dp))
    Times(now)
    Transport(now, Modifier.padding(top = 14.dp))
    val sections = listOf(
        NavItem("Player", PlayerIcons.Disc, PlayerIcons.Disc), NavItem("Letra", PlayerIcons.Lyrics, PlayerIcons.Lyrics), NavItem("Fila", PlayerIcons.Queue, PlayerIcons.Queue),
        NavItem("Equalizador", PlayerIcons.Equalizer, PlayerIcons.Equalizer), NavItem("Créditos", PlayerIcons.Info, PlayerIcons.Info),
    )
    SectionBar(sections, now.navigator.section.ordinal, { now.navigator.section = PlayerSection.entries[it] }, Modifier.padding(top = 22.dp, bottom = 14.dp).widthIn(max = 310.dp).fillMaxWidth())
}

/** Nome e artista, com o que se faz com a música. */
@Composable
private fun Info(now: NowPlaying) {
    val look = look
    Row(
        Modifier.fillMaxWidth().playerSurface(RoundedCornerShape(if (look.theme == AppTheme.NOTHING) 16.dp else 36.dp)).heightIn(min = 70.dp).padding(start = 22.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                now.track.title, Modifier.semantics { heading() }.basicMarquee(iterations = if (look.lite) 0 else 2, repeatDelayMillis = 3_000, initialDelayMillis = 2_500),
                style = look.type.item.copy(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold), maxLines = 1,
            )
            DetailText(now.artist, Modifier.padding(top = 1.dp))
        }
        // As peças pequenas se destacam da pílula em que estão.
        val fill = if (look.theme == AppTheme.MATERIAL) look.colors.cardHigh else look.film
        SmallButton(PlayerIcons.Share, "Compartilhar", { now.actions.services.share(now.track) }, fill = fill, size = 40.dp)
        if (now.track.isSpotify) {
            val on = now.state.radioOf != null
            SmallButton(PlayerIcons.Radio, "Começar a rádio desta música", now::startRadio, Modifier.semantics { if (on) stateDescription = "Tocando uma rádio" }, fill, if (on) look.colors.accent else look.colors.text, 40.dp)
        } else SmallButton(PlayerIcons.AddToPlaylist, "Adicionar à playlist", { now.actions.addToPlaylist(listOf(now.track)) }, fill = fill, size = 40.dp)
        val favorite by now.actions.services.favorite.state.collectAsState()
        // Nulo enquanto não se sabe, para não mostrar o coração errado.
        if (favorite != null) SmallButton(
            if (favorite == true) PlayerIcons.Favorite else PlayerIcons.FavoriteOutline, if (favorite == true) "Tirar das favoritas" else "Favoritar",
            now.actions.services.favorite::toggle, fill = fill, tint = if (favorite == true && look.theme != AppTheme.HYPER) look.colors.accent else look.colors.text, size = 40.dp,
        )
    }
}

@Composable
private fun Transport(now: NowPlaying, modifier: Modifier) = Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    val material = look.theme == AppTheme.MATERIAL
    val state = now.state
    ModeButton(PlayerIcons.Shuffle, "Aleatório", if (state.shuffle) "Ligado" else "Desligado", state.shuffle) { now.player.setShuffle(!state.shuffle) }
    Row(horizontalArrangement = Arrangement.spacedBy(if (material) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val side = if (material) 66.dp else 62.dp
        TransportButton(false, now.player::previous, side, if (material) 76.dp else side) { Icon(PlayerIcons.Previous, "Anterior", Modifier.size(34.dp), it) }
        TransportButton(true, now.player::togglePlayback, if (material) 96.dp else 78.dp, if (material) 76.dp else 78.dp, if (material && state.isPlaying) 26.dp else 39.dp) { PlayPauseIcon(state, 42.dp, it) }
        TransportButton(false, now.player::next, side, if (material) 76.dp else side) { Icon(PlayerIcons.Next, "Próxima", Modifier.size(34.dp), it) }
    }
    ModeButton(
        if (state.repeat == RepeatMode.ONE) PlayerIcons.RepeatOne else PlayerIcons.Repeat, "Repetir",
        when (state.repeat) { RepeatMode.OFF -> "Desligado"; RepeatMode.ALL -> "Toda a fila"; RepeatMode.ONE -> "Só esta música" }, state.repeat != RepeatMode.OFF,
    ) {
        now.player.setRepeat(when (state.repeat) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF })
    }
}

/** Só a cor do ícone não bastaria para saber que está ligado. */
@Composable
private fun ModeButton(icon: ImageVector, name: String, status: String, on: Boolean, onClick: () -> Unit) {
    val look = look
    val (fill, tint) = when {
        !on -> Color.Transparent to look.colors.muted
        look.theme == AppTheme.HYPER -> look.colors.text to look.colors.background
        look.theme == AppTheme.NOTHING -> look.colors.solid to look.colors.onSolid
        else -> look.colors.third to look.colors.onThird
    }
    val shown by animateColorAsState(fill, tween(180))
    Box(
        Modifier.size(48.dp).toggleable(on, null, ripple(bounded = false, radius = 22.dp), role = Role.Switch) { onClick() }.semantics { stateDescription = status; contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(38.dp).background(shown, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(23.dp), tint) } }
}

@Composable
private fun Seek(now: NowPlaying, modifier: Modifier) {
    var dragging by remember(now.state.queue.current?.id) { mutableStateOf<Float?>(null) }
    val duration = now.track.durationMs.coerceAtLeast(1)
    // O espaço de toque padrão afastaria os tempos da barra.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 32.dp) {
        SeekBar(
            value = dragging ?: (now.position.value.toFloat() / duration).coerceIn(0f, 1f),
            onChange = { dragging = it },
            onDone = {
                dragging?.let { now.player.seekTo((it * duration).toLong()) }
                dragging = null
            },
            playing = now.state.isPlaying,
            seed = now.track.uri.hashCode().toLong(),
            modifier = modifier.semantics {
                contentDescription = "Posição na música"
                stateDescription = "${clock(now.position.value)} de ${clock(now.track.durationMs)}"
            },
        )
    }
}

@Composable
private fun Times(now: NowPlaying) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    val style = look.type.detail.copy(fontFeatureSettings = "tnum", fontSize = 13.sp, lineHeight = 16.sp)
    Text(clock(now.position.value), color = look.colors.muted, style = style)
    Text(clock(now.track.durationMs), color = look.colors.muted, style = style)
}

internal val MARGIN = 20.dp

/** O verde que o Spotify usa para dizer que o som está em outro aparelho. */
internal val ELSEWHERE = Color(0xFF1ED760)

/** Ao mudar de desenho, um some encolhendo enquanto o outro cresce. */
@Composable
private fun MorphIcon(icon: ImageVector, name: String?, modifier: Modifier, tint: Color) = AnimatedContent(
    icon to name,
    // O nome diz se é outro botão. Trocar o tema muda só o traço, e aí não há o que animar.
    contentKey = { it.second },
    transitionSpec = { (fadeIn(tween(160, 40)) + scaleIn(spring(0.8f, 500f), 0.6f)) togetherWith (fadeOut(tween(110)) + scaleOut(tween(150), 0.6f)) using null },
) { (shown, label) -> Icon(shown, label, modifier, tint) }

@Composable
internal fun PlayPauseIcon(state: PlayerState, size: Dp, tint: Color) = MorphIcon(playIcon(state), playName(state), Modifier.size(size), tint)

@Composable
internal fun playIcon(state: PlayerState) = if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play

internal fun playName(state: PlayerState) = if (state.isPlaying) "Pausar" else "Tocar"
