package player.core.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DecibelsTest {
    @Test
    fun zeroDecibelsLeavesSamplesUntouched() = assertEquals(1.0, decibelsToGain(0.0))

    @Test
    fun knownValues() {
        assertEquals(10.0, decibelsToGain(20.0), 1e-12)
        assertEquals(0.501187, decibelsToGain(-6.0), 1e-6)
        assertEquals(Double.NEGATIVE_INFINITY, gainToDecibels(0.0))
    }

    @Test
    fun roundTripsAcrossEqualizerRange() {
        for (step in -24..24) {
            val db = step / 2.0
            assertEquals(db, gainToDecibels(decibelsToGain(db)), 1e-9)
        }
    }

    @Test
    fun rejectsNegativeGain() {
        assertFailsWith<IllegalArgumentException> { gainToDecibels(-1.0) }
    }
}
