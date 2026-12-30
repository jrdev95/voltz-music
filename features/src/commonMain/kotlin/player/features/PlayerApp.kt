package player.features

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import player.core.domain.AudioFormat
import player.core.domain.CurrentFavorite
import player.core.domain.FavoritesRepository
import player.core.domain.FileNotes
import player.core.domain.HistoryRepository
import player.core.domain.LibraryIndex
import player.core.domain.LibraryRepository
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.PlaylistsRepository
import player.core.domain.SpotifyAccount
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyPlayer
import player.core.domain.Track
import player.core.dsp.EqualizerSettings
import player.designsystem.AppTheme
import player.designsystem.Appearance
import player.designsystem.Backdrop
import player.designsystem.BottomFade
import player.designsystem.DetailText
import player.designsystem.LookBackground
import player.designsystem.MiniBlocks
import player.designsystem.PlayerIcons
import player.designsystem.PlayerTheme
import player.designsystem.backdropSource
import player.designsystem.glassShadow
import player.designsystem.liquidGlass
import player.designsystem.look
import player.designsystem.rememberBackdrop
import player.features.spotify.SpotifyBrowser
import player.features.spotify.SpotifyContent
import player.features.spotify.WelcomeScreen

/** O que as telas usam, sem saber de onde vem. */
class PlayerServices(
    val player: PlayerController,
    val library: LibraryRepository,
    val favorites: FavoritesRepository,
    val playlists: PlaylistsRepository,
    val history: HistoryRepository,
    val artwork: ArtworkLoader,
    val favorite: CurrentFavorite,
    val spotify: SpotifyAccount,
    val spotifyCatalog: SpotifyCatalog,
    val spotifyPlayer: SpotifyPlayer,
    /** O formato do arquivo que está tocando, ou nulo se ainda não se sabe. */
    val quality: () -> AudioFormat?,
    /** O arquivo que o Spotify mandou para este aparelho, como "Muito alta, Ogg Vorbis de 320 kbps". */
    val spotifyQuality: () -> String?,
    /** Letra e créditos guardados no arquivo que está tocando. Nulo enquanto ele não foi aberto. */
    val notes: () -> FileNotes?,
    val equalizer: EqualizerHost,
    val share: (Track) -> Unit,
    /** Abre a escolha de fone ou caixa do sistema. Falso se ele não tem uma. */
    val openSoundOutput: () -> Boolean,
)

interface EqualizerHost {
    var settings: EqualizerSettings
}

enum class LibraryAccess { GRANTED, NOT_ASKED, DENIED }

/** Ações sobre músicas, iguais em todas as listas. */
internal class TrackActions(
    val services: PlayerServices,
    val navigator: Navigator,
    private val scope: CoroutineScope,
    val addToPlaylist: (List<Track>) -> Unit,
) {
    val player get() = services.player

    fun setFavorite(track: Track, favorite: Boolean) = run { services.favorites.set(track.id, favorite) }

    /** Alterações no banco terminam mesmo que a tela feche. */
    fun run(block: suspend () -> Unit) { scope.launch { block() } }
}

/** O que o app precisa do aparelho para se vestir. */
class AppearanceHost(
    val choice: Appearance,
    val change: (Appearance) -> Unit,
    val reduceMotion: Boolean,
    /** Pede ícones escuros ou claros na barra de status. */
    val setDarkBarIcons: (Boolean) -> Unit,
)

/**
 * [scope] precisa durar mais que a tela. [diagnostics] mostra o diagnóstico, que depende da plataforma.
 * [showWelcome] vale até a primeira escolha da pessoa. [pairSpotify] pede a permissão de rede, se preciso, e conecta.
 */
