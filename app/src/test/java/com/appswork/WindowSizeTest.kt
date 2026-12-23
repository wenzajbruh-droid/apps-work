package com.appswork

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowSizeTest {
    @Test
    fun staysBetweenMinimumAndScreen() {
        assertEquals(100, clampSize(-50, 100, 1000))
        assertEquals(500, clampSize(500, 100, 1000))
        assertEquals(1000, clampSize(5000, 100, 1000))
        assertEquals(100, clampSize(500, 100, 50))
    }
}
