import Testing
import Foundation
@testable import Farmsy

struct SeasonFeedTests {
    private func item(_ slug: String, months: [Int], peak: [Int]) -> SeasonalItem {
        let json = """
        {"slug":"\(slug)","nl":"\(slug)","en":"\(slug)","months":\(months),"peak":\(peak),"category":"produce",
         "image":null,"storage":null,"note":null,"terms":["\(slug)"],"now":true}
        """
        return try! JSONDecoder().decode(SeasonalItem.self, from: Data(json.utf8))
    }

    @Test func decodesFeed() throws {
        let json = """
        {"week":51,"month":12,
         "hero":{"slug":"boerenkool","nl":"Boerenkool","en":"Kale","months":[11,12,1,2],"peak":[12,1],"category":"produce",
                 "image":"boerenkool","storage":null,"note":null,"terms":["boerenkool"],"now":true,"recipe":"stamppot"},
         "arriving":[],"leaving":[],
         "trending":{"source":"season","items":[]},
         "recipes":[]}
        """
        let feed = try JSONDecoder().decode(SeasonFeed.self, from: Data(json.utf8))
        #expect(feed.hero?.item.slug == "boerenkool")
        #expect(feed.hero?.recipe == "stamppot")
        #expect(feed.trending.isInterest == false)
    }

    @Test func decodesFrenchAndGermanNamesWhenSent() throws {
        let json = """
        {"slug":"spruitjes","nl":"Spruitjes","en":"Brussels sprouts","fr":"Choux de Bruxelles","de":"Rosenkohl",
         "months":[10],"peak":[11],"category":"produce","image":null,"storage":null,"note":null,"terms":[],"now":true}
        """
        let sent = try JSONDecoder().decode(SeasonalItem.self, from: Data(json.utf8))
        #expect(sent.de == "Rosenkohl")
        #expect(sent.fr == "Choux de Bruxelles")
        #expect(item("kale", months: [1], peak: [1]).de == nil)
    }

    @Test func fallbackBuildsFromSeasons() {
        let items = [item("a", months: [11, 12], peak: [12]),   // leaving in 12
                     item("b", months: [12, 1], peak: [12]),    // arriving in 12
                     item("c", months: Array(1...12), peak: [12])] // all year: not news
        let feed = SeasonFeed.fallback(seasons: items, month: 12, recipes: [], week: 0)
        #expect(feed.hero?.item.slug == "a")
        #expect(feed.arriving.map(\.slug) == ["b"])
        #expect(feed.leaving.map(\.slug) == ["a"])
        #expect(feed.trending.source == "season")
        #expect(feed.trending.items.map(\.slug) == ["b"])  // the hero is left out
    }

    @Test func customListItemsAreNotCounted() {
        #expect(ProductInterest.countable(["custom:zeep", "pompoen", "Bad"]) == ["pompoen"])
    }
}
