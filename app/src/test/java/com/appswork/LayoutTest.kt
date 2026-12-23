package com.appswork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun sizeStaysBetweenMinimumAndScreen() {
        assertEquals(100, clampSize(-50, 100, 1000))
        assertEquals(1000, clampSize(5000, 100, 1000))
        assertEquals(100, clampSize(500, 100, 50))
    }

    @Test
    fun bubblesStayOnScreen() {
        assertEquals(700 to 100, stackPosition(100, 100, 600, 3, 100, 1000, 2000))
        assertEquals(200 to 0, stackPosition(300, -40, 650, 3, 100, 1000, 2000))
        assertEquals(900 to 1700, stackPosition(0, 1900, 1000, 3, 100, 1000, 2000))
    }

    @Test
    fun onlyRealMessagesBecomeCards() {
        assertTrue(isMessage("com.whatsapp", "msg", ongoing = false, summary = false))
        assertFalse(isMessage("com.whatsapp", "msg", ongoing = false, summary = true))
        assertFalse(isMessage("com.whatsapp", "call", ongoing = false, summary = false))
        assertFalse(isMessage("com.bank", null, ongoing = false, summary = false))
    }
}
