package player.features

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import player.core.domain.AudioFormat
import player.core.domain.CurrentFavorite
import player.core.domain.FavoritesRepository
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
import player.designsystem.AppTheme
import player.designsystem.Appearance
import player.designsystem.Backdrop
import player.designsystem.BottomFade
import player.designsystem.DetailText
import player.designsystem.LookBackground
import player.designsystem.MiniBlocks
import player.designsystem.NavBar
import player.designsystem.NavItem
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
)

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
    val colors = rememberCoverColors(state.current?.cover(), services.artwork)

    PlayerTheme(appearance.choice, isSystemInDarkTheme(), appearance.reduceMotion, colors) {
        val look = look
        val screen = navigator.current
        val current = state.current
        val overCover = !showWelcome && look.theme == AppTheme.HYPER && screen == Screen.NowPlaying && current != null && !current.isSpotify
        LaunchedEffect(look.dark, overCover) { appearance.setDarkBarIcons(!look.dark && !overCover) }

        if (showWelcome) {
            LookBackground(player = true)
            WelcomeScreen(services.spotify, onWelcomeDone) { navigator.openTab(Tab.HOME) }
            return@PlayerTheme
        }
        CompositionLocalProvider(LocalArtworkLoader provides services.artwork) {
            val backdrop = rememberBackdrop()
            // O player e a fila ocupam a tela toda; nas outras, a barra e o mini player ficam por cima.
            val hasBars = screen != Screen.NowPlaying && screen != Screen.Queue
            var barsHeight by remember { mutableStateOf(0.dp) }
            val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val density = LocalDensity.current
            val keyboard = WindowInsets.ime
            val typing by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
            Box(Modifier.fillMaxSize().imePadding()) {
                // Sem este pedido, o Android pode desenhar as animações a 60 quadros em telas de 120.
                Box(
                    Modifier.fillMaxSize().preferredFrameRate(FrameRateCategory.High)
                        .backdropSource(backdrop, enabled = hasBars && look.theme == AppTheme.HYPER && !look.lite),
                ) {
                    LookBackground(player = false)
                    Screens(navigator, look.lite) { shown ->
                        val full = shown == Screen.NowPlaying || shown == Screen.Queue
                        // Cada tela guarda a própria folga, para nada pular enquanto uma sai e a outra entra.
                        CompositionLocalProvider(LocalBottomSpace provides if (full) system else maxOf(barsHeight, system)) {
                            if (shown == Screen.NowPlaying) LookBackground(player = true)
                            Box(if (shown == Screen.NowPlaying) Modifier else Modifier.statusBarsPadding()) {
                                when (shown) {
                                    Screen.NowPlaying -> NowPlayingScreen(state, actions)
                                    Screen.Queue -> QueueScreen(state, actions)
                                    Screen.Settings -> SettingsScreen(appearance, account.supported, navigator)
                                    Screen.Diagnostics -> Column {
                                        TopBar("Equalizador e diagnóstico", navigator)
                                        diagnostics(Modifier.weight(1f).padding(bottom = LocalBottomSpace.current))
                                    }
                                    Screen.Search -> SearchScreen(account.signedIn, index, access, requestAccess, state, favorites, actions, browser)
                                    Screen.SpotifyHome, Screen.SpotifySaved, Screen.SpotifySetup,
                                    Screen.SpotifyPlaylists, Screen.SpotifyAlbums, is Screen.SpotifyDetail ->
                                        SpotifyContent(shown, state, actions, browser, pairSpotify)
                                    else -> LibraryContent(shown, index, access, readingLibrary, requestAccess, state, favorites, actions)
                                }
                            }
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).preferredFrameRate(FrameRateCategory.High)) {
                    state.error?.let { ErrorBar(it, services.player::dismissError, last = !hasBars) }
                    AnimatedVisibility(
                        hasBars,
                        enter = slideInVertically(tween(420, 140, EASE_OUT)) { it } + fadeIn(tween(200, 140)),
                        exit = slideOutVertically(tween(240, easing = EASE)) { it } + fadeOut(tween(160)),
                    ) {
                        Box(Modifier.onSizeChanged { barsHeight = with(density) { it.height.toDp() } }) {
                            BottomFade(Modifier.matchParentSize())
                            Bars(navigator, typing, current != null, backdrop) { MiniPlayer(state, actions, backdrop, it) }
                        }
                    }
                }
            }
            choosingPlaylist?.let { tracks -> AddToPlaylistDialog(tracks, actions) { choosingPlaylist = null } }
        }
    }
}

/** A barra de abas e, em cima dela, o mini player. Com a tela deitada, um ao lado do outro. */
@Composable
private fun Bars(navigator: Navigator, typing: Boolean, playing: Boolean, backdrop: Backdrop, mini: @Composable (Modifier) -> Unit) {
    val side = if (look.theme == AppTheme.NOTHING) 16.dp else 14.dp
    val nav = @Composable { modifier: Modifier ->
        NavBar(
            listOf(
                NavItem("Início", PlayerIcons.Home, PlayerIcons.HomeFilled),
                NavItem("Buscar", PlayerIcons.Search, PlayerIcons.Search),
                NavItem("Celular", PlayerIcons.Folder, PlayerIcons.FolderFilled),
                NavItem("Ajustes", PlayerIcons.Settings, PlayerIcons.SettingsFilled),
            ),
            navigator.tab.ordinal, { navigator.openTab(Tab.entries[it]) }, backdrop, modifier,
        )
    }
    val window = LocalWindowInfo.current.containerSize
    val area = Modifier.navigationBarsPadding().padding(start = side, end = side, top = 14.dp, bottom = 10.dp)
    if (window.width > window.height) Row(area, Arrangement.spacedBy(10.dp), Alignment.Bottom) {
        if (playing) mini(Modifier.weight(1f))
        if (!typing) nav(Modifier.weight(1f))
    } else Column(area) {
        AnimatedVisibility(playing, enter = expandVertically(tween(380, easing = EASE_OUT)) + fadeIn(tween(260, 80)), exit = shrinkVertically(tween(260, easing = EASE)) + fadeOut(tween(160))) {
            mini(Modifier.padding(bottom = if (typing) 0.dp else 8.dp))
        }
        // Com o teclado aberto, o espaço é dos resultados.
        if (!typing) nav(Modifier)
    }
}

