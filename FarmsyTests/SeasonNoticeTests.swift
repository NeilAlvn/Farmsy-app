import Testing
import Foundation
@testable import Farmsy

struct SeasonNoticeTests {
    private func item(_ slug: String, months: String = "[4,5,6]") -> String {
        """
        {"slug":"\(slug)","nl":"\(slug)","en":"\(slug)","months":\(months),"peak":[5],"category":"produce",
         "image":null,"storage":null,"note":null,"terms":["\(slug)"],"now":true}
        """
    }

    private func feed(hero: String?, arriving: [String]) -> SeasonFeed {
        let h = hero.map { item($0) } ?? "null"
        let json = """
        {"week":20,"month":5,"hero":\(h),"arriving":[\(arriving.map { item($0) }.joined(separator: ","))],
         "leaving":[],"trending":{"source":"season","items":[]},"recipes":[]}
        """
        return try! JSONDecoder().decode(SeasonFeed.self, from: Data(json.utf8))
    }

    @Test func heroFirst() {
        let p = SeasonNotice.pick(feed(hero: "asperges", arriving: ["aardbeien"]), announced: []) { _ in 4 }
        #expect(p == .init(slug: "asperges", name: "asperges", count: 4))
    }

    @Test func skipsAnnouncedAndFarmlessThenFallsToArriving() {
        let f = feed(hero: "asperges", arriving: ["asperges", "rabarber", "aardbeien"])
        let p = SeasonNotice.pick(f, announced: ["asperges"]) { $0.slug == "rabarber" ? 0 : nil }
        #expect(p == .init(slug: "aardbeien", name: "aardbeien", count: nil))   // unknown count still goes
    }

    @Test func nothingNewMeansNoNotification() {
        #expect(SeasonNotice.pick(feed(hero: "asperges", arriving: []), announced: ["asperges"]) { _ in 3 } == nil)
        #expect(SeasonNotice.pick(feed(hero: nil, arriving: []), announced: []) { _ in 3 } == nil)
    }

    @Test func allYearProductsAreNotNews() {
        let json = """
        {"week":20,"month":5,"hero":\(item("eieren", months: "[1,2,3,4,5,6,7,8,9,10,11,12]")),"arriving":[],
         "leaving":[],"trending":{"source":"season","items":[]},"recipes":[]}
        """
        let f = try! JSONDecoder().decode(SeasonFeed.self, from: Data(json.utf8))
        #expect(SeasonNotice.pick(f, announced: []) { _ in 3 } == nil)
    }

    @Test func nextSaturdayMorning() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "Europe/Amsterdam")!
        let d = { (s: String) in ISO8601DateFormatter().date(from: s)! }
        // Monday 21 Dec 2026 → Saturday 26 Dec 09:30 CET (08:30Z).
        #expect(SeasonNotice.nextFire(after: d("2026-12-21T12:00:00Z"), calendar: cal) == d("2026-12-26T08:30:00Z"))
        // Saturday after 09:30 → the next Saturday, never twice in a week.
        #expect(SeasonNotice.nextFire(after: d("2026-12-26T09:00:00Z"), calendar: cal) == d("2027-01-02T08:30:00Z"))
        // Saturday before 09:30 → that same morning.
        #expect(SeasonNotice.nextFire(after: d("2026-12-26T07:00:00Z"), calendar: cal) == d("2026-12-26T08:30:00Z"))
    }

    @Test func settleCountsOnlyFiredNotifications() {
        let now = Date(timeIntervalSince1970: 1000)
        #expect(SeasonNotice.settle(announced: ["a"], pending: "b|2000", now: now) == nil)   // not fired yet
        #expect(SeasonNotice.settle(announced: ["a"], pending: "b|900", now: now) == ["a", "b"])
        #expect(SeasonNotice.settle(announced: ["a"], pending: nil, now: now) == nil)
        let full = (1...12).map(String.init)
        #expect(SeasonNotice.settle(announced: full, pending: "x|1", now: now) == Array(full.dropFirst()) + ["x"])
    }
}
