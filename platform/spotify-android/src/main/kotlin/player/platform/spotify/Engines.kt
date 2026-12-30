package player.platform.spotify

import org.json.JSONObject

/** Os dois motores vistos como um só. O que está fora de uso fica desligado, e o que ele ainda disser é ignorado. */
internal class Engines(first: Soloist) : Soloist {
    @Volatile
    var current: Soloist = first
        private set

    override var listener: Soloist.Listener? = null

    init {
        attach(first)
    }

    fun use(next: Soloist) {
        if (next === current) return
        val old = current
        attach(next)
        current = next
        old.stop()
        // O fim do antigo não chega mais: quem escuta precisa esquecer o que ele tocava.
        listener?.onStopped(expired = false)
    }

    private fun attach(engine: Soloist) {
        engine.listener = object : Soloist.Listener {
            override fun onEvent(event: JSONObject) { if (engine === current) listener?.onEvent(event) }
            override fun onStopped(expired: Boolean) { if (engine === current) listener?.onStopped(expired) }
        }
    }

    override val deviceName get() = current.deviceName
    override val canAnswer get() = current.canAnswer
    override val isRunning get() = current.isRunning
    override fun start() = current.start()
    override fun stop() = current.stop()
    override fun send(command: String, vararg fields: Pair<String, Any>) = current.send(command, *fields)
    override fun load(request: JSONObject) = current.load(request)
}
