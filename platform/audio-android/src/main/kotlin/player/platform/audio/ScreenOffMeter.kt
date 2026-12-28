package player.platform.audio

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mede o gasto e as falhas enquanto a música toca com a tela apagada, somando os trechos.
 * Tudo é gravado a cada minuto: o Android pode encerrar o app a qualquer momento.
 */
internal class ScreenOffMeter(
    private val context: Context,
    private val faults: () -> Int,
    private val isActive: () -> Boolean,
) {
    private val saved = context.getSharedPreferences("medidor_tela_apagada", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val checkpoint = Runnable {
        endSegment()
        beginSegment()
    }

    private var startedAt = 0L
    private var cpuAtStart = 0L
    private var faultsAtStart = 0
    private var batteryAtStart = 0
    private var cpuMs = saved.getLong("cpuMs", 0)

    var result: ScreenOffResult? = load()
        private set

    /** Quem tocou, pausou e o que falhou, do mais antigo ao mais novo. */
    var diary: List<String> = saved.getString("diario", null)?.split('\n').orEmpty()
        private set

    fun register() {
        if (saved.getBoolean("tocando", false)) {
            log("o app foi encerrado: ${exitReason()}")
            saved.edit().putBoolean("tocando", false).apply()
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        context.registerReceiver(receiver, filter)
    }

    fun restart() {
        main.removeCallbacks(checkpoint)
        startedAt = 0
        cpuMs = 0
        result = null
        diary = emptyList()
        saved.edit().clear().putBoolean("tocando", isActive()).apply()
    }

    /** Chamar quando a música começa, para ou muda de estado, com o motivo. */
    fun playbackChanged(event: String? = null) {
        event?.let(::log)
        saved.edit().putBoolean("tocando", isActive()).apply()
        val screenOn = context.getSystemService(PowerManager::class.java).isInteractive
        if (!isActive()) endSegment() else if (!screenOn && startedAt == 0L) beginSegment()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) beginSegment() else endSegment()
        }
    }

    private fun beginSegment() {
        if (startedAt != 0L || !isActive()) return
        startedAt = SystemClock.elapsedRealtime()
        cpuAtStart = Process.getElapsedCpuTime()
        faultsAtStart = faults()
        batteryAtStart = battery()
        // O player mantém o processador acordado enquanto toca, então o relógio não para.
        main.postDelayed(checkpoint, CHECKPOINT_MS)
    }

    private fun endSegment() {
        main.removeCallbacks(checkpoint)
        if (startedAt == 0L) return
        val before = result
        val duration = (before?.durationMs ?: 0) + SystemClock.elapsedRealtime() - startedAt
        cpuMs += Process.getElapsedCpuTime() - cpuAtStart
        result = ScreenOffResult(
            durationMs = duration,
            faults = (before?.faults ?: 0) + faults() - faultsAtStart,
            cpuPercent = cpuMs * 100.0 / duration.coerceAtLeast(1),
            batteryDropPercent = (before?.batteryDropPercent ?: 0) + batteryAtStart - battery(),
        ).also(::save)
        startedAt = 0
    }

    private fun save(value: ScreenOffResult) = saved.edit()
        .putLong("duracaoMs", value.durationMs)
        .putInt("falhas", value.faults)
        .putInt("bateria", value.batteryDropPercent)
        .putLong("cpuMs", cpuMs)
        .apply()

    private fun load(): ScreenOffResult? {
        val duration = saved.getLong("duracaoMs", 0)
        if (duration <= 0) return null
        return ScreenOffResult(
            durationMs = duration,
            faults = saved.getInt("falhas", 0),
            cpuPercent = cpuMs * 100.0 / duration,
            batteryDropPercent = saved.getInt("bateria", 0),
        )
    }

    fun log(event: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        diary = (diary + "$time $event").takeLast(20)
        saved.edit().putString("diario", diary.joinToString("\n")).apply()
    }

    private fun exitReason(): String {
        if (Build.VERSION.SDK_INT < 30) return "motivo não informado"
        val exit = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() ?: return "motivo não informado"
        return "código ${exit.reason}, ${exit.description ?: "sem detalhes"}"
    }

    private fun battery() = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private companion object {
        const val CHECKPOINT_MS = 60_000L
    }
}

data class ScreenOffResult(
    val durationMs: Long,
    val faults: Int,
    /** Uso de processador do app inteiro, em relação a um núcleo. */
    val cpuPercent: Double,
    val batteryDropPercent: Int,
)
