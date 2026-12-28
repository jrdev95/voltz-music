package player.lab.soloist

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import player.designsystem.PlayerTheme

class SoloistActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            // Desde o Android 17, achar aparelhos na rede de casa depende desta permissão.
            if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
        }
        if (savedInstanceState == null && wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
        val soloist = Soloist.get(this)
        setContent { PlayerTheme { Screen(soloist) } }
    }

    @Composable
    private fun Screen(soloist: Soloist) {
        val state by soloist.state.collectAsState()
        val sound by produceState("Nenhum som recebido ainda") {
            while (true) {
                soloist.audioDescription?.let {
                    value = "$it. ${soloist.playedSeconds.toInt()} s tocados, ${soloist.underruns} falhas." +
                        soloist.pacePercent?.let { pace -> " Ritmo: $pace%." }.orEmpty()
                }
                delay(500)
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column {
                    Text("Prova do Soloist", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Experimento: o player oficial do Spotify para Linux rodando neste celular.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.busy?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                }
                Step("1. Testar a ponte", "Toca um bipe de 2 segundos. Não usa sua conta.") {
                    Button(onClick = soloist::testBridge, enabled = state.busy == null && !state.running) { Text("Testar") }
                }
                Step(
                    "2. Baixar o Soloist",
                    if (state.installed) "Baixado." else "São 14 MB, direto do Spotify. Ao usar, você aceita os termos do Spotify.",
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = soloist::install, enabled = state.busy == null && !state.running) {
                            Text(if (state.installed) "Baixar de novo" else "Baixar")
                        }
                        TextButton(onClick = { open("https://developer.spotify.com/terms") }) { Text("Ler os termos") }
                    }
                }
                Step(
                    "3. Chave do Soloist",
                    if (state.keySaved) "Chave salva neste celular." else "Crie no painel do Spotify. Exige Premium e fica só neste celular.",
                ) { KeyField(state, soloist) }
                Step("4. Ligar", "Depois, no app do Spotify, toque em Dispositivos e escolha \"Player (${Build.MODEL})\".") {
                    val service = Intent(this@SoloistActivity, SoloistService::class.java)
                    if (state.running) OutlinedButton(onClick = { stopService(service) }) { Text("Desligar") }
                    else Button(onClick = { startForegroundService(service) }, enabled = state.installed && state.keySaved && state.busy == null) { Text("Ligar") }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Situação", style = MaterialTheme.typography.titleLarge)
                    Text("Soloist: ${if (state.running) "ligado" else "desligado"}")
                    Text("Controle local: ${if (state.connected) "conectado" else "sem conexão"}")
                    Text("Visível para o Spotify: ${if (state.visible) "sim" else "ainda não"}")
                    Text("Conta: ${if (state.loggedIn) "conectada" else "sem conexão"}")
                    state.track?.let { Text("Música: $it") }
                    state.status?.let { Text("Estado: $it") }
                    state.quality?.let { Text("Qualidade: $it") }
                    Text("Som: $sound")
                    if (state.loggedIn) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val playing = state.status == "playing"
                        Button(onClick = { soloist.send(if (playing) "pause" else "play") }) { Text(if (playing) "Pausar" else "Tocar") }
                        OutlinedButton(onClick = { soloist.send("skip_next") }) { Text("Próxima") }
                    }
                }
                Column {
                    Text("Registro", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { copy(state.log.joinToString("\n")) }) { Text("Copiar registro") }
                    Text(state.log.takeLast(40).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
    }

    @Composable
    private fun KeyField(state: SoloistState, soloist: Soloist) {
        var key by remember { mutableStateOf("") }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text(if (state.keySaved) "Nova chave" else "Chave") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { soloist.saveKey(key); key = "" },
                    enabled = key.isNotBlank() && state.installed && state.busy == null && !state.running,
                ) { Text("Salvar chave") }
                TextButton(onClick = { open("https://developer.spotify.com/dashboard") }) { Text("Abrir o painel") }
            }
        }
    }

    @Composable
    private fun Step(title: String, detail: String, content: @Composable () -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }

    private fun open(address: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))

    private fun copy(text: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Registro do Soloist", text))
}
