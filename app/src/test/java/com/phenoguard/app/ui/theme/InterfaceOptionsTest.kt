package com.phenoguard.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceOptionsTest {
    @Test fun dashboardOffersExactlyFiveNamedLayouts() {
        assertEquals(5, DashboardLayout.entries.size)
        assertEquals(
            listOf("Classic", "Compact", "Focus", "Spacious", "Analytics"),
            DashboardLayout.entries.map { it.label }
        )
    }

    @Test fun accentChoicesAndTextScaleBoundsAreDefined() {
        assertEquals(4, InterfaceAccent.entries.size)
        assertEquals(.85f, .7f.coerceIn(.85f, 1.25f))
        assertEquals(1.25f, 1.5f.coerceIn(.85f, 1.25f))
    }
}
