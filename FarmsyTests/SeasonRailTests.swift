import Testing
@testable import Farmsy

struct SeasonRailTests {
    @Test func railStartsAtCurrentMonth() {
        #expect(SeasonRail.rotated(from: 12) == [12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11])
        #expect(SeasonRail.rotated(from: 1) == Array(1...12))
    }
}
