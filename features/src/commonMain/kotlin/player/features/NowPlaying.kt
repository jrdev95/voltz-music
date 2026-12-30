package player.features

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import player.core.domain.AudioFormat
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.RepeatMode
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.BarButton
import player.designsystem.CookieShape
import player.designsystem.DetailText
import player.designsystem.PlayerIcons
import player.designsystem.SeekBar
import player.designsystem.glassShadow
import player.designsystem.look
import player.designsystem.stillGlass
import player.features.spotify.rememberSpotifyLink

/** O que as três versões da tela mostram, já resolvido. */
private class NowPlaying(
    val track: Track,
    val state: PlayerState,
    val actions: TrackActions,
    val favorite: Boolean?,
    val quality: AudioFormat?,
    val position: State<Long>,
    val openSpotify: () -> Unit,
) {
    val player: PlayerController get() = actions.player
    val startRadio = { actions.services.spotifyPlayer.playRadio(track) }
    val artist get() = track.artist ?: UNKNOWN_ARTIST
}

@Composable
internal fun NowPlayingScreen(state: PlayerState, actions: TrackActions) {
    val track = state.current
    if (track == null) {
        Column(Modifier.statusBarsPadding()) {
            TopBar("Tocando agora", actions.navigator)
            EmptyMessage("Nada na fila.")
        }
        return
    }
    val favorite by actions.services.favorite.state.collectAsState()
    val quality by produceState<AudioFormat?>(null, track.uri) {
        value = null
        // O formato só é conhecido depois que o arquivo começa a ser lido.
        if (!track.isSpotify) while (true) {
            withFrameMillis { }
            value = actions.services.quality()
            delay(1_000)
        }
    }
    val openLink = rememberSpotifyLink()
    val now = NowPlaying(track, state, actions, favorite, quality, rememberPosition(state, actions.player)) { openLink(track.uri) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().then(LocalSheetDrag.current)) { CoverArea(now, wide = true) }
            Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()), Arrangement.Center) { Controls(now) }
        } else Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().then(LocalSheetDrag.current)) { CoverArea(now, wide = false) }
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) { Controls(now) }
        }
    }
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

