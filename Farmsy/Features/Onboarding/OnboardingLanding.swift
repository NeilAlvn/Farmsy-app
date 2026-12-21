import Foundation
import CoreLocation

/// The two decisions the end of onboarding makes: how the user told us where
/// they are (the `method` on the location step), and which farm the app opens
/// on so the first session ends on a real farm with a Route button, not on an
/// empty home screen. Android twin: features/onboarding/OnboardingLanding.kt.
enum OnboardingLanding {

    /// `method` on `onboarding_step_completed` for step `location`.
    enum Method: String {
        case gps
        case town
        /// Said no to location (or had it off) and picked no town.
        case permissionDenied = "permission_denied"
        /// Never asked for location and picked no town.
        case skipped
    }

    /// A picked town wins over GPS, the same precedence as the onboarding's focus point.
    static func method(town: Bool, gps: Bool, denied: Bool) -> Method {
        if town { return .town }
        if gps { return .gps }
        return denied ? .permissionDenied : .skipped
    }

    /// The farm to open on: the nearest one open right now within `radiusKm`,
    /// else simply the nearest one. Nil when nothing is that close.
    static func firstFarm(in pins: [FarmPin], near coord: CLLocationCoordinate2D,
                          radiusKm: Double = 50, now: Date = Date()) -> FarmPin? {
        let center = CLLocation(latitude: coord.latitude, longitude: coord.longitude)
        let nearby = pins
            .compactMap { pin in pin.distance(from: center).map { (pin, $0) } }
            .filter { $0.1 <= radiusKm * 1000 }
            .sorted { $0.1 < $1.1 }
            .map(\.0)
        return nearby.first { FarmFilters.isOpenNow($0.openingHours, at: now) } ?? nearby.first
    }
}
