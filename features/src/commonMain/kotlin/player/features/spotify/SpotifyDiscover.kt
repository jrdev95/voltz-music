package player.features.spotify

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import player.core.domain.PlayerState
import player.core.domain.SpotifyEngine
import player.core.domain.SpotifyFriend
import player.core.domain.SpotifyState
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.DetailSentence
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.Place
import player.designsystem.PlayerIcons
import player.designsystem.PullRefresh
import player.designsystem.Waiting
import player.designsystem.WithContentColor
import player.designsystem.cardSurface
import player.designsystem.look
import player.designsystem.rowSurface
import player.features.Artwork
import player.features.Cover
import player.features.EmptyMessage
import player.features.Hero
import player.features.HeroItem
import player.features.FriendPhoto
import player.features.MenuOption
import player.features.MoreMenu
import player.features.Navigator
import player.features.Screen
import player.features.SectionTitle
import player.features.TopBar
import player.features.TrackActions
import player.features.cover
import player.features.listPadding

@Composable
internal fun NewsScreen(navigator: Navigator, browser: SpotifyBrowser) {
    val home = browser.home
    val news = browser.news
    // Os lançamentos partem dos artistas da pessoa, que vêm com a página inicial.
    LaunchedEffect(browser, home, browser.homeError) { if (news == null && (home != null || browser.homeError != null)) browser.loadNews() }
    TopBar("Novidades", navigator, above = { DetailText("Spotify") })
    PullRefresh(browser.refreshingNews, browser::refreshNews) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
            browser.newsError?.let { item(key = "erro") { Failure(it, browser::loadNews) } }
            if (news == null) {
                if (browser.newsError == null) item(key = "carregando") { Loading() }
                return@LazyColumn
            }
            if (news.forYou.isNotEmpty()) item(key = "seus") {
                SectionTitle("Dos artistas que você ouve")
                Hero(news.forYou.take(10).map { album -> HeroItem(Cover(album.uri, album.coverUrl), album.title, album.detail) { navigator.open(Screen.SpotifyDetail(album)) } })
            }
            carousel("Saíram nas últimas duas semanas", news.everyone, navigator, CoverWidth.BIG)
            carousel("Mais dos seus artistas", news.forYou.drop(10), navigator)
            if (news.forYou.isEmpty() && news.everyone.isEmpty()) item(key = "vazio") { EmptyMessage("Nenhum lançamento encontrado agora.") }
        }
    }
}

