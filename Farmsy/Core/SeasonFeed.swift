import Foundation
import Observation
import Supabase

// The Season tab's content, as GET /api/season-feed serves it. When the fetch
// fails the same shape is built from what Home and Discover already loaded, so
// the tab is never empty.

struct SeasonHero: Decodable, Sendable {
    let item: SeasonalItem
    let recipe: String?
    private enum K: String, CodingKey { case recipe }
    init(item: SeasonalItem, recipe: String?) { self.item = item; self.recipe = recipe }
    init(from decoder: Decoder) throws {
        item = try SeasonalItem(from: decoder)
        recipe = try decoder.container(keyedBy: K.self).decodeIfPresent(String.self, forKey: .recipe)
    }
}

struct SeasonFeed: Decodable, Sendable {
    struct Trending: Decodable, Sendable {
        let source: String
        let items: [SeasonalItem]
        var isInterest: Bool { source == "interest" }
    }
    let week: Int
    let month: Int
    let hero: SeasonHero?
    let arriving: [SeasonalItem]
    let leaving: [SeasonalItem]
    let trending: Trending
    let recipes: [Recipe]

    static func fallback(seasons: [SeasonalItem], month: Int, recipes: [Recipe], week: Int) -> SeasonFeed {
        let news = seasons.filter { $0.months.count < 12 }
        let prev = month == 1 ? 12 : month - 1, next = month == 12 ? 1 : month + 1
        let peak = news.filter { $0.peak.contains(month) }.sorted { $0.slug < $1.slug }
        let cook = recipes.filter { $0.months.contains(month) }
            .sorted { $0.isFree != $1.isFree ? $0.isFree : ($0.title["nl"] ?? "") < ($1.title["nl"] ?? "") }
        let hero = peak.isEmpty ? nil : peak[week % peak.count]
        // Without the hero, or the list would open with it.
        let rest = peak.filter { $0.slug != hero?.slug }
        let rotated = rest.isEmpty ? [] : (0..<min(5, rest.count)).map { rest[(week + $0) % rest.count] }
        return SeasonFeed(
            week: week, month: month,
            hero: hero.map { h in SeasonHero(item: h, recipe: cook.first { $0.productIds.contains(h.slug) }?.slug) },
            arriving: news.filter { $0.months.contains(month) && !$0.months.contains(prev) },
            leaving: news.filter { $0.months.contains(month) && !$0.months.contains(next) },
            trending: Trending(source: "season", items: rotated),
            recipes: Array(cook.prefix(10)))
    }
}

@MainActor @Observable
final class SeasonFeedStore {
    static let shared = SeasonFeedStore()
    private(set) var feed: SeasonFeed?
    private(set) var failed = false
    private var fetchedAt: Date?
    private init() {}

    func load() async {
        if let fetchedAt, Date().timeIntervalSince(fetchedAt) < 3600, feed != nil { return }
        let url = Backend.webAPI.appending(path: "season-feed")
        if let (data, resp) = try? await URLSession.shared.data(from: url),
           (resp as? HTTPURLResponse)?.statusCode == 200,
           let decoded = try? JSONDecoder().decode(SeasonFeed.self, from: data) {
            feed = decoded; fetchedAt = Date(); failed = false
            return
        }
        await Seasons.shared.loadIfNeeded()
        await RecipesStore.shared.loadIfNeeded()
        let s = Seasons.shared
        guard s.loaded else { failed = feed == nil; return }
        let week = Calendar(identifier: .iso8601).component(.weekOfYear, from: Date())
        feed = .fallback(seasons: s.items, month: s.month, recipes: RecipesStore.shared.all, week: week)
        failed = false
    }
}

/// The anonymous interest counter behind "Veel bekeken deze week" (web 093).
/// Fire and forget; never in DEBUG so testing does not move the ranking.
enum ProductInterest {
    enum Kind: String { case recipe, list }

    static func countable(_ ids: [String]) -> [String] {
        let ok = try! Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
        return Array(Set(ids.filter { $0.wholeMatch(of: ok) != nil })).sorted().prefix(20).map { $0 }
    }

    static func bump(_ ids: [String], kind: Kind) {
        #if DEBUG
        return
        #else
        let ids = countable(ids)
        guard !ids.isEmpty else { return }
        Task.detached {
            struct P: Encodable { let ids: [String]; let kind: String }
            _ = try? await supabase.rpc("bump_product_interest", params: P(ids: ids, kind: kind.rawValue)).execute()
        }
        #endif
    }
}
