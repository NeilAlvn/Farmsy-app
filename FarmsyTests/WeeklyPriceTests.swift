import Foundation
import Testing
@testable import Farmsy

/// The paywall shows the yearly price per week. It must round down, so the
/// weekly figure times 52 never comes to more than the price actually charged.
struct WeeklyPriceTests {

    private func formatter(_ locale: String, _ currency: String) -> NumberFormatter {
        let f = NumberFormatter()
        f.numberStyle = .currency
        f.locale = Locale(identifier: locale)
        f.currencyCode = currency
        return f
    }

    @Test("€19,99 a year is €0,38 a week in Dutch format")
    func dutchEuro() {
        let s = PurchaseStore.weeklyPrice(yearly: Decimal(string: "19.99")!, formatter: formatter("nl_NL", "EUR"))
        #expect(s == formatter("nl_NL", "EUR").string(from: 0.38))
    }

    @Test("rounds down, never up: 29.99 / 52 = 0.5767 shows 0.57")
    func roundsDown() {
        let s = PurchaseStore.weeklyPrice(yearly: Decimal(string: "29.99")!, formatter: formatter("en_US", "USD"))
        #expect(s == "$0.57")
    }

    @Test("an exact amount stays exact")
    func exact() {
        let s = PurchaseStore.weeklyPrice(yearly: 52, formatter: formatter("en_US", "USD"))
        #expect(s == "$1.00")
    }

    @Test("no price, no claim")
    func zero() {
        #expect(PurchaseStore.weeklyPrice(yearly: 0, formatter: formatter("en_US", "USD")) == nil)
    }
}
