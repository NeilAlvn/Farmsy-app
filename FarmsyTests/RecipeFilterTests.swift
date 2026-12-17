import Foundation
import Testing
@testable import Farmsy

struct RecipeFilterTests {
    static func r(_ slug: String, _ kind: Recipe.Kind, course: String? = nil, veg: Bool = false,
                  months: [Int] = [12], minutes: Int? = 45, free: Bool = false, products: [String] = []) -> Recipe {
        Recipe(id: UUID(), slug: slug, kind: kind, course: course, vegetarian: veg, months: months,
               isFree: free, title: ["nl": slug], minutes: minutes, imagePath: nil, productIds: products)
    }
    static let all = [
        r("stamppot", .dish, course: "main", months: [11, 12, 1]),
        r("soep", .dish, course: "soup", veg: true, months: [12], minutes: 25),
        r("aardbei-salade", .dish, course: "salad_side", veg: true, months: [6], minutes: 10),
        r("jam", .preserve, months: [6, 7]),
        r("kool-bewaren", .storage, months: [10, 11, 12]),
    ]
    func slugs(_ f: RecipeFilter, month: Int = 12) -> [String] { f.apply(Self.all, month: month).map(\.slug) }

    @Test("in season = dishes whose months contain the current month")
    func inSeason() { #expect(slugs(RecipeFilter()) == ["stamppot", "soep"]) }

    @Test("each other segment picks its kind, ignoring the month")
    func kinds() {
        #expect(slugs(RecipeFilter(segment: .dishes)) == ["stamppot", "soep", "aardbei-salade"])
        #expect(slugs(RecipeFilter(segment: .preserves)) == ["jam"])
        #expect(slugs(RecipeFilter(segment: .storage)) == ["kool-bewaren"])
    }

    @Test("chips combine with AND; null minutes never counts as quick")
    func chips() {
        #expect(slugs(RecipeFilter(segment: .dishes, vegetarian: true)) == ["soep", "aardbei-salade"])
        #expect(slugs(RecipeFilter(segment: .dishes, vegetarian: true, quick: true, course: "soup")) == ["soep"])
        let noMinutes = [Self.r("x", .dish, minutes: nil)]
        #expect(RecipeFilter(segment: .dishes, quick: true).apply(noMinutes, month: 12).isEmpty)
    }

    @Test("course is ignored where course chips are hidden")
    func courseHidden() {
        #expect(RecipeFilter(segment: .preserves).showsCourses == false)
        #expect(slugs(RecipeFilter(segment: .preserves, course: "soup")) == ["jam"])
    }

    @Test("title falls back to nl, then slug")
    func title() {
        let x = Recipe(id: UUID(), slug: "s", kind: .dish, course: nil, vegetarian: false, months: [1],
                       isFree: true, title: ["nl": "Soep", "en": "Soup"], minutes: nil, imagePath: nil)
        #expect(x.title(lang: "en") == "Soup")
        #expect(x.title(lang: "de") == "Soep")
    }

    @Test("a drag position maps to a segment, clamped at both ends")
    func segmentIndex() {
        #expect(SegmentMath.index(atX: -5, width: 400, count: 4) == 0)
        #expect(SegmentMath.index(atX: 150, width: 400, count: 4) == 1)
        #expect(SegmentMath.index(atX: 399, width: 400, count: 4) == 3)
        #expect(SegmentMath.index(atX: 900, width: 400, count: 4) == 3)
    }

    @Test func freeOfMonthPicksTheFreeDishForThatMonth() {
        let all = [Self.r("a", .dish), Self.r("b", .dish, free: true), Self.r("c", .dish, months: [1], free: true)]
        #expect(RecipesStore.freeOfMonth(all, month: 12)?.slug == "b")
        #expect(RecipesStore.freeOfMonth(all, month: 3) == nil)
    }

    @Test func cookThisSeasonPutsTheFreeOneFirstAndStopsAtThree() {
        let all = [Self.r("a", .dish), Self.r("b", .dish), Self.r("c", .dish), Self.r("d", .dish, free: true), Self.r("e", .preserve)]
        #expect(RecipesStore.cookThisSeason(all, month: 12).map(\.slug) == ["d", "a", "b"])
    }

    @Test func lockedInSeasonRotatesByWeekAndSkipsFree() {
        let all = [Self.r("a", .dish), Self.r("b", .dish, free: true), Self.r("c", .dish), Self.r("d", .dish)]
        #expect(RecipesStore.lockedInSeason(all, month: 12, week: 0, limit: 2).map(\.slug) == ["a", "c"])
        #expect(RecipesStore.lockedInSeason(all, month: 12, week: 1, limit: 2).map(\.slug) == ["c", "d"])
    }

    @Test func countForProductCountsRecipesNotIngredients() {
        let all = [Self.r("a", .dish, products: ["pompoen", "ui"]), Self.r("b", .dish, products: ["pompoen"]), Self.r("c", .dish, products: ["ui"])]
        #expect(RecipesStore.count(all, forProduct: "pompoen") == 2)
        #expect(RecipesStore.count(all, forProduct: "prei") == 0)
    }

    @Test func imageURLHandlesFullURLAndStoragePath() {
        var x = Self.r("a", .dish); x.imagePath = "https://cdn.example/x.jpg"
        #expect(x.imageURL?.absoluteString == "https://cdn.example/x.jpg")
        x.imagePath = "recipe-images/a.jpg"
        #expect(x.imageURL?.absoluteString == "\(Backend.supabaseURL.absoluteString)/storage/v1/object/public/recipe-images/a.jpg")
        x.imagePath = nil
        #expect(x.imageURL == nil)
    }

    @Test("search spans every segment, matches title or product, keeps the chips")
    func search() {
        let list = Self.all + [Self.r("hutspot", .dish, months: [1], products: ["wortel"])]
        let f = RecipeFilter(segment: .storage, course: "soup", query: " KOOL ")
        #expect(f.apply(list, month: 12).map(\.slug) == ["kool-bewaren"])
        #expect(RecipeFilter(query: "wortel").apply(list, month: 12).map(\.slug) == ["hutspot"])
        #expect(RecipeFilter(vegetarian: true, query: "a").apply(list, month: 12).map(\.slug) == ["aardbei-salade"])
    }

    @Test func thumbURLSwapsFullForCard() {
        var x = Self.r("x", .dish); x.imagePath = "recipe-images/full/x.webp"
        #expect(x.thumbURL?.absoluteString.hasSuffix("/recipe-images/card/x.webp") == true)
        x.imagePath = "recipe-images/a.jpg"
        #expect(x.thumbURL == x.imageURL)
    }
}