/** Aceleração suave, para o que se move de um lugar a outro. */
private val EASE = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Chega rápido e pousa devagar. */
private val EASE_OUT = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

private data class Shown(val tab: Tab, val depth: Int, val screen: Screen)

/**
 * Troca de tela: o player é uma folha que sobe inteira por cima da lista; entrar e voltar andam para o lado;
 * entre abas, a antiga some antes de a nova aparecer. Guarda a rolagem de cada tela da pilha.
 */
@Composable
private fun Screens(navigator: Navigator, simple: Boolean, content: @Composable (Screen) -> Unit) {
    val holder = rememberSaveableStateHolder()
    AnimatedContent(
        Shown(navigator.tab, navigator.depth, navigator.current), Modifier.fillMaxSize(),
        transitionSpec = {
            val deeper = targetState.depth > initialState.depth
            val change = when {
                simple -> fadeIn(tween(200, 60)) togetherWith fadeOut(tween(90))
                deeper && targetState.screen == Screen.NowPlaying ->
                    slideInVertically(tween(460, easing = EASE_OUT)) { it } togetherWith
                        (scaleOut(tween(460, easing = EASE), 0.95f) + ExitTransition.KeepUntilTransitionsFinished)
                !deeper && initialState.screen == Screen.NowPlaying ->
                    scaleIn(tween(360, easing = EASE), 0.95f) togetherWith slideOutVertically(tween(360, easing = EASE)) { it }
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
            // O player fica por cima da lista, tanto ao subir quanto ao descer.
            change.apply { targetContentZIndex = targetState.depth.toFloat() } using null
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
private fun MiniPlayer(state: PlayerState, actions: TrackActions, backdrop: Backdrop, modifier: Modifier) {
    val track = state.current ?: return
    val look = look
    val open = Modifier.clickable(onClickLabel = "Abrir o player") { actions.navigator.open(Screen.NowPlaying) }
    when (look.theme) {
        AppTheme.HYPER -> Row(
            modifier.glassShadow(35.dp, look).liquidGlass(backdrop, 35.dp).then(open).fillMaxWidth().height(66.dp).padding(start = if (track.isSpotify) 16.dp else 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniTrack(track, Modifier.weight(1f)) { Artwork(it.cover(), Modifier.size(50.dp), shape = if (it.isSpotify) coverShape(CoverSize.ROW, true) else CircleShape) }
            IconButton(actions.player::togglePlayback) { PlayPauseIcon(state, 30.dp, look.colors.text) }
            MiniButton(PlayerIcons.Next, "Próxima", 30.dp, look.colors.text, actions.player::next)
        }
        AppTheme.NOTHING -> {
            val position = rememberPosition(state, actions.player)
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier.clip(shape).background(look.colors.background).border(1.dp, look.colors.line, shape).then(open)
                    .fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 8.dp),
            ) {
                MiniBlocks({ position.value / track.durationMs.coerceAtLeast(1).toFloat() }, track.uri.hashCode().toLong(), Modifier.fillMaxWidth().padding(end = 10.dp).height(20.dp))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MiniTrack(track, Modifier.weight(1f), start = 0.dp)
                    IconButton(actions.player::togglePlayback) { PlayPauseIcon(state, 28.dp, look.colors.accent) }
                    MiniButton(PlayerIcons.Next, "Próxima", 28.dp, look.colors.text, actions.player::next)
                }
            }
        }
        AppTheme.MATERIAL -> Row(
            modifier.shadow(3.dp, RoundedCornerShape(38.dp)).background(look.colors.cardHigh, RoundedCornerShape(38.dp)).clip(RoundedCornerShape(38.dp)).then(open)
                .fillMaxWidth().height(70.dp).padding(start = if (track.isSpotify) 18.dp else 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniTrack(track, Modifier.weight(1f)) { Artwork(it.cover(), Modifier.size(50.dp), shape = if (it.isSpotify) coverShape(CoverSize.ROW, true) else CircleShape) }
            val corner by animateDpAsState(if (state.isPlaying) 19.dp else 27.dp, spring(0.75f, 450f))
            Box(
                Modifier.size(68.dp, 54.dp).clip(RoundedCornerShape(corner)).background(look.colors.accent).clickable(role = Role.Button, onClick = actions.player::togglePlayback),
                contentAlignment = Alignment.Center,
            ) { PlayPauseIcon(state, 28.dp, look.colors.onAccent) }
            MiniButton(PlayerIcons.Next, "Próxima", 28.dp, look.colors.text, actions.player::next)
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
private fun ErrorBar(message: String, dismiss: () -> Unit, last: Boolean) {
    Surface(
        Modifier.padding(horizontal = 14.dp).then(if (last) Modifier.navigationBarsPadding().padding(bottom = 12.dp) else Modifier),
        color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = dismiss) { Icon(PlayerIcons.Close, "Fechar o aviso") }
        }
    }
}