@Composable
private fun CoverArea(now: NowPlaying, wide: Boolean) {
    val look = look
    val spotify = now.track.isSpotify
    // A capa de ponta a ponta se dissolve no fundo. As do Spotify não podem ser cortadas nem cobertas.
    val immersive = look.theme == AppTheme.HYPER && !spotify
    if (immersive) Crossfade(now.track.cover(), animationSpec = tween(450)) { cover ->
        Artwork(
            cover,
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                // Sem as últimas linhas, ou sobra um fio da capa na emenda.
                clipRect(bottom = size.height - 3) { this@drawWithContent.drawContent() }
                drawRect(Brush.verticalGradient(0f to Color(0x59000000), 0.24f to Color.Transparent))
                drawRect(
                    Brush.verticalGradient(0.62f to Color.Black, 0.77f to Color(0xCC000000), 0.91f to Color(0x44000000), 0.99f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
            CoverSize.PLAYER, RectangleShape,
        )
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Header(now, if (immersive) Color.White else look.colors.text)
        if (!immersive) Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (spotify) 14.dp else if (look.theme == AppTheme.HYPER) 30.dp else 24.dp, vertical = if (wide) 16.dp else 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val cookie = look.theme == AppTheme.MATERIAL && !spotify
            Box(Modifier.aspectRatio(1f)) {
                Crossfade(now.track.cover(), animationSpec = tween(450)) { cover ->
                    Artwork(cover, Modifier.fillMaxSize().padding(if (cookie) 4.dp else 0.dp), CoverSize.PLAYER, if (cookie) CookieShape(12, 0.024f) else coverShape(CoverSize.PLAYER, spotify))
                }
                if (cookie) now.quality?.let { Sticker(it) }
            }
        }
    }
}

@Composable
private fun BoxScope.Sticker(quality: AudioFormat) {
    val (codec, detail) = quality.summary.split(' ', limit = 2).let { it[0] to it.getOrNull(1) }
    Column(
        Modifier.align(Alignment.BottomEnd).offset(10.dp, 2.dp).size(98.dp).rotate(-8f).background(look.colors.third, CookieShape(8, 0.05f)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(codec, color = look.colors.onThird, style = look.type.item.copy(fontWeight = FontWeight.Bold))
        if (detail != null) Text(detail, color = look.colors.onThird, style = look.type.item.copy(fontSize = if (detail.length > 6) 13.sp else 16.sp))
    }
}

@Composable
private fun Header(now: NowPlaying, tint: Color) {
    val navigator = now.actions.navigator
    val material = look.theme == AppTheme.MATERIAL
    Row(Modifier.fillMaxWidth().padding(horizontal = if (material) 24.dp else 14.dp, vertical = 6.dp), Arrangement.SpaceBetween) {
        if (material) BarButton(PlayerIcons.Collapse, "Fechar o player", navigator::back)
        else IconButton(onClick = navigator::back) { Icon(PlayerIcons.Collapse, "Fechar o player", Modifier.size(30.dp), tint) }
        MoreMenu(
            "Opções de ${now.track.title}",
            if (now.track.isSpotify) listOf(MenuOption("Começar uma rádio", now.startRadio), MenuOption("Abrir no Spotify", now.openSpotify))
            else listOf(MenuOption("Adicionar à playlist") { now.actions.addToPlaylist(listOf(now.track)) }) + goTo(now.track, navigator),
            tint = tint,
            contained = material,
        )
    }
}

@Composable
private fun Controls(now: NowPlaying) = when (look.theme) {
    AppTheme.HYPER -> HyperControls(now)
    AppTheme.NOTHING -> NothingControls(now)
    AppTheme.MATERIAL -> MaterialControls(now)
}

// ---------- HyperOS ----------

@Composable
private fun HyperControls(now: NowPlaying) {
    val look = look
    Column(Modifier.padding(horizontal = 30.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title(now.track.title, big = 36, medium = 28, small = 23)
                Text(now.artist, Modifier.padding(top = 2.dp), look.colors.muted, style = look.type.body.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FavoriteButton(now) { IconButton(it) { FavoriteIcon(now, look.colors.text, 30.dp) } }
        }
        Seek(now, Modifier.padding(top = 18.dp))
        Times(now) {
            if (now.track.isSpotify) SpotifyLink(now) else now.quality?.let { DetailText(it.summary) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            ShuffleButton(now)
            GlassButton(PlayerIcons.Previous, "Anterior", 66.dp, 34.dp, onClick = now.player::previous)
            GlassButton(playIcon(now.state), playName(now.state), 98.dp, 48.dp, strong = true, now.player::togglePlayback)
            GlassButton(PlayerIcons.Next, "Próxima", 66.dp, 34.dp, onClick = now.player::next)
            RepeatButton(now)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 24.dp).glassShadow(34.dp, look).stillGlass(RoundedCornerShape(34.dp), look).height(68.dp).padding(horizontal = 20.dp),
            Arrangement.SpaceEvenly, Alignment.CenterVertically,
        ) {
            if (!now.track.isSpotify) {
                IconButton(onClick = { now.actions.navigator.open(Screen.Diagnostics) }) { Icon(PlayerIcons.Equalizer, "Equalizador", Modifier.size(25.dp)) }
                IconButton(onClick = { now.actions.addToPlaylist(listOf(now.track)) }) { Icon(PlayerIcons.AddToPlaylist, "Adicionar à playlist", Modifier.size(25.dp)) }
            }
            else IconButton(onClick = now.startRadio) { Icon(PlayerIcons.Radio, "Começar uma rádio", Modifier.size(25.dp)) }
            IconButton(onClick = { now.actions.navigator.open(Screen.Queue) }) { Icon(PlayerIcons.Queue, "Fila", Modifier.size(25.dp)) }
        }
    }
}

@Composable
private fun GlassButton(icon: ImageVector, name: String, size: Dp, iconSize: Dp, strong: Boolean = false, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val shown by animateDpAsState(if (pressed) size * 0.93f else size, spring(0.8f, 600f))
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(shown).glassShadow(size / 2, look).stillGlass(CircleShape, look, strong).clickable(press, ripple(), role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { MorphIcon(icon, name, Modifier.size(iconSize), look.colors.text) }
    }
}

// ---------- Nothing ----------

@Composable
private fun NothingControls(now: NowPlaying) {
    val look = look
    Column(Modifier.padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            val shown = clock(now.position.value)
            Text(shown, Modifier.offset((-4).dp), style = look.type.dots.copy(fontSize = if (shown.length > 5) 52.sp else 74.sp, lineHeight = 74.sp), maxLines = 1, softWrap = false)
            Column(Modifier.padding(bottom = 8.dp), horizontalAlignment = Alignment.End) {
                val lines = if (now.track.isSpotify) listOf("Spotify") else now.quality?.let { format ->
                    listOfNotNull(format.codec, format.bitsPerSample?.let { "$it bits" }, format.sampleRateHz?.let { AudioFormat("", it).summary.trim() })
                }.orEmpty()
                lines.forEach { DetailText(it) }
                DetailText(clock(now.track.durationMs), color = look.colors.text)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(now.track.title, Modifier.semantics { heading() }, style = look.type.item.copy(fontSize = 24.sp, lineHeight = 29.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                DetailText(now.artist, Modifier.padding(top = 2.dp))
            }
            FavoriteButton(now) { IconButton(it) { FavoriteIcon(now, if (now.favorite == true) look.colors.accent else look.colors.text, 26.dp) } }
        }
        Seek(now, Modifier.padding(top = 12.dp))
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            ShuffleButton(now)
            Outlined(PlayerIcons.Previous, "Anterior", now.player::previous)
            Box(
                Modifier.size(96.dp, 64.dp).clip(RoundedCornerShape(32.dp)).background(look.colors.accent).clickable(role = Role.Button, onClick = now.player::togglePlayback),
                contentAlignment = Alignment.Center,
            ) { PlayPauseIcon(now.state, 38.dp, look.colors.onAccent) }
            Outlined(PlayerIcons.Next, "Próxima", now.player::next)
            RepeatButton(now)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), Arrangement.SpaceBetween) {
            if (now.track.isSpotify) {
                Word("Abrir no Spotify", now.openSpotify)
                Word("Rádio", now.startRadio)
            } else {
                Word("Equalizador") { now.actions.navigator.open(Screen.Diagnostics) }
                Word("Playlist") { now.actions.addToPlaylist(listOf(now.track)) }
            }
            Word("Fila") { now.actions.navigator.open(Screen.Queue) }
        }
    }
}

@Composable
private fun Outlined(icon: ImageVector, name: String, onClick: () -> Unit) = Box(
    Modifier.size(64.dp).clip(CircleShape).border(1.dp, look.colors.line, CircleShape).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, name, Modifier.size(30.dp), tint = look.colors.text) }

@Composable
private fun Word(text: String, onClick: () -> Unit) =
    Box(Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), contentAlignment = Alignment.Center) { DetailText(text, color = look.colors.text) }