@Composable
fun PlayerApp(
    services: PlayerServices,
    navigator: Navigator,
    appearance: AppearanceHost,
    access: LibraryAccess,
    readingLibrary: Boolean,
    requestAccess: () -> Unit,
    scope: CoroutineScope,
    showWelcome: Boolean,
    onWelcomeDone: () -> Unit,
    pairSpotify: () -> Unit,
    diagnostics: @Composable (Modifier) -> Unit,
) {
    val index by services.library.index.collectAsState(null)
    val state by services.player.state.collectAsState()
    val favoriteIds by services.favorites.observe().collectOnce(emptyList())
    val favorites = remember(favoriteIds) { favoriteIds.toSet() }
    var choosingPlaylist by remember { mutableStateOf<List<Track>?>(null) }
    val actions = remember(services, navigator, scope) {
        TrackActions(services, navigator, scope) { choosingPlaylist = it }
    }

    val account by services.spotify.state.collectAsState()
    // Outra conta, ou mais acesso, pede dados novos.
    val browser = remember(services, scope, account.signedIn, account.needsNewSignIn) { SpotifyBrowser(services.spotifyCatalog, scope) }
    val uiScope = rememberCoroutineScope()
    val colors = rememberCoverColors(state.current?.cover(), services.artwork)

    PlayerTheme(appearance.choice, isSystemInDarkTheme(), appearance.reduceMotion, colors) {
        val look = look
        val current = state.current
        val open = navigator.playerOpen
        // A capa vai até o alto da tela, atrás da barra de status.
        val overCover = !showWelcome && open && navigator.section == PlayerSection.PLAYER && current != null
        LaunchedEffect(look.dark, overCover) { appearance.setDarkBarIcons(!look.dark && !overCover) }

        if (showWelcome) {
            LookBackground(player = true)
            WelcomeScreen(services.spotify, onWelcomeDone) {
                navigator.openTab(Tab.HOME)
                if (!account.canPlay) navigator.open(Screen.SpotifySetup)
            }
            return@PlayerTheme
        }
        // O outro aparelho não avisa o que mudou: o app pergunta, só com a tela acesa.
        LaunchedEffect(state.remoteDevice != null) {
            while (state.remoteDevice != null) {
                withFrameMillis { }
                services.spotifyPlayer.refreshRemote()
                delay(REMOTE_EVERY_MS)
            }
        }
        // A foto e os amigos aparecem no alto de todas as abas.
        LaunchedEffect(browser, account.signedIn) { if (account.signedIn && browser.home == null) browser.loadHome() }

        CompositionLocalProvider(LocalArtworkLoader provides services.artwork) {
            val backdrop = rememberBackdrop()
            val density = LocalDensity.current
            val fold = remember(density) { BarsFold(with(density) { 24.dp.toPx() }) }
            val sheet = remember { PlayerSheet(uiScope, navigator.playerOpen) }
            LaunchedEffect(open, look.lite) { sheet.settle(open, null, look.lite) }
            val release = { opens: Boolean, velocity: Float ->
                if (!opens) navigator.closePlayer() else if (!navigator.playerOpen) navigator.open(Screen.NowPlaying)
                // Com o dedo, a folha continua na velocidade em que vinha.
                uiScope.launch { sheet.settle(opens, velocity, look.lite) }
                Unit
            }
            var barsHeight by remember { mutableStateOf(0.dp) }
            val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val keyboard = WindowInsets.ime
            val typing by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
            Box(Modifier.fillMaxSize().imePadding()) {
                // Sem este pedido, o Android pode desenhar as animações a 60 quadros em telas de 120.
                Box(Modifier.fillMaxSize().hiddenBehind(sheet).preferredFrameRate(FrameRateCategory.High).nestedScroll(fold.scroll)) {
                    Box(Modifier.fillMaxSize().backdropSource(backdrop, enabled = look.theme == AppTheme.HYPER && !look.lite)) {
                        LookBackground(player = false)
                        CompositionLocalProvider(
                            LocalBottomSpace provides maxOf(barsHeight, system),
                            LocalRootActions provides { if (account.supported) HeaderActions(account.signedIn, browser, navigator) else SettingsButton(null, navigator) },
                        ) {
                            Screens(Shown(navigator.tab, navigator.baseDepth, navigator.base), look.lite) { shown ->
                                Box(Modifier.statusBarsPadding()) {
                                    when (shown) {
                                        Screen.Settings -> SettingsScreen(account, browser.home, navigator)
                                        Screen.Appearance -> AppearanceScreen(appearance, navigator)
                                        Screen.Diagnostics -> DiagnosticsPage(navigator, diagnostics)
                                        Screen.Search -> SearchScreen(account.signedIn, index, access, requestAccess, state, favorites, actions, browser)
                                        Screen.SpotifyHome, Screen.SpotifyNews, Screen.SpotifyRadio, Screen.SpotifyPeople, Screen.SpotifySaved, Screen.SpotifySetup,
                                        Screen.SpotifyPlaylists, Screen.SpotifyAlbums, is Screen.SpotifyDetail ->
                                            SpotifyContent(shown, state, actions, browser, pairSpotify)
                                        else -> LibraryContent(shown, index, access, readingLibrary, requestAccess, state, favorites, actions)
                                    }
                                }
                            }
                        }
                    }
                    Box(
                        Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = (1 - sheet.value * 4).coerceAtLeast(0f) }.onSizeChanged {
                            // A folga das listas é a da barra inteira: mudar com ela encolhendo faria a lista pular.
                            if (fold.amount.value == 0f) barsHeight = with(density) { it.height.toDp() }
                        },
                    ) {
                        BottomFade(Modifier.matchParentSize())
                        Bars(navigator, typing, current != null, backdrop, fold) { modifier, folded ->
                            MiniPlayer(state, actions, backdrop, modifier.miniOf(sheet).dragsSheet(sheet, release), folded)
                        }
                    }
                }
                if (open || sheet.visible) PlayerSheetBox(sheet, look.lite, { LookBackground(player = true) }) {
                    CompositionLocalProvider(LocalBottomSpace provides system, LocalSheetDrag provides Modifier.dragsSheet(sheet, release)) {
                        NowPlayingScreen(state, account, actions)
                    }
                }
                state.error?.let { ErrorBar(it, services.player::dismissError, Modifier.align(Alignment.BottomCenter).padding(bottom = if (open) system + 12.dp else maxOf(barsHeight, system))) }
            }
            choosingPlaylist?.let { tracks -> AddToPlaylistDialog(tracks, actions) { choosingPlaylist = null } }
        }
    }
}

