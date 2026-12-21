import Foundation
import Supabase

/// One published recipe, as `public.recipes` stores it (web migration 091).
/// Only the list columns: the method lives in `recipe_bodies` and is fetched
/// by the detail screen (separate spec).
struct Recipe: Decodable, Identifiable, Sendable, Equatable {
    enum Kind: String, Decodable, Sendable { case dish, preserve, storage }
    let id: UUID
    let slug: String
    let kind: Kind
    let course: String?
    let vegetarian: Bool
    let months: [Int]
    let isFree: Bool
    let title: [String: String]
    let minutes: Int?
    var imagePath: String?
    var productIds: [String] = []

    enum CodingKeys: String, CodingKey {
        case id, slug, kind, course, vegetarian, months, title, minutes
        case isFree = "is_free", imagePath = "image_path", ingredients = "recipe_ingredients"
    }
    private struct Ing: Decodable { let product_id: String? }

    var imageURL: URL? {
        guard let p = imagePath, !p.isEmpty else { return nil }
        return p.hasPrefix("http") ? URL(string: p)
            : URL(string: "\(Backend.supabaseURL.absoluteString)/storage/v1/object/public/\(p)")
    }

    /// The small version for cards in a list: same path with `/full/` swapped
    /// for `/card/` (480×360 WebP next to the 1200×900 one), so a grid of 1000
    /// recipes never downloads detail-size photos. Other paths fall back to the
    /// one image there is.
    var thumbURL: URL? {
        guard let p = imagePath, p.contains("/full/") else { return imageURL }
        var r = self; r.imagePath = p.replacingOccurrences(of: "/full/", with: "/card/")
        return r.imageURL
    }

    func title(lang: String) -> String { title[lang] ?? title["nl"] ?? slug }
}

extension Recipe {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(id: try c.decode(UUID.self, forKey: .id), slug: try c.decode(String.self, forKey: .slug),
                  kind: try c.decode(Kind.self, forKey: .kind), course: try c.decodeIfPresent(String.self, forKey: .course),
                  vegetarian: try c.decode(Bool.self, forKey: .vegetarian), months: try c.decode([Int].self, forKey: .months),
                  isFree: try c.decode(Bool.self, forKey: .isFree), title: try c.decode([String: String].self, forKey: .title),
                  minutes: try c.decodeIfPresent(Int.self, forKey: .minutes), imagePath: try c.decodeIfPresent(String.self, forKey: .imagePath),
                  productIds: Array(Set((try c.decodeIfPresent([Ing].self, forKey: .ingredients) ?? []).compactMap(\.product_id))).sorted())
    }
}

enum RecipeSegment: CaseIterable, Hashable {
    case inSeason, dishes, preserves, storage

    var title: String {
        switch self {
        case .inSeason: String(localized: "recipes.segment.inSeason", defaultValue: "In season")
        case .dishes: String(localized: "Dishes")
        case .preserves: String(localized: "Preserving")
        case .storage: String(localized: "Storing")
        }
    }
}

struct RecipeFilter: Equatable {
    static let courses = ["soup", "main", "salad_side", "breakfast_lunch", "sweet", "leftover"]

    var segment: RecipeSegment = .inSeason
    var vegetarian = false
    var quick = false
    var course: String? = nil
    /// Free text from the search field. While set, it searches every recipe
    /// (title in any language, or a product it uses) and the segment and course
    /// step aside: someone typing "pompoen" wants every pumpkin recipe.
    var query = ""

    var showsCourses: Bool { segment == .inSeason || segment == .dishes }

    func apply(_ all: [Recipe], month: Int) -> [Recipe] {
        let q = ProductMatch.fold(query.trimmingCharacters(in: .whitespaces))
        if !q.isEmpty {
            return all.filter { r in
                if vegetarian, !r.vegetarian { return false }
                if quick, (r.minutes ?? .max) >= 30 { return false }
                return r.title.values.contains { ProductMatch.fold($0).contains(q) }
                    || r.productIds.contains { ProductMatch.fold($0).contains(q) }
            }
        }
        return all.filter { r in
            switch segment {
            case .inSeason: guard r.kind == .dish, r.months.contains(month) else { return false }
            case .dishes: guard r.kind == .dish else { return false }
            case .preserves: guard r.kind == .preserve else { return false }
            case .storage: guard r.kind == .storage else { return false }
            }
            if vegetarian, !r.vegetarian { return false }
            if quick, (r.minutes ?? .max) >= 30 { return false }
            if showsCourses, let course, r.course != course { return false }
            return true
        }
    }
}

