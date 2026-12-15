package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessTest {
    @Test fun `members always have tools`() = assertTrue(Access.hasTools(true))
    @Test fun `free users have tools only when the switch is on`() =
        assertEquals(Access.TOOLS_FREE, Access.hasTools(false))
}
