package player.features.spotify

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import player.core.domain.PlayerState
import player.core.domain.Track
import player.designsystem.DetailSentence
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.Place
import player.designsystem.PlayerIcons
import player.designsystem.PullRefresh
import player.designsystem.Waiting
import player.designsystem.cardSurface
import player.designsystem.look
import player.features.Cover
import player.features.EmptyMessage
import player.features.Hero
import player.features.HeroItem
import player.features.Initial
import player.features.Navigator
import player.features.Screen
import player.features.SectionTitle
import player.features.TopBar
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

/** O que a API oficial permite saber dos amigos: as playlists deles que a pessoa salvou. */
@Composable
internal fun PeopleScreen(navigator: Navigator, browser: SpotifyBrowser) {
    val openLink = rememberSpotifyLink()
    val home = browser.home
    TopBar("Amigos", navigator)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        if (home == null) {
            item(key = "carregando") { browser.homeError?.let { Failure(it, browser::loadHome) } ?: Loading() }
            return@LazyColumn
        }
        item(key = "aviso") {
            DetailSentence(
                "Aqui ficam as pessoas de quem você salvou playlists. O Spotify não mostra a outros apps o que seus amigos estão ouvindo.",
                Modifier.padding(horizontal = look.margin + 2.dp).padding(bottom = 8.dp),
            )
        }
        home.people.forEachIndexed { i, person ->
            item(key = person.uri) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = look.margin).padding(top = 18.dp, bottom = 10.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Initial(person.name, 48.dp, i)
                    Column(Modifier.weight(1f)) {
                        Text(person.name, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        DetailText(if (person.playlists.size == 1) "1 playlist" else "${person.playlists.size} playlists")
                    }
                    LookButton("Ver perfil", { openLink(person.uri) }, main = false)
                }
            }
            carouselRow("${person.uri} listas", person.playlists, navigator, CoverWidth.BIG)
        }
        if (home.people.isEmpty()) item(key = "vazio") { EmptyMessage("Salve no Spotify uma playlist de um amigo, e ele aparece aqui.") }
    }
}

@Composable
private fun Loading() = Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() }
