package player.features.spotify

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import player.core.domain.SpotifyAccount
import player.core.domain.SpotifyState
import player.designsystem.LookButton
import player.designsystem.PlayerIcons
import player.designsystem.look
import player.features.LocalBottomSpace

/** Primeira abertura: entrar no Spotify ou seguir só com as músicas do aparelho. */
@Composable
internal fun WelcomeScreen(spotify: SpotifyAccount, onDone: () -> Unit, openSpotify: () -> Unit) {
    val state by spotify.state.collectAsState()
    val links = LocalUriHandler.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
    ) {
        Text("VoltzMusic", style = look.type.title.copy(fontSize = 44.sp, lineHeight = 48.sp))
        Text("Toque as músicas do celular e, se quiser, as da sua conta do Spotify, tudo neste app.", style = MaterialTheme.typography.titleMedium)
        Text(
            "O Spotify exige conta Premium e um preparo de alguns minutos, só na primeira vez.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LookButton(
            "Entrar com o Spotify",
            onClick = {
                // Sem o Client ID ainda não há página de login: a área do Spotify mostra como criar o seu.
                if (state.hasClientId && !state.signedIn) spotify.signInUrl()?.let(links::openUri)
                openSpotify()
                onDone()
            },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
        LookButton("Pular e usar o player local", onDone, Modifier.fillMaxWidth(), main = false)
        Text(
            "Se pular, você pode entrar depois, em Início.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** O preparo, um passo de cada vez. [signInOnly] mostra só o que falta para ver a home. Depois de pronto, serve para trocar ou refazer qualquer parte. */
@Composable
internal fun SpotifySetup(spotify: SpotifyAccount, pair: () -> Unit, signInOnly: Boolean, modifier: Modifier = Modifier) {
    val state by spotify.state.collectAsState()
    val links = LocalUriHandler.current
    var changing by remember { mutableStateOf<Int?>(null) }
    val steps = listOf(state.hasClientId, state.signedIn, state.installed && !state.expired, state.keySaved, state.paired)
    val current = steps.indexOf(false).takeIf { it >= 0 }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp).padding(bottom = LocalBottomSpace.current).widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (!state.supported) {
            Text("Esta cópia do app foi compilada sem a parte que toca o Spotify.")
            return@Column
        }
        if (current != null) Text(
            if (signInOnly) "São dois passos para entrar, só na primeira vez. O que você digitar fica apenas neste celular."
            else "Falta pouco para a música tocar aqui. É só na primeira vez, e sua chave fica apenas neste celular.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.error?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = spotify::dismissError) { Text("Fechar") }
            }
        }
        state.busy?.let {
            Text(it)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val idle = state.busy == null

        @Composable
        fun step(index: Int, title: String, done: String, redo: String, content: @Composable () -> Unit) =
            Step(index + 1, title, done, redo, steps[index], index == current || index == changing, idle, { changing = index }, content)

        step(0, "Client ID", "Salvo.", "Trocar") {
            Text("No painel do Spotify, crie um app do tipo Web API. O painel pede um Redirect URI. Use exatamente este:")
            SelectionContainer { Text(spotify.redirectUri, color = MaterialTheme.colorScheme.primary) }
            CopyButton(spotify.redirectUri)
            LookButton("Abrir o painel", { links.openUri("https://developer.spotify.com/dashboard") }, main = false)
            Text("Depois, copie o Client ID e cole aqui. O Client secret não é necessário.")
            SecretField("Client ID", hidden = false, enabled = idle) {
                spotify.saveClientId(it)
                changing = null
            }
        }
        step(1, "Entrar na conta", "Conectada.", "Entrar de novo") {
            Text("A página oficial do Spotify abre no navegador e depois volta para cá.")
            LookButton("Entrar com o Spotify", { spotify.signInUrl()?.let(links::openUri); changing = null }, enabled = idle && state.hasClientId)
        }
        if (signInOnly) return@Column
        step(2, "Baixar o Soloist", downloaded(state), "Baixar de novo") {
            Text("É o player oficial do Spotify, que vai tocar dentro do app. São 14 MB, direto do Spotify. Ao usar, você aceita os termos dele.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LookButton("Baixar", { spotify.install(); changing = null }, enabled = idle)
                TextButton(onClick = { links.openUri("https://developer.spotify.com/terms") }) { Text("Ler os termos") }
            }
        }
        step(3, "Chave do Soloist", "Salva.", "Trocar") {
            Text("Crie a sua no painel do Spotify, na página Soloist API Key. Ela é diferente do Client ID.")
            LookButton("Abrir o painel", { links.openUri("https://developer.spotify.com/dashboard") }, main = false)
            SecretField("Chave do Soloist", hidden = true, enabled = idle && state.installed) {
                spotify.saveKey(it)
                changing = null
            }
        }
        step(4, "Conectar este aparelho", "Conectado.", "Conectar de novo") {
            Text("Abra o app do Spotify neste celular, toque em Dispositivos e escolha \"${state.deviceName}\". Basta uma vez.")
            if (state.pairing) {
                Text("Esperando você escolher no app do Spotify.")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookButton("Abrir o Spotify", { links.openUri("https://open.spotify.com") })
                    TextButton(onClick = spotify::stopPairing) { Text("Cancelar") }
                }
            } else {
                LookButton("Conectar", pair, enabled = idle && state.installed && state.keySaved)
            }
        }
        if (state.signedIn) TextButton(onClick = spotify::signOut) { Text("Sair da conta do Spotify") }
    }
}

private fun downloaded(state: SpotifyState) = state.daysLeft?.let { "Baixado. Esta versão vence em $it dias." } ?: "Baixado."

@Composable
private fun Step(
    number: Int,
    title: String,
    done: String,
    redo: String,
    isDone: Boolean,
    open: Boolean,
    enabled: Boolean,
    change: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$number. $title",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = if (open || isDone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isDone) Icon(PlayerIcons.Check, "Feito", tint = MaterialTheme.colorScheme.primary)
        }
        if (open) content()
        else if (isDone) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(done, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = change, enabled = enabled) { Text(redo) }
        }
    }
}

@Composable
private fun SecretField(label: String, hidden: Boolean, enabled: Boolean, save: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (hidden) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    LookButton("Salvar", { save(text); text = "" }, enabled = enabled && text.isNotBlank())
}

@Suppress("DEPRECATION") // A versão nova ainda não tem texto simples no código comum.
@Composable
private fun CopyButton(text: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LookButton(if (copied) "Copiado" else "Copiar o Redirect URI", {
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
        copied = true
    }, main = false)
}