/** Aceleração suave, para o que se move de um lugar a outro. */
internal val EASE = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Chega rápido e pousa devagar. */
internal val EASE_OUT = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

private const val REMOTE_EVERY_MS = 5_000L

internal data class Shown(val tab: Tab, val depth: Int, val screen: Screen)

/** Enquanto o player cobre a tela, o que está atrás não é desenhado nem lido em voz alta, mas guarda o lugar. */
@Composable
private fun Modifier.hiddenBehind(sheet: PlayerSheet): Modifier =
    drawWithContent { if (!sheet.covering) drawContent() }.then(if (sheet.covering) Modifier.clearAndSetSemantics {} else Modifier)

@Composable
private fun DiagnosticsPage(navigator: Navigator, diagnostics: @Composable (Modifier) -> Unit) = Column {
    TopBar("Equalizador e diagnóstico", navigator)
    diagnostics(Modifier.weight(1f).padding(bottom = LocalBottomSpace.current))
}

/** Troca de tela: entrar e voltar andam para o lado; entre abas, a antiga some antes de a nova aparecer. Guarda a rolagem de cada tela da pilha. */
@Composable
private fun Screens(now: Shown, simple: Boolean, content: @Composable (Screen) -> Unit) {
    val holder = rememberSaveableStateHolder()
    AnimatedContent(
        now, Modifier.fillMaxSize(),
        transitionSpec = {
            val deeper = targetState.depth > initialState.depth
            val change = when {
                simple -> fadeIn(tween(200, 60)) togetherWith fadeOut(tween(90))
                targetState.tab != initialState.tab -> {
                    val way = if (targetState.tab > initialState.tab) 1 else -1
                    (slideInHorizontally(tween(340, 40, EASE_OUT)) { way * it / 14 } + fadeIn(tween(220, 70))) togetherWith fadeOut(tween(90))
                }
                else -> {
                    val way = if (deeper) 1 else -1
                    (slideInHorizontally(tween(400, easing = EASE_OUT)) { way * it / 6 } + fadeIn(tween(240, 50))) togetherWith
                        (slideOutHorizontally(tween(400, easing = EASE_OUT)) { -way * it / 10 } + fadeOut(tween(110)))
                }
            }
            change using null
        },
    ) { shown ->
        holder.SaveableStateProvider("${shown.depth} ${encode(shown.screen)}") {
            // A tela que sai continua como era, mesmo com o navegador já em outra.
            CompositionLocalProvider(LocalInnerScreen provides (shown.depth > 1)) { Box(Modifier.fillMaxSize()) { content(shown.screen) } }
        }
    }
}

@Composable
private fun LibraryContent(
    screen: Screen,
    index: LibraryIndex?,
    access: LibraryAccess,
    reading: Boolean,
    requestAccess: () -> Unit,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
) {
    when {
        access != LibraryAccess.GRANTED -> Column {
            TopBar("Celular", actions.navigator)
            AccessRequest(access, requestAccess)
        }
        index == null -> Unit
        screen == Screen.Library -> LibraryScreen(index, reading, state, favorites, actions)
        else -> CollectionScreen(screen, index, state, favorites, actions)
    }
}

