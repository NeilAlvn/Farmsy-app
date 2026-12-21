package app.farmsy.android.features.onboarding

import app.farmsy.android.core.FarmPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/// Mirror of FarmsyTests/OnboardingLandingTests.swift.
class OnboardingLandingTest {
    private fun pin(id: String, dLat: Double, hours: String? = null) =
        FarmPin(id = id, osmId = id, name = id, lat = 52.0 + dLat, lng = 5.0, openingHours = hours)

    @Test fun townWinsOverGpsAndDenialOnlyWhenRefused() {
        assertEquals(OnboardingLanding.Method.TOWN, OnboardingLanding.method(town = true, gps = true, denied = false))
        assertEquals(OnboardingLanding.Method.TOWN, OnboardingLanding.method(town = true, gps = false, denied = true))
        assertEquals(OnboardingLanding.Method.GPS, OnboardingLanding.method(town = false, gps = true, denied = false))
        assertEquals(OnboardingLanding.Method.PERMISSION_DENIED, OnboardingLanding.method(town = false, gps = false, denied = true))
        assertEquals(OnboardingLanding.Method.SKIPPED, OnboardingLanding.method(town = false, gps = false, denied = false))
        assertEquals("permission_denied", OnboardingLanding.Method.PERMISSION_DENIED.key)
    }

    @Test fun openFarmBeatsNearerUnknownHours() {
        val near = pin("near", 0.01)
        val open = pin("open", 0.1, "24/7")
        assertEquals("open", OnboardingLanding.firstFarm(listOf(near, open), 52.0, 5.0)?.id)
    }

    @Test fun nothingOpenGivesNearest() {
        assertEquals("b", OnboardingLanding.firstFarm(listOf(pin("a", 0.2), pin("b", 0.05)), 52.0, 5.0)?.id)
    }

    @Test fun farmsPastRadiusAreNotOffered() {
        assertNull(OnboardingLanding.firstFarm(listOf(pin("far", 1.0, "24/7")), 52.0, 5.0))
    }
}
