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
    let imagePath: String?

    enum CodingKeys: String, CodingKey {
        case id, slug, kind, course, vegetarian, months, title, minutes
        case isFree = "is_free", imagePath = "image_path"
    }

    func title(lang: String) -> String { title[lang] ?? title["nl"] ?? slug }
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

    var showsCourses: Bool { segment == .inSeason || segment == .dishes }

    func apply(_ all: [Recipe], month: Int) -> [Recipe] {
        all.filter { r in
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
/// policy `recipes_read_published`). ponytail: all ~1100 rows in one query;
/// page it if the list grows past a few thousand.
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
            all = try await supabase.from("recipes")
                .select("id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path")
                .order("slug")
                .execute().value
            loaded = true
        } catch {
            // Non-fatal: stay unloaded so the next call retries; the screen offers a retry button.
            failed = true
        }
    }
}