enum SegmentMath {
    /// Which of `count` equal segments a finger at `x` is over, clamped.
    static func index(atX x: CGFloat, width: CGFloat, count: Int) -> Int {
        guard width > 0, count > 0 else { return 0 }
        return min(max(Int(x / (width / CGFloat(count))), 0), count - 1)
    }
}

/// Published recipes, read once per launch straight from Supabase (anon RLS
/// policy `recipes_read_published`). Paged: the server caps a select at 1000 rows.
@MainActor @Observable
final class RecipesStore {
    static let shared = RecipesStore()
    private(set) var all: [Recipe] = []
    private(set) var loaded = false
    private(set) var failed = false

    func loadIfNeeded() async {
        guard !loaded else { return }
        failed = false
        do {
            // Server caps a select at 1000 rows (max_rows), so page until an empty
            // page. Not a short one: a lower cap would make the first page look
            // like the last and silently cut the list.
            let pageSize = 1000
            var rows: [Recipe] = []
            while true {
                let page: [Recipe] = try await supabase.from("recipes")
                    .select("id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path,recipe_ingredients(product_id)")
                    .order("slug")
                    .range(from: rows.count, to: rows.count + pageSize - 1)
                    .execute().value
                if page.isEmpty { break }
                rows += page
            }
            all = rows
            loaded = true
        } catch {
            // Non-fatal: stay unloaded so the next call retries; the screen offers a retry button.
            failed = true
        }
    }
}

extension RecipesStore {
    nonisolated static func freeOfMonth(_ all: [Recipe], month: Int) -> Recipe? {
        all.first { $0.isFree && $0.kind == .dish && $0.months.contains(month) }
    }
    nonisolated static func cookThisSeason(_ all: [Recipe], month: Int) -> [Recipe] {
        let dishes = all.filter { $0.kind == .dish && $0.months.contains(month) }
        return Array((dishes.filter(\.isFree) + dishes.filter { !$0.isFree }).prefix(3))
    }
    nonisolated static func lockedInSeason(_ all: [Recipe], month: Int, week: Int, limit: Int) -> [Recipe] {
        let pool = all.filter { !$0.isFree && $0.kind == .dish && $0.months.contains(month) }
        guard !pool.isEmpty else { return [] }
        return (0..<min(limit, pool.count)).map { pool[(week + $0) % pool.count] }
    }
    nonisolated static func count(_ all: [Recipe], forProduct id: String) -> Int {
        all.reduce(0) { $0 + ($1.productIds.contains(id) ? 1 : 0) }
    }
    func freeOfMonth(_ month: Int) -> Recipe? { Self.freeOfMonth(all, month: month) }
    func cookThisSeason(_ month: Int) -> [Recipe] { Self.cookThisSeason(all, month: month) }
    func lockedInSeason(_ month: Int, week: Int, limit: Int = 6) -> [Recipe] { Self.lockedInSeason(all, month: month, week: week, limit: limit) }
    func count(forProduct id: String) -> Int { Self.count(all, forProduct: id) }
}

/// The parts of a recipe the list doesn't load. `body` is nil when RLS hides
/// it (a locked recipe for a non-member).
struct RecipeDetail: Decodable, Sendable {
    struct Ingredient: Decodable, Sendable { let position: Int; let amount: String?; let label: [String: String] }
    struct Body: Decodable, Sendable { let steps: [[String: String]]; let tips: [[String: String]] }
    let intro: [String: String]
    let atTheFarm: [String: String]?
    let serves: Int?
    let ingredients: [Ingredient]
    let body: Body?

    enum CodingKeys: String, CodingKey {
        case intro, serves, atTheFarm = "at_the_farm", ingredients = "recipe_ingredients", body = "recipe_bodies"
    }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        intro = try c.decode([String: String].self, forKey: .intro)
        atTheFarm = try c.decodeIfPresent([String: String].self, forKey: .atTheFarm)
        serves = try c.decodeIfPresent(Int.self, forKey: .serves)
        ingredients = (try c.decodeIfPresent([Ingredient].self, forKey: .ingredients) ?? []).sorted { $0.position < $1.position }
        // PostgREST embeds a one-to-one table as an object; tolerate an array too.
        if let one = try? c.decodeIfPresent(Body.self, forKey: .body) { body = one }
        else { body = (try? c.decodeIfPresent([Body].self, forKey: .body))??.first }
    }
}

extension RecipesStore {
    func detail(for id: UUID) async throws -> RecipeDetail {
        try await supabase.from("recipes")
            .select("intro,at_the_farm,serves,recipe_ingredients(position,amount,label),recipe_bodies(steps,tips)")
            .eq("id", value: id.uuidString)
            .single()
            .execute().value
    }
}
