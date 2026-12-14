import Foundation
import Testing
@testable import Farmsy

/// One typo in an event name splits a funnel into two bars that never add up.
/// The names are spelled once, here, and this pins the spelling rule.
struct AnalyticsEventTests {

    static let snake = try! NSRegularExpression(pattern: "^[a-z][a-z0-9_]*$")
    static func isSnake(_ s: String) -> Bool {
        snake.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
    }

    @Test("every event name is snake_case and unique")
    func eventNames() {
        let names = AnalyticsEvent.allCases.map(\.rawValue)
        #expect(Set(names).count == names.count)
        for n in names { #expect(Self.isSnake(n), "\(n)") }
    }

    @Test("the three new events exist under the agreed names")
    func newEvents() {
        #expect(AnalyticsEvent.tabViewed.rawValue == "tab_viewed")
        #expect(AnalyticsEvent.shoppingItemAdded.rawValue == "shopping_item_added")
        #expect(AnalyticsEvent.authPrompted.rawValue == "auth_prompted")
        #expect(AnalyticsValue.ListSource.farmDetail.rawValue == "farm_detail")
        #expect(AnalyticsValue.ListSource.discover.rawValue == "discover")
        #expect(AnalyticsValue.Trigger.trips.rawValue == "trips")
        #expect(AnalyticsValue.Trigger.restore.rawValue == "restore")
    }

    @Test("glass menu and recipe events")
    func glassMenuAndRecipeEvents() {
        #expect(AnalyticsEvent.menuOpened.rawValue == "menu_opened")
        #expect(AnalyticsValue.Trigger.recipe.rawValue == "recipe")
        #expect(AnalyticsValue.Trigger.menu.rawValue == "menu")
        #expect(AnalyticsValue.MenuSource.swipe.rawValue == "swipe")
    }

    @Test("the link events and props carry the spec's names (F3/F4a)")
    func linkEvents() {
        #expect(AnalyticsEvent.appOpenedFromLink.rawValue == "app_opened_from_link")
        #expect(AnalyticsEvent.installReferrer.rawValue == "install_referrer")
        #expect(AnalyticsProp.farm == "farm")
        #expect(AnalyticsProp.campaign == "campaign")
        #expect(AnalyticsProp.medium == "medium")
    }
}
