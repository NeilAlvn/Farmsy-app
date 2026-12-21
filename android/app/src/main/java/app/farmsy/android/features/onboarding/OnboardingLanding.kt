package app.farmsy.android.features.onboarding

import app.farmsy.android.core.FarmFilters
import app.farmsy.android.core.FarmPin

/// The two decisions the end of onboarding makes: how the user told us where
/// they are (the `method` on the location step), and which farm the app opens
/// on so the first session ends on a real farm with a Route button, not on an
/// empty home screen. iOS twin: Features/Onboarding/OnboardingLanding.swift.
object OnboardingLanding {

    /// `method` on `onboarding_step_completed` for step `location`.
    enum class Method(val key: String) {
        GPS("gps"),
        TOWN("town"),
        /// Said no to location (or had it off) and picked no town.
        PERMISSION_DENIED("permission_denied"),
        /// Never asked for location and picked no town.
        SKIPPED("skipped"),
    }

    /// A picked town wins over GPS, the same precedence as the onboarding's focus point.
    fun method(town: Boolean, gps: Boolean, denied: Boolean): Method = when {
        town -> Method.TOWN
        gps -> Method.GPS
        denied -> Method.PERMISSION_DENIED
        else -> Method.SKIPPED
    }

    /// The farm to open on: the nearest one open right now within [radiusKm],
    /// else simply the nearest one. Null when nothing is that close.
    fun firstFarm(pins: List<FarmPin>, lat: Double, lng: Double, radiusKm: Double = 50.0): FarmPin? {
        val nearby = pins
            .map { it to it.distanceMeters(lat, lng) }
            .filter { it.second <= radiusKm * 1000 }
            .sortedBy { it.second }
            .map { it.first }
        return nearby.firstOrNull { FarmFilters.isOpenNow(it.openingHours) } ?: nearby.firstOrNull()
    }
}