@Composable
internal fun RadioScreen(state: PlayerState, navigator: Navigator, browser: SpotifyBrowser, player: Playback) {
    val home = browser.home
    TopBar("Rádio", navigator, above = { DetailText("Spotify") })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        state.current?.takeIf { it.isSpotify }?.let { track -> item(key = "atual") { CurrentRadio(track) { player.radio(track) } } }
        browser.radioError?.let { item(key = "erro") { Failure(it, null) } }
        if (home == null) {
            item(key = "carregando") { browser.homeError?.let { Failure(it, browser::loadHome) } ?: Loading() }
            return@LazyColumn
        }
        if (home.topArtists.isNotEmpty()) item(key = "artistas") {
            SectionTitle("Pelos seus artistas")
            Hero(
                home.topArtists.take(10).map { artist ->
                    val detail = if (browser.tuning == artist.uri) "Procurando a primeira música" else "Toque para começar"
                    HeroItem(Cover(artist.uri, artist.coverUrl), "Rádio de ${artist.title}", detail) { player.radioOf(artist, browser) }
                },
            )
        }
        if (home.topTracks.isNotEmpty()) item(key = "musicas") { SectionTitle("Por uma música") }
        itemsIndexed(home.topTracks) { i, track -> SpotifyTrackRow(track, state, player, Place.of(i, home.topTracks.size)) { player.radio(track) } }
        if (home.topArtists.isEmpty() && home.topTracks.isEmpty()) item(key = "vazio") { EmptyMessage("Ouça um pouco no Spotify para as rádios aparecerem.") }
        item(key = "aviso") {
            DetailSentence(
                "A rádio começa com uma música, e o Spotify segue com outras parecidas. Se ela parar na primeira, ligue a reprodução automática nas configurações do app do Spotify.",
                Modifier.padding(horizontal = look.margin + 2.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun CurrentRadio(track: Track, start: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = look.margin, vertical = 4.dp).cardSurface().clickable(onClick = start).padding(18.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(PlayerIcons.Radio, null)
    Column(Modifier.weight(1f)) {
        DetailText("Tocando agora")
        Text("Rádio de ${track.title}", style = look.type.item, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Icon(PlayerIcons.Play, null)
}

/** Quem a pessoa segue e a última música de cada um. */
@Composable
internal fun PeopleScreen(state: PlayerState, account: SpotifyState, actions: TrackActions, browser: SpotifyBrowser, player: Playback) {
    val navigator = actions.navigator
    if (account.canSeeFriends) LaunchedEffect(browser) { browser.watchFriends(actions.services.spotifyPlayer::friends) }
    TopBar("Amigos", navigator)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        if (!account.canSeeFriends) {
            item(key = "precisa do librespot") {
                Notice(
                    if (account.engine == SpotifyEngine.LIBRESPOT) "Falta autorizar o som em Conta e som para ver o que seus amigos ouvem."
                    else "Só o librespot consegue mostrar o que seus amigos ouvem. Você pode trocar para ele em Conta e som.",
                )
                LookButton("Abrir Conta e som", { navigator.open(Screen.SpotifySetup) }, Modifier.padding(horizontal = look.margin), main = false)
            }
            return@LazyColumn
        }
        val friends = browser.friends
        browser.friendsError?.let { item(key = "erro") { Failure(it, null) } }
        if (friends == null) {
            if (browser.friendsError == null) item(key = "carregando") { Loading() }
            return@LazyColumn
        }
        itemsIndexed(friends, { _, friend -> friend.uri }) { i, friend ->
            FriendRow(friend, i, Place.of(i, friends.size), friend.track.uri == state.current?.uri, player)
        }
        if (friends.isEmpty()) item(key = "vazio") { Notice("Nenhuma atividade agora. Aparece aqui quem você segue e que mostra no Spotify o que ouve.") }
    }
}

/** Tocar na linha toca a música do amigo aqui. */
@Composable
private fun FriendRow(friend: SpotifyFriend, index: Int, place: Place, active: Boolean, player: Playback) {
    val openLink = rememberSpotifyLink()
    val track = friend.track
    WithContentColor(if (active && look.theme == AppTheme.MATERIAL) look.colors.onSecond else look.colors.text) {
        val quiet = if (active) LocalContentColor.current else look.colors.muted
        Row(
            Modifier.fillMaxWidth().rowSurface(place, active).clickable { player.tracks(listOf(track), 0) }
                .padding(start = if (look.theme == AppTheme.NOTHING) 0.dp else 12.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            FriendPhoto(friend, 48.dp, index)
            Column(Modifier.weight(1f)) {
                Text(friend.name, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                DetailText(listOfNotNull(track.title, track.artist).joinToString(" · "), Modifier.padding(top = 2.dp), quiet)
                friend.whenText()?.let { DetailText(it, Modifier.padding(top = 2.dp), if (friend.listeningNow) LocalContentColor.current else quiet) }
            }
            Artwork(track.cover(), Modifier.size(48.dp))
            MoreMenu(
                "Opções de ${friend.name}",
                listOf(
                    MenuOption("Adicionar à fila") { player.queue(track) },
                    MenuOption("Começar uma rádio") { player.radio(track) },
                    MenuOption("Abrir no Spotify") { openLink(track.uri) },
                    MenuOption("Ver perfil") { openLink(friend.uri) },
                ),
            )
        }
    }
}

private fun SpotifyFriend.whenText(): String? {
    val minutes = minutesAgo
    return when {
        listeningNow -> "Ouvindo agora"
        minutes == null -> null
        minutes < 1 -> "Agora há pouco"
        minutes < 60 -> "Há $minutes min"
        minutes < 24 * 60 -> "Há ${minutes / 60} h"
        minutes < 48 * 60 -> "Há 1 dia"
        else -> "Há ${minutes / (24 * 60)} dias"
    }
}

@Composable
private fun Notice(text: String) = DetailSentence(text, Modifier.padding(horizontal = look.margin + 2.dp).padding(bottom = 12.dp))

@Composable
private fun Loading() = Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() }
