import Foundation
import CoreLocation
import Testing
@testable import Farmsy

/// The end of onboarding: how the user gave a place (`method` on the location
/// step), and which farm the app opens on.
struct OnboardingLandingTests {

    private let home = CLLocationCoordinate2D(latitude: 52.0, longitude: 5.0)
    private func pin(_ id: String, dLat: Double, hours: String? = nil) -> FarmPin {
        RankForIntentTests.pin(id, lat: 52.0 + dLat, lng: 5.0, hours: hours)
    }

    @Test("a picked town wins over GPS; no place is a denial only if they said no")
    func method() {
        #expect(OnboardingLanding.method(town: true, gps: true, denied: false) == .town)
        #expect(OnboardingLanding.method(town: true, gps: false, denied: true) == .town)
        #expect(OnboardingLanding.method(town: false, gps: true, denied: false) == .gps)
        #expect(OnboardingLanding.method(town: false, gps: false, denied: true) == .permissionDenied)
        #expect(OnboardingLanding.method(town: false, gps: false, denied: false) == .skipped)
        #expect(OnboardingLanding.Method.permissionDenied.rawValue == "permission_denied")
    }

    @Test("an open farm beats a nearer one with unknown hours")
    func prefersOpen() {
        let near = pin("near", dLat: 0.01)              // ~1 km, no hours
        let open = pin("open", dLat: 0.1, hours: "24/7") // ~11 km
        #expect(OnboardingLanding.firstFarm(in: [near, open], near: home)?.id == "open")
    }

    @Test("nothing open: the nearest farm")
    func nearestFallback() {
        let a = pin("a", dLat: 0.2), b = pin("b", dLat: 0.05)
        #expect(OnboardingLanding.firstFarm(in: [a, b], near: home)?.id == "b")
    }

    @Test("farms past the radius are not offered")
    func radius() {
        let far = pin("far", dLat: 1.0, hours: "24/7")   // ~111 km
        #expect(OnboardingLanding.firstFarm(in: [far], near: home) == nil)
    }
}
