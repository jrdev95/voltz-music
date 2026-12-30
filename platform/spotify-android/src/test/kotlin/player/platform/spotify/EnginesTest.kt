package player.platform.spotify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class EnginesTest {
    private class Fake : Soloist {
        override var listener: Soloist.Listener? = null
        override val deviceName = "Teste"
        override var isRunning = false
        val sent = mutableListOf<String>()
        override fun start() { isRunning = true }
        override fun stop() {
            if (isRunning) listener?.onStopped(false)
            isRunning = false
        }
        override fun send(command: String, vararg fields: Pair<String, Any>) = sent.add(command)
    }

    @Test
    fun switchingStopsTheOldEngineAndIgnoresWhatItStillSays() {
        val (old, new) = Fake() to Fake()
        val heard = mutableListOf<String>()
        val engines = Engines(old)
        engines.listener = object : Soloist.Listener {
            override fun onEvent(event: JSONObject) { heard += event.getString("de") }
            override fun onStopped(expired: Boolean) { heard += "parou" }
        }
        engines.start()
        old.listener?.onEvent(JSONObject("""{"de":"antigo"}"""))
        engines.use(new)
        old.listener?.onEvent(JSONObject("""{"de":"antigo atrasado"}"""))
        new.listener?.onEvent(JSONObject("""{"de":"novo"}"""))
        engines.send("pause")

        assertEquals(listOf("antigo", "parou", "novo"), heard)
        assertEquals(false, old.isRunning)
        assertEquals(emptyList<String>(), old.sent)
        assertEquals(listOf("pause"), new.sent)
    }
}
