package player.features.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import player.core.dsp.EqualizerSettings
import kotlin.math.roundToInt

data class Reading(val name: String, val value: String)

/** Equalizador e medições, sem visual final. O equalizador ganha tela própria na etapa 4. */
@Composable
fun DiagnosticsScreen(
    version: String,
    equalizer: EqualizerSettings,
    changeEqualizer: (EqualizerSettings) -> Unit,
    readings: List<Reading>,
    resetMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Versão $version", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Equalizer(equalizer, changeEqualizer)
        Readings(readings)
        OutlinedButton(onClick = resetMeter) { Text("Zerar a medição da tela apagada") }
    }
}

@Composable
private fun Equalizer(settings: EqualizerSettings, onChange: (EqualizerSettings) -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().toggleable(
                value = settings.enabled,
                role = Role.Switch,
                onValueChange = { onChange(settings.copy(enabled = it)) },
            ).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Equalizador", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Switch(checked = settings.enabled, onCheckedChange = null)
        }
        Row {
            TextButton(onClick = { onChange(EqualizerSettings(true, DEEP_BASS)) }) { Text("Graves profundos") }
            TextButton(onClick = { onChange(settings.copy(gainsDb = List(EqualizerSettings.BAND_COUNT) { 0.0 })) }) {
                Text("Zerar")
            }
        }
        BAND_NAMES.forEachIndexed { band, name ->
            val gain = settings.gainsDb[band]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(60.dp))
                Slider(
                    value = gain.toFloat(),
                    onValueChange = {
                        val rounded = (it * 2).roundToInt() / 2.0
                        onChange(settings.withGain(band, rounded).copy(enabled = true))
                    },
                    valueRange = -EqualizerSettings.MAX_GAIN_DB.toFloat()..EqualizerSettings.MAX_GAIN_DB.toFloat(),
                    modifier = Modifier.weight(1f).semantics { contentDescription = name },
                )
                Text(decibels(gain), Modifier.width(76.dp), textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun Readings(readings: List<Reading>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Diagnóstico", style = MaterialTheme.typography.titleLarge)
        readings.forEach { reading ->
            Column {
                Text(
                    reading.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(reading.value)
            }
        }
    }
}

private val BAND_NAMES = listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")

private val DEEP_BASS = listOf(7.0, 6.0, 4.0, 1.5, 0.0, -1.5, -1.0, 0.5, 2.0, 3.0)

private fun decibels(value: Double): String {
    val sign = if (value > 0) "+" else if (value < 0) "−" else ""
    val tenths = (kotlin.math.abs(value) * 10).roundToInt()
    return "$sign${tenths / 10},${tenths % 10} dB"
}
