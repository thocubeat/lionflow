package no.lionflow.app.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Battery12Test {
    @Test fun voltsAndPercent() {
        assertEquals("12.6 V", Battery12.label(12.6))
        assertEquals("83 %", Battery12.label(82.5))
        assertEquals("25 %", Battery12.label(25.0)) // a low level, not 25 V
        assertEquals(25, Battery12.percent(25.0))
        assertEquals("14.4 V", Battery12.label(14.4))
    }

    @Test fun lowThresholds() {
        assertFalse(Battery12.isLow(12.4))
        assertFalse(Battery12.isLow(14.1)) // driving / charging
        assertTrue(Battery12.isLow(11.9))
        assertFalse(Battery12.isLow(0.0)) // no reading, not a flat battery
        assertTrue(Battery12.isLow(35.0))
        assertTrue(Battery12.isLow(25.0))
        assertFalse(Battery12.isLow(80.0))
    }

    @Test fun reading() {
        assertEquals(12.3, Battery12.reading(JSONObject("""{"battery":{"voltage":12.3}}"""))!!, 1e-9)
        assertNull(Battery12.reading(JSONObject("""{"battery":{"voltage":null}}""")))
        assertNull(Battery12.reading(JSONObject("""{}""")))
    }
}