// ---------- Material 3 Expressive ----------

@Composable
private fun MaterialControls(now: NowPlaying) {
    val look = look
    Column(Modifier.padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Title(now.track.title, big = 44, medium = 32, small = 25)
                Text(now.artist, Modifier.padding(top = 2.dp), look.colors.muted, style = look.type.body.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FavoriteButton(now) { toggle ->
                val on = now.favorite == true
                Box(
                    Modifier.size(76.dp).background(if (on) look.colors.second else look.colors.cardHigh, CookieShape(4, 0.07f)).clip(CircleShape).clickable(role = Role.Button, onClick = toggle),
                    contentAlignment = Alignment.Center,
                ) { FavoriteIcon(now, if (on) look.colors.onSecond else look.colors.text, 30.dp) }
            }
        }
        Seek(now, Modifier.padding(top = 12.dp))
        Times(now) { if (now.track.isSpotify) SpotifyLink(now) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(100.dp), Arrangement.spacedBy(8.dp)) {
            Block(PlayerIcons.Previous, "Anterior", look.colors.second, look.colors.onSecond, 44.dp, 38.dp, Modifier.weight(0.9f), now.player::previous)
            Block(playIcon(now.state), playName(now.state), look.colors.accent, look.colors.onAccent, if (now.state.isPlaying) 34.dp else 50.dp, 54.dp, Modifier.weight(1.8f), now.player::togglePlayback)
            Block(PlayerIcons.Next, "Próxima", look.colors.second, look.colors.onSecond, 44.dp, 38.dp, Modifier.weight(0.9f), now.player::next)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp).background(look.colors.card, RoundedCornerShape(32.dp)).height(64.dp).padding(8.dp),
            Arrangement.spacedBy(4.dp),
        ) {
            Tool(PlayerIcons.Shuffle, "Aleatório", now.state.shuffle, onOff(now.state.shuffle)) { now.player.setShuffle(!now.state.shuffle) }
            Tool(repeatIcon(now.state), "Repetir", now.state.repeat != RepeatMode.OFF, repeatStatus(now.state)) { now.player.setRepeat(nextRepeat(now.state)) }
            Row(
                Modifier.weight(1.9f).fillMaxHeight().clip(CircleShape).background(look.colors.cardHigh).clickable(role = Role.Button) { now.actions.navigator.open(Screen.Queue) },
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                Icon(PlayerIcons.Queue, null)
                Text("Fila", style = look.type.button)
            }
            if (!now.track.isSpotify) {
                Tool(PlayerIcons.AddToPlaylist, "Adicionar à playlist", false) { now.actions.addToPlaylist(listOf(now.track)) }
                Tool(PlayerIcons.Equalizer, "Equalizador", false) { now.actions.navigator.open(Screen.Diagnostics) }
            } else Tool(PlayerIcons.Radio, "Começar uma rádio", false, onClick = now.startRadio)
        }
    }
}

