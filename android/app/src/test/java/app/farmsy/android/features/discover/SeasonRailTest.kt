package app.farmsy.android.features.discover

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonRailTest {
    @Test fun railStartsAtCurrentMonth() {
        assertEquals(listOf(12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), rotatedMonths(12))
        assertEquals((1..12).toList(), rotatedMonths(1))
    }
}
