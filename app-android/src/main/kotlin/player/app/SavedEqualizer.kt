package player.app

import android.content.Context
import player.core.dsp.EqualizerSettings
import player.features.EqualizerHost
import player.platform.audio.AudioEngine

/** O equalizador do player, que volta como estava quando o app abre de novo. */
internal class SavedEqualizer(context: Context, private val engine: AudioEngine) : EqualizerHost {
    private val saved = context.getSharedPreferences("equalizador", Context.MODE_PRIVATE)

    init {
        val gains = saved.getString(GAINS, null)?.split(' ')?.mapNotNull { it.toDoubleOrNull() }
        if (gains?.size == EqualizerSettings.BAND_COUNT) engine.equalizerSettings = EqualizerSettings(saved.getBoolean(ENABLED, false), gains)
    }

    override var settings: EqualizerSettings
        get() = engine.equalizerSettings
        set(value) {
            engine.equalizerSettings = value
            saved.edit().putBoolean(ENABLED, value.enabled).putString(GAINS, value.gainsDb.joinToString(" ")).apply()
        }

    private companion object {
        const val ENABLED = "ligado"
        const val GAINS = "ganhos"
    }
}