/** Botão grande que muda de forma ao apertar. */
@Composable
private fun Block(icon: ImageVector, name: String, fill: Color, tint: Color, corner: Dp, iconSize: Dp, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val round by animateDpAsState(if (pressed) 18.dp else corner, spring(0.75f, 450f))
    val shape: Shape = RoundedCornerShape(round.coerceAtLeast(0.dp))
    Box(
        modifier.fillMaxHeight().clip(shape).background(fill).clickable(press, ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { MorphIcon(icon, name, Modifier.size(iconSize), tint) }
}

@Composable
private fun RowScope.Tool(icon: ImageVector, name: String, on: Boolean, status: String? = null, onClick: () -> Unit) {
    val corner by animateDpAsState(if (on) 16.dp else 24.dp, spring(0.8f, 480f))
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(corner)).background(if (on) look.colors.third else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).semantics { status?.let { stateDescription = it } },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, name, tint = if (on) look.colors.onThird else look.colors.text) }
}

// ---------- partes comuns ----------

@Composable
private fun Title(text: String, big: Int, medium: Int, small: Int) {
    val size = if (text.length <= 13) big else if (text.length <= 26) medium else small
    Text(
        text, Modifier.semantics { heading() },
        style = look.type.title.copy(fontSize = size.sp, lineHeight = 1.1.em), maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Seek(now: NowPlaying, modifier: Modifier) {
    var dragging by remember(now.state.queue.current?.id) { mutableStateOf<Float?>(null) }
    val duration = now.track.durationMs.coerceAtLeast(1)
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

@Composable
private fun Times(now: NowPlaying, middle: @Composable () -> Unit) {
    val style = look.type.detail.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", fontSize = 14.sp)
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(now.position.value), Modifier.weight(1f), look.colors.muted, style = style)
        middle()
        Text(clock(now.track.durationMs), Modifier.weight(1f), look.colors.muted, style = style, textAlign = TextAlign.End)
    }
}

/** O Spotify pede que as músicas dele tenham crédito e um caminho para o app dele. */
@Composable
private fun SpotifyLink(now: NowPlaying) = Row(
    Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = now.openSpotify).heightIn(min = 36.dp).padding(horizontal = 12.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    DetailText("Abrir no Spotify", color = look.colors.text)
    Icon(PlayerIcons.OpenOutside, null, Modifier.size(16.dp))
}

@Composable
private fun FavoriteButton(now: NowPlaying, button: @Composable (toggle: () -> Unit) -> Unit) {
    // Nulo enquanto não se sabe, para não mostrar o coração errado.
    if (now.favorite != null) button(now.actions.services.favorite::toggle)
}

@Composable
private fun FavoriteIcon(now: NowPlaying, tint: Color, size: Dp) = Icon(
    if (now.favorite == true) PlayerIcons.Favorite else PlayerIcons.FavoriteOutline,
    if (now.favorite == true) "Tirar das favoritas" else "Favoritar", Modifier.size(size), tint,
)

@Composable
private fun ShuffleButton(now: NowPlaying) =
    ModeButton(PlayerIcons.Shuffle, "Aleatório", onOff(now.state.shuffle), now.state.shuffle) { now.player.setShuffle(!now.state.shuffle) }

@Composable
private fun RepeatButton(now: NowPlaying) =
    ModeButton(repeatIcon(now.state), "Repetir", repeatStatus(now.state), now.state.repeat != RepeatMode.OFF) { now.player.setRepeat(nextRepeat(now.state)) }

@Composable
private fun ModeButton(icon: ImageVector, name: String, status: String, on: Boolean, onClick: () -> Unit) {
    val tint = when {
        !on -> look.colors.muted
        look.theme == AppTheme.NOTHING -> look.colors.accent
        else -> look.colors.text
    }
    IconButton(onClick = onClick, Modifier.semantics { stateDescription = status }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, name, Modifier.size(26.dp), tint)
            // Só a cor não bastaria para saber que está ligado.
            if (on) Box(Modifier.offset(y = 18.dp).size(5.dp).background(tint, CircleShape))
        }
    }
}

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

@Composable
private fun repeatIcon(state: PlayerState) = if (state.repeat == RepeatMode.ONE) PlayerIcons.RepeatOne else PlayerIcons.Repeat

private fun onOff(on: Boolean) = if (on) "Ligado" else "Desligado"

private fun repeatStatus(state: PlayerState) = when (state.repeat) {
    RepeatMode.OFF -> "Desligado"
    RepeatMode.ALL -> "Toda a fila"
    RepeatMode.ONE -> "Só esta música"
}

private fun nextRepeat(state: PlayerState) = when (state.repeat) {
    RepeatMode.OFF -> RepeatMode.ALL
    RepeatMode.ALL -> RepeatMode.ONE
    RepeatMode.ONE -> RepeatMode.OFF
}