@Composable
private fun MiniPlayer(state: PlayerState, actions: TrackActions, backdrop: Backdrop, modifier: Modifier, folded: Boolean) {
    val track = state.current ?: return
    val look = look
    val open = Modifier.clickable(onClickLabel = "Abrir o player") { actions.navigator.open(Screen.NowPlaying) }
    val soft = spring<Dp>(0.92f, 300f)
    val height by animateDpAsState(if (folded) 56.dp else if (look.theme == AppTheme.MATERIAL) 70.dp else 66.dp, soft)
    val cover by animateDpAsState(if (folded) 40.dp else 50.dp, soft)
    val next = @Composable { size: Dp ->
        AnimatedVisibility(!folded, enter = expandHorizontally(tween(260, easing = EASE)) + fadeIn(tween(180, 80)), exit = shrinkHorizontally(tween(260, easing = EASE)) + fadeOut(tween(110))) {
            MiniButton(PlayerIcons.Next, "Próxima", size, look.colors.text, actions.player::next)
        }
    }
    when (look.theme) {
        AppTheme.HYPER -> Row(
            modifier.glassShadow(35.dp, look).liquidGlass(backdrop, 35.dp).then(open).fillMaxWidth().height(height).padding(start = if (track.isSpotify) 16.dp else 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniTrack(track, Modifier.weight(1f)) { Artwork(it.cover(), Modifier.size(cover), shape = if (it.isSpotify) coverShape(CoverSize.ROW, true) else CircleShape) }
            IconButton(actions.player::togglePlayback) { PlayPauseIcon(state, 30.dp, look.colors.text) }
            next(30.dp)
        }
        AppTheme.NOTHING -> {
            val position = rememberPosition(state, actions.player)
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier.clip(shape).background(look.colors.background).border(1.dp, look.colors.line, shape).then(open)
                    .fillMaxWidth().padding(start = 16.dp, end = 6.dp),
            ) {
                AnimatedVisibility(!folded, enter = expandVertically(tween(300, easing = EASE)) + fadeIn(tween(200, 80)), exit = shrinkVertically(tween(300, easing = EASE)) + fadeOut(tween(110))) {
                    MiniBlocks({ position.value / track.durationMs.coerceAtLeast(1).toFloat() }, track.uri.hashCode().toLong(), Modifier.fillMaxWidth().padding(end = 10.dp, top = 14.dp).height(20.dp))
                }
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MiniTrack(track, Modifier.weight(1f), start = 0.dp)
                    IconButton(actions.player::togglePlayback) { PlayPauseIcon(state, 28.dp, look.colors.accent) }
                    next(28.dp)
                }
            }
        }
        AppTheme.MATERIAL -> Row(
            modifier.shadow(3.dp, RoundedCornerShape(38.dp)).background(look.colors.cardHigh, RoundedCornerShape(38.dp)).clip(RoundedCornerShape(38.dp)).then(open)
                .fillMaxWidth().height(height).padding(start = if (track.isSpotify) 18.dp else 8.dp, end = if (folded) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniTrack(track, Modifier.weight(1f)) { Artwork(it.cover(), Modifier.size(cover), shape = if (it.isSpotify) coverShape(CoverSize.ROW, true) else CircleShape) }
            val corner by animateDpAsState(if (state.isPlaying) 19.dp else 27.dp, spring(0.75f, 450f))
            Box(
                Modifier.size(if (folded) 50.dp else 68.dp, if (folded) 46.dp else 54.dp).clip(RoundedCornerShape(corner)).background(look.colors.accent).clickable(role = Role.Button, onClick = actions.player::togglePlayback),
                contentAlignment = Alignment.Center,
            ) { PlayPauseIcon(state, 28.dp, look.colors.onAccent) }
            next(28.dp)
        }
    }
}

/** Capa e nome trocam juntos quando a música muda. */
@Composable
private fun MiniTrack(track: Track, modifier: Modifier, start: Dp = 14.dp, cover: @Composable (Track) -> Unit = {}) = AnimatedContent(
    track, modifier, contentKey = { it.uri },
    transitionSpec = { fadeIn(tween(300, 60)) togetherWith fadeOut(tween(200)) using null },
) { shown ->
    Row(verticalAlignment = Alignment.CenterVertically) {
        cover(shown)
        MiniText(shown, Modifier.weight(1f), start)
    }
}

@Composable
private fun MiniText(track: Track, modifier: Modifier, start: Dp = 14.dp) = Column(modifier.padding(start = start, end = 8.dp)) {
    Text(track.title, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
    DetailText(track.artist ?: UNKNOWN_ARTIST, Modifier.padding(top = 1.dp))
}

@Composable
private fun MiniButton(icon: ImageVector, name: String, size: Dp, tint: Color, onClick: () -> Unit) =
    IconButton(onClick = onClick) { Icon(icon, name, Modifier.size(size), tint) }

@Composable
private fun ErrorBar(message: String, dismiss: () -> Unit, modifier: Modifier) {
    Surface(
        modifier.padding(horizontal = 14.dp),
        color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = dismiss) { Icon(PlayerIcons.Close, "Fechar o aviso") }
        }
    }
}
