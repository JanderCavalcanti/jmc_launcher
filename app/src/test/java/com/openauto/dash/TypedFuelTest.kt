package com.openauto.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The litres typed in, for when the fuel level can't be read from the OBD. */
class TypedFuelTest {

    @Test
    fun burnsDownWithTheKilometresDriven() {
        // 40 L, 100 km at 8 L/100 km: 32 L left, 400 km of range.
        val f = TypedFuel(40.0, at = 0).drove(60.0).drove(40.0)
        assertEquals(32.0, f.litersNow(8.0), 1e-9)
        assertEquals(400, f.rangeKm(8.0))
    }

    @Test
    fun neverGoesBelowZero() {
        val f = TypedFuel(5.0, at = 0).drove(200.0)
        assertEquals(0.0, f.litersNow(8.0), 1e-9)
        assertEquals(0, f.rangeKm(8.0))
    }

    @Test
    fun noConsumptionGivesNoRange() {
        assertEquals(0, TypedFuel(40.0, at = 0).rangeKm(0.0))
    }

    @Test
    fun noDistanceChangesNothing() {
        val f = TypedFuel(30.0, at = 0)
        assertEquals(f, f.drove(0.0))
        assertEquals(f, f.drove(-3.0))
    }

    @Test
    fun readsWhatTheDriverTyped() {
        assertEquals(35.0, TypedFuel.parse("35")!!, 1e-9)
        assertEquals(35.5, TypedFuel.parse("35,5")!!, 1e-9)
        assertEquals(35.5, TypedFuel.parse(" 35.5 L")!!, 1e-9)
        assertNull(TypedFuel.parse(""))
        assertNull(TypedFuel.parse("0"))
        assertNull(TypedFuel.parse("1.2.3"))
        assertNull(TypedFuel.parse("999"))
    }

    @Test
    fun matchesTheConsumptionToTheDashboardRange() {
        // 51 L and the dashboard says 510 km: 10 L/100 km.
        assertEquals(10.0, TypedFuel.useFromPanel(51.0, 510)!!, 1e-9)
        assertNull(TypedFuel.useFromPanel(51.0, 0))
        assertNull(TypedFuel.useFromPanel(0.0, 510))
        // 51 L for 5000 km would be 1 L/100 km: not believable.
        assertNull(TypedFuel.useFromPanel(51.0, 5000))
    }
}
