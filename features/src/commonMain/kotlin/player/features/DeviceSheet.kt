package player.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import player.core.domain.SpotifyDevice
import player.core.domain.SpotifyEngine
import player.core.domain.SpotifyException
import player.designsystem.DetailSentence
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.PlayerIcons
import player.designsystem.Waiting
import player.designsystem.cardSurface
import player.designsystem.look
import player.features.spotify.rememberSpotifyLink

/** Onde a música toca: este aparelho, os outros da conta do Spotify, e o fone ou a caixa ligados a este. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeviceSheet(now: NowPlaying, onClose: () -> Unit) {
    val look = look
    val services = now.actions.services
    val scope = rememberCoroutineScope()
    val spotify = now.track.isSpotify
    var others by remember { mutableStateOf<List<SpotifyDevice>?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val here = now.account.deviceName
    LaunchedEffect(spotify) {
        if (!spotify) return@LaunchedEffect
        // Um aparelho recém-aberto demora a aparecer: a lista se renova enquanto a folha está aberta.
        while (true) {
            try {
                others = services.spotifyCatalog.devices().filter { it.name != here }
            } catch (e: SpotifyException) {
                if (others == null) message = e.message
                others = others.orEmpty()
            }
            delay(6_000)
        }
    }
    val move = { device: SpotifyDevice ->
        if (moving == null) scope.launch {
            moving = device.name
            message = null
            try {
                services.spotifyPlayer.moveTo(device)
                onClose()
            } catch (e: SpotifyException) {
                message = e.message
            } finally {
                moving = null
            }
        }
        Unit
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = look.colors.background, contentColor = look.colors.text) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MARGIN).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
            Text("Onde tocar", Modifier.padding(start = 4.dp, bottom = 4.dp).semantics { heading() }, style = look.type.section)
            val remote = now.state.remoteDevice
            DeviceRow(PlayerIcons.Phone, "Este aparelho", here, remote == null, moving == here) { if (remote != null) move(SpotifyDevice("", here, SpotifyDevice.Kind.PHONE, false)) }
            others?.forEach { device ->
                val icon = when (device.kind) {
                    SpotifyDevice.Kind.PHONE -> PlayerIcons.Phone
                    SpotifyDevice.Kind.COMPUTER -> PlayerIcons.Computer
                    SpotifyDevice.Kind.TV -> PlayerIcons.Tv
                    SpotifyDevice.Kind.SPEAKER -> PlayerIcons.Speaker
                }
                DeviceRow(icon, device.name, "Pelo Spotify", device.name == remote, moving == device.name) { if (device.name != remote) move(device) }
            }
            DetailSentence(
                when {
                    !spotify -> "As músicas do aparelho tocam só aqui. As do Spotify podem ir para outros aparelhos da sua conta."
                    others == null -> "Procurando outros aparelhos."
                    others!!.isEmpty() -> "Nenhum outro aparelho apareceu. Abra o Spotify nele para que entre na lista."
                    else -> "Os botões daqui continuam comandando a música no outro aparelho."
                },
                Modifier.padding(horizontal = 4.dp),
            )
            message?.let { Text(it, Modifier.padding(horizontal = 4.dp), MaterialTheme.colorScheme.error) }
            DeviceRow(PlayerIcons.Speaker, "Fone, caixa ou alto-falante", "Escolha de som do Android", false, false) {
                if (services.openSoundOutput()) onClose() else message = "Este Android não abre a escolha de som por aqui. Use o controle de mídia da barra de notificações."
            }
            if (spotify) Jam(now, onClose)
        }
    }
}

/** O Jam é criado no app do Spotify. O que muda é se o motor em uso consegue acompanhá-lo. */
@Composable
private fun Jam(now: NowPlaying, onClose: () -> Unit) {
    val openLink = rememberSpotifyLink()
    val soloist = now.account.engine == SpotifyEngine.SOLOIST
    Text("Jam", Modifier.padding(start = 4.dp, top = 16.dp).semantics { heading() }, style = look.type.section)
    DetailSentence(
        if (soloist) "O Jam começa no app do Spotify, com a música tocando aqui. O VoltzMusic ainda não cria nem convida pessoas."
        else "O librespot não acompanha um Jam. Para participar de um, troque para o Soloist em Conta e som.",
        Modifier.padding(horizontal = 4.dp),
    )
    LookButton(
        if (soloist) "Abrir no Spotify" else "Abrir Conta e som",
        { onClose(); if (soloist) openLink(now.track.uri) else now.openSoundSetup() }, Modifier.padding(top = 4.dp), main = false,
    )
}

@Composable
private fun DeviceRow(icon: ImageVector, name: String, detail: String, selected: Boolean, busy: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().cardSurface().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 10.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(26.dp), look.colors.text)
    Column(Modifier.weight(1f)) {
        Text(name, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
        DetailText(detail)
    }
    if (busy) Waiting(Modifier.size(28.dp)) else if (selected) Icon(PlayerIcons.Check, "Tocando aqui", Modifier.size(22.dp), look.colors.text)
}
