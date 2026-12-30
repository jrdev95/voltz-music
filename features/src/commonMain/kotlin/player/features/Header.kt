package player.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import player.core.domain.SpotifyFriend
import player.designsystem.AppTheme
import player.designsystem.BarButton
import player.designsystem.PlayerIcons
import player.designsystem.look
import player.designsystem.tightScale
import player.features.spotify.SpotifyBrowser

/** Amigos e, ao lado, a foto da conta, que abre os ajustes. */
@Composable
internal fun HeaderActions(signedIn: Boolean, browser: SpotifyBrowser, navigator: Navigator) = Row(verticalAlignment = Alignment.CenterVertically) {
    if (signedIn) {
        val friends = browser.friends.orEmpty().take(2)
        val open = { navigator.open(Screen.SpotifyPeople) }
        if (friends.isEmpty()) BarButton(PlayerIcons.People, "Amigos", open)
        else Row(
            Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Amigos" }.size(if (friends.size > 1) 70.dp else 48.dp, 48.dp),
            Arrangement.spacedBy((-12).dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { friends.forEachIndexed { i, friend -> FriendPhoto(friend, 36.dp, i) } }
    }
    SettingsButton(browser.home?.photoUrl, navigator)
}

@Composable
internal fun FriendPhoto(friend: SpotifyFriend, size: Dp, index: Int) =
    if (friend.photoUrl == null) Initial(friend.name, size, index)
    else Artwork(Cover(friend.uri, friend.photoUrl), Modifier.size(size), shape = CircleShape)

@Composable
internal fun SettingsButton(photoUrl: String?, navigator: Navigator) {
    val open = { navigator.open(Screen.Settings) }
    if (photoUrl == null) BarButton(PlayerIcons.Person, "Conta e ajustes", open)
    else Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Conta e ajustes" },
        Alignment.Center,
    ) { ProfilePhoto(photoUrl, 40.dp) }
}

@Composable
internal fun ProfilePhoto(url: String, size: Dp) =
    Artwork(Cover("spotify:user:me", url), Modifier.size(size).border(1.dp, look.colors.line, CircleShape), shape = CircleShape)

/** Para quem não tem foto. */
@Composable
internal fun Initial(name: String, size: Dp, index: Int) {
    val look = look
    val even = index % 2 == 0
    // Sobrepostos, os círculos precisam de fundo opaco.
    val (fill, ink) = when (look.theme) {
        AppTheme.MATERIAL -> if (even) look.colors.second to look.colors.onSecond else look.colors.third to look.colors.onThird
        AppTheme.NOTHING -> look.colors.background to look.colors.text
        AppTheme.HYPER -> (if (even) look.colors.warmGlow else look.colors.coolGlow).copy(alpha = 1f) to if (look.dark) Color.White else look.colors.text
    }
    Box(
        Modifier.clearAndSetSemantics {}.size(size).background(fill, CircleShape).border(if (look.theme == AppTheme.NOTHING) 1.dp else 2.dp, if (look.theme == AppTheme.NOTHING) look.colors.muted else look.colors.background, CircleShape),
        Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(), color = ink, maxLines = 1,
            style = look.type.button.copy(fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp * tightScale()),
        )
    }
}
