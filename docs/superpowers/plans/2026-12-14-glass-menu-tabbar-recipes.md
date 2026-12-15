# Glass menu, bending tab bar and recipes tab — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the Profile sheet with a frosted glass drawer, make the tab pill a glass bar with a lens that follows the thumb, and replace the Community tab with a Recipes tab whose filter is a stretchy segmented control. iOS and Android.

**Architecture:** Pure recipe model + filter logic in `Core` on both platforms (unit-tested). A store reads published recipes straight from Supabase (RLS policy `recipes_read_published` already allows anon reads). UI pieces are new views next to the existing primitives; `AppShell` / `MainScreen` swap the Profile sheet for an overlay and the Community tab for Recipes. `ProfileScreen` is reused inside the drawer instead of being split up.

**Tech Stack:** SwiftUI (iOS 17+, Liquid Glass APIs behind `#available(iOS 26, *)`), Swift Testing; Kotlin + Jetpack Compose (minSdk 26, `RenderEffect` blur on API 31+), JUnit4; supabase-swift / supabase-kt postgrest.

**Spec:** `docs/superpowers/specs/2026-12-14-glass-menu-tabbar-recipes-design.md`

## Global Constraints

- iOS deployment target stays 17.0. Every Liquid Glass call sits behind `if #available(iOS 26, *)` with a material fallback.
- Android minSdk stays 26. Blur only on API 31+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`); below that a cream surface at 92% alpha.
- Tabs, in order: `home, shopping, map, discover, recipes`.
- Segments, in order: Nu in seizoen · Gerechten · Inmaken · Bewaren (`inSeason, dishes, preserves, storage`).
- Segment queries: inSeason = `kind == dish && months contains current month`; dishes = `kind == dish`; preserves = `kind == preserve`; storage = `kind == storage`.
- Chips (AND): Vegetarisch = `vegetarian`; < 30 min = `minutes < 30` (null minutes never passes); course chips `soup, main, salad_side, breakfast_lunch, sweet, leftover`, only under inSeason and dishes.
- Non-free recipes (`is_free == false`) show a lock for users without full access and open Plus with trigger `recipe`.
- Event names are spelled only in `AnalyticsEvent.swift` / `AnalyticsEvent.kt`, same order; `scripts/analytics-parity.sh` must pass.
- Reduce Motion: no lens, no stretch, no scale; cross-fades only. Reduce Transparency: solid `surface` instead of glass.
- All user-facing strings through `String(localized:)` (iOS, add to `Localizable.xcstrings`) and `strings.xml` (Android, `values` + `values-nl` + the other existing locales with the English text where no translation exists).

## Setup (once, before Task 1)

Work in the worktree `~/Developer/Farmsy-app-glass` on branch `feat/glass-recipes`.

```bash
cp ~/Developer/Farmsy-app/android/local.properties ~/Developer/Farmsy-app-glass/android/
xcrun simctl list devices booted   # boot an iPhone simulator if none is listed
```

iOS test command used below (`$SIM` = a booted simulator name, e.g. `iPhone 17`):

```bash
xcodebuild test -quiet -project Farmsy.xcodeproj -scheme Farmsy -configuration Debug \
  -destination "platform=iOS Simulator,name=$SIM" -only-testing:FarmsyTests \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO
```

Android test command used below (run from `android/`):

```bash
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew testDebugUnitTest -Dorg.gradle.java.home="$JAVA_HOME"
```

New Swift files are picked up automatically (the Xcode project uses synchronized folders).

## File structure

| File | Responsibility |
|---|---|
| `Farmsy/Core/Recipes.swift` (new) | `Recipe` model, `RecipeSegment`, `RecipeFilter.apply`, `SegmentMath.index`, `RecipesStore` |
| `FarmsyTests/RecipeFilterTests.swift` (new) | filter + segment math tests |
| `Farmsy/Core/AnalyticsEvent.swift` | `menuOpened`, `Trigger.recipe`, `Trigger.menu`, `MenuSource` |
| `Farmsy/App/Glass.swift` (new) | `GlassSurface` modifier (glass / material / solid), `StretchySegmentedControl` |
| `Farmsy/App/UI.swift` | `FloatingTabBar` becomes glass with lens |
| `Farmsy/Features/Recipes/RecipesScreen.swift` (new) | Recipes tab: header, filter, chips, grid, card |
| `Farmsy/Features/Main/GlassMenu.swift` (new) | drawer overlay wrapping `ProfileScreen(inDrawer: true)` |
| `Farmsy/Features/Main/AppShell.swift` | Recipes tab, drawer state, Profile sheet + nested bindings removed |
| `Farmsy/Features/Profile/ProfileScreen.swift` | `inDrawer` mode: greeting header, Community row |
| `Farmsy/Assets.xcassets/Tabs/tab-recipes(-fill).imageset` (new) | glyphs |
| `android/.../core/Recipes.kt` (new) | same model/filter/store |
| `android/.../test/.../core/RecipeFilterTest.kt` (new) | same tests |
| `android/.../core/AnalyticsEvent.kt` | same events |
| `android/.../ui/theme/Glass.kt` (new) | `glassSurface` modifier, `StretchySegmentedControl` |
| `android/.../features/recipes/RecipesScreen.kt` (new) | Recipes tab |
| `android/.../features/main/GlassMenu.kt` (new) | drawer overlay |
| `android/.../features/main/MainScreen.kt` | tab enum, tab bar lens, drawer wiring |
| `android/.../features/profile/ProfileScreen.kt` | `inDrawer` mode |
| `android/app/src/main/res/drawable/ic_tab_recipes(_fill).xml` (new) | glyphs |

(`android/...` = `android/app/src/main/java/app/farmsy/android`.)

---

### Task 1: Recipe model and filter (iOS + Android)

**Files:**
- Create: `Farmsy/Core/Recipes.swift`
- Create: `FarmsyTests/RecipeFilterTests.swift`
- Create: `android/app/src/main/java/app/farmsy/android/core/Recipes.kt`
- Create: `android/app/src/test/java/app/farmsy/android/core/RecipeFilterTest.kt`

**Interfaces:**
- Produces (Swift): `struct Recipe`, `enum RecipeSegment: CaseIterable { inSeason, dishes, preserves, storage }`, `struct RecipeFilter { segment, vegetarian, quick, course; var showsCourses: Bool; func apply(_: [Recipe], month: Int) -> [Recipe] }`, `static let RecipeFilter.courses: [String]`, `enum SegmentMath { static func index(atX: CGFloat, width: CGFloat, count: Int) -> Int }`.
- Produces (Kotlin): `data class Recipe`, `enum class RecipeSegment`, `data class RecipeFilter(...).apply(all, month)`, `RecipeFilter.COURSES`, `object SegmentMath { fun index(x: Float, width: Float, count: Int): Int }`.

- [ ] **Step 1: Write the failing iOS test**

```swift
// FarmsyTests/RecipeFilterTests.swift
import Foundation
import Testing
@testable import Farmsy

struct RecipeFilterTests {
    static func r(_ slug: String, _ kind: Recipe.Kind, course: String? = nil, veg: Bool = false,
                  months: [Int] = [12], minutes: Int? = 45) -> Recipe {
        Recipe(id: UUID(), slug: slug, kind: kind, course: course, vegetarian: veg, months: months,
               isFree: false, title: ["nl": slug], minutes: minutes, imagePath: nil)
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
}
```

- [ ] **Step 2: Run it, expect a compile failure** ("cannot find 'Recipe' in scope"). Command: iOS test command from Setup.

- [ ] **Step 3: Implement**

```swift
// Farmsy/Core/Recipes.swift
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
        case .inSeason: String(localized: "In season")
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

    func loadIfNeeded() async {
        guard !loaded else { return }
        do {
            all = try await supabase.from("recipes")
                .select("id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path")
                .order("slug")
                .execute().value
        } catch {
            Observability.error(error)   // see step 3a
        }
        loaded = true
    }
}
```

- [ ] **Step 3a:** Check how other stores report a failed fetch (`grep -n "catch" Farmsy/Core/FavoritesStore.swift`) and use the same call instead of `Observability.error(error)` if that function does not exist.

- [ ] **Step 4: Run iOS tests, expect PASS.**

- [ ] **Step 5: Write the failing Android test**

```kotlin
// android/app/src/test/java/app/farmsy/android/core/RecipeFilterTest.kt
package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeFilterTest {
    private fun r(slug: String, kind: String, course: String? = null, veg: Boolean = false,
                  months: List<Int> = listOf(12), minutes: Int? = 45) =
        Recipe(id = slug, slug = slug, kind = kind, course = course, vegetarian = veg, months = months,
               isFree = false, title = mapOf("nl" to slug), minutes = minutes, imagePath = null)

    private val all = listOf(
        r("stamppot", "dish", course = "main", months = listOf(11, 12, 1)),
        r("soep", "dish", course = "soup", veg = true, minutes = 25),
        r("aardbei-salade", "dish", course = "salad_side", veg = true, months = listOf(6), minutes = 10),
        r("jam", "preserve", months = listOf(6, 7)),
        r("kool-bewaren", "storage", months = listOf(10, 11, 12)),
    )
    private fun slugs(f: RecipeFilter, month: Int = 12) = f.apply(all, month).map { it.slug }

    @Test fun `in season is dishes whose months contain the current month`() =
        assertEquals(listOf("stamppot", "soep"), slugs(RecipeFilter()))

    @Test fun `each other segment picks its kind`() {
        assertEquals(listOf("stamppot", "soep", "aardbei-salade"), slugs(RecipeFilter(RecipeSegment.DISHES)))
        assertEquals(listOf("jam"), slugs(RecipeFilter(RecipeSegment.PRESERVES)))
        assertEquals(listOf("kool-bewaren"), slugs(RecipeFilter(RecipeSegment.STORAGE)))
    }

    @Test fun `chips combine with AND and null minutes is never quick`() {
        assertEquals(listOf("soep", "aardbei-salade"), slugs(RecipeFilter(RecipeSegment.DISHES, vegetarian = true)))
        assertEquals(listOf("soep"), slugs(RecipeFilter(RecipeSegment.DISHES, vegetarian = true, quick = true, course = "soup")))
        assertTrue(RecipeFilter(RecipeSegment.DISHES, quick = true).apply(listOf(r("x", "dish", minutes = null)), 12).isEmpty())
    }

    @Test fun `course is ignored where course chips are hidden`() {
        assertFalse(RecipeFilter(RecipeSegment.PRESERVES).showsCourses)
        assertEquals(listOf("jam"), slugs(RecipeFilter(RecipeSegment.PRESERVES, course = "soup")))
    }

    @Test fun `title falls back to nl then slug`() {
        val x = r("s", "dish").copy(title = mapOf("nl" to "Soep", "en" to "Soup"))
        assertEquals("Soup", x.title("en"))
        assertEquals("Soep", x.title("de"))
    }

    @Test fun `a drag position maps to a segment clamped at both ends`() {
        assertEquals(0, SegmentMath.index(-5f, 400f, 4))
        assertEquals(1, SegmentMath.index(150f, 400f, 4))
        assertEquals(3, SegmentMath.index(399f, 400f, 4))
        assertEquals(3, SegmentMath.index(900f, 400f, 4))
    }
}
```

- [ ] **Step 6: Run Android tests, expect compile failure** ("Unresolved reference: Recipe").

- [ ] **Step 7: Implement**

```kotlin
// android/app/src/main/java/app/farmsy/android/core/Recipes.kt
package app.farmsy.android.core

import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One published recipe (web migration 091), list columns only. */
@Serializable
data class Recipe(
    val id: String,
    val slug: String,
    val kind: String,            // dish | preserve | storage
    val course: String? = null,
    val vegetarian: Boolean = false,
    val months: List<Int>,
    @SerialName("is_free") val isFree: Boolean = false,
    val title: Map<String, String>,
    val minutes: Int? = null,
    @SerialName("image_path") val imagePath: String? = null,
) {
    fun title(lang: String): String = title[lang] ?: title["nl"] ?: slug
}

enum class RecipeSegment { IN_SEASON, DISHES, PRESERVES, STORAGE }

data class RecipeFilter(
    val segment: RecipeSegment = RecipeSegment.IN_SEASON,
    val vegetarian: Boolean = false,
    val quick: Boolean = false,
    val course: String? = null,
) {
    val showsCourses get() = segment == RecipeSegment.IN_SEASON || segment == RecipeSegment.DISHES

    fun apply(all: List<Recipe>, month: Int): List<Recipe> = all.filter { r ->
        val kindOk = when (segment) {
            RecipeSegment.IN_SEASON -> r.kind == "dish" && month in r.months
            RecipeSegment.DISHES -> r.kind == "dish"
            RecipeSegment.PRESERVES -> r.kind == "preserve"
            RecipeSegment.STORAGE -> r.kind == "storage"
        }
        kindOk &&
            (!vegetarian || r.vegetarian) &&
            (!quick || (r.minutes ?: Int.MAX_VALUE) < 30) &&
            (!showsCourses || course == null || r.course == course)
    }

    companion object {
        val COURSES = listOf("soup", "main", "salad_side", "breakfast_lunch", "sweet", "leftover")
    }
}

object SegmentMath {
    fun index(x: Float, width: Float, count: Int): Int {
        if (width <= 0f || count <= 0) return 0
        return (x / (width / count)).toInt().coerceIn(0, count - 1)
    }
}

/** Published recipes, read once per launch. ponytail: one query for all rows; page past a few thousand. */
object RecipesStore {
    private val _all = MutableStateFlow<List<Recipe>?>(null)   // null = not loaded yet
    val all: StateFlow<List<Recipe>?> = _all

    suspend fun loadIfNeeded() {
        if (_all.value != null) return
        _all.value = runCatching {
            supabase.from("recipes")
                .select(Columns.list("id", "slug", "kind", "course", "vegetarian", "months", "is_free", "title", "minutes", "image_path")) {
                    order("slug", Order.ASCENDING)
                }
                .decodeList<Recipe>()
        }.getOrElse { emptyList() }
    }
}
```

- [ ] **Step 8: Run Android tests, expect PASS.**

- [ ] **Step 9: Commit**

```bash
git add Farmsy/Core/Recipes.swift FarmsyTests/RecipeFilterTests.swift android/app/src/main/java/app/farmsy/android/core/Recipes.kt android/app/src/test/java/app/farmsy/android/core/RecipeFilterTest.kt
git commit -m "Recipes: model, segment filter and store on both platforms"
```

---

### Task 2: Analytics events (iOS + Android)

**Files:**
- Modify: `Farmsy/Core/AnalyticsEvent.swift`, `FarmsyTests/AnalyticsEventTests.swift`
- Modify: `android/app/src/main/java/app/farmsy/android/core/AnalyticsEvent.kt`

**Interfaces:**
- Produces: `AnalyticsEvent.menuOpened` / `MENU_OPENED` (`"menu_opened"`), `AnalyticsValue.Trigger.recipe` / `RECIPE` (`"recipe"`), `AnalyticsValue.Trigger.menu` / `MENU` (`"menu"`), `AnalyticsValue.MenuSource { avatar, swipe }` / `MenuSource { AVATAR, SWIPE }` with property key `source` (reuse `AnalyticsProp.source` / `AnalyticsProp.SOURCE`).

- [ ] **Step 1: Add a failing assertion** to `AnalyticsEventTests` (new `@Test("glass menu and recipe events")`):

```swift
#expect(AnalyticsEvent.menuOpened.rawValue == "menu_opened")
#expect(AnalyticsValue.Trigger.recipe.rawValue == "recipe")
#expect(AnalyticsValue.Trigger.menu.rawValue == "menu")
#expect(AnalyticsValue.MenuSource.swipe.rawValue == "swipe")
```

- [ ] **Step 2: Run iOS tests, expect compile failure.**
- [ ] **Step 3:** Add `case menuOpened = "menu_opened"` as the last `AnalyticsEvent` case; add `case recipe = "recipe"` and `case menu = "menu"` at the end of `Trigger`; add `enum MenuSource: String { case avatar, swipe }` inside `AnalyticsValue`. Mirror in Kotlin in the same positions: `MENU_OPENED("menu_opened")`, `RECIPE("recipe")`, `MENU("menu")`, `enum class MenuSource(val key: String) { AVATAR("avatar"), SWIPE("swipe") }`.
- [ ] **Step 4:** Run iOS tests (PASS) and `bash scripts/analytics-parity.sh` (no diff).
- [ ] **Step 5: Commit** `git commit -am "Analytics: menu_opened, recipe and menu triggers"`

---

### Task 3: Glass primitives and stretchy segmented control (iOS)

**Files:**
- Create: `Farmsy/App/Glass.swift`

**Interfaces:**
- Consumes: `SegmentMath.index` (Task 1).
- Produces: `extension View { func glassSurface<S: Shape>(_ shape: S) -> some View }`, `struct StretchySegmentedControl<T: Hashable>: View { init(_ options: [T], selection: Binding<T>, title: @escaping (T) -> String) }`.

- [ ] **Step 1: Implement**

```swift
// Farmsy/App/Glass.swift
import SwiftUI

// Glass for the menu, the tab pill and the recipe filter. iOS 26 draws real
// Liquid Glass; older systems a material; Reduce Transparency a solid surface.

private struct GlassSurface<S: Shape>: ViewModifier {
    let shape: S
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        if reduceTransparency {
            content.background(Color.surface, in: shape)
        } else if #available(iOS 26, *) {
            content.glassEffect(.regular, in: shape)
        } else {
            content
                .background(.ultraThinMaterial, in: shape)
                .background(Color.cream.opacity(0.6), in: shape)
                .overlay(shape.stroke(Color.white.opacity(0.5), lineWidth: 1))
        }
    }
}

extension View {
    func glassSurface<S: Shape>(_ shape: S) -> some View { modifier(GlassSurface(shape: shape)) }
}

/// Segments with a highlight that stretches toward the new segment, then
/// snaps: the leading and trailing edges animate on different springs, so for
/// a moment the highlight covers both segments.
struct StretchySegmentedControl<T: Hashable>: View {
    let options: [T]
    @Binding var selection: T
    let title: (T) -> String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var lead: CGFloat = 0    // highlight's leading edge, in segments
    @State private var trail: CGFloat = 1   // trailing edge, in segments

    init(_ options: [T], selection: Binding<T>, title: @escaping (T) -> String) {
        self.options = options
        self._selection = selection
        self.title = title
    }

    private var index: Int { options.firstIndex(of: selection) ?? 0 }

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width / CGFloat(options.count)
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Color.ink)
                    .frame(width: max(w, (trail - lead) * w) - 8, height: geo.size.height - 8)
                    .offset(x: lead * w + 4)
                HStack(spacing: 0) {
                    ForEach(options, id: \.self) { o in
                        Text(title(o))
                            .font(.ui(14, .semibold))
                            .foregroundStyle(o == selection ? Color.white : Color.inkMuted)
                            .lineLimit(1).minimumScaleFactor(0.8)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .contentShape(Rectangle())
                            .onTapGesture { select(o) }
                            .accessibilityAddTraits(o == selection ? [.isButton, .isSelected] : .isButton)
                    }
                }
            }
            .gesture(DragGesture(minimumDistance: 8).onChanged { g in
                select(options[SegmentMath.index(atX: g.location.x, width: geo.size.width, count: options.count)])
            })
        }
        .frame(height: 44)
        .glassSurface(Capsule())
        .onAppear { lead = CGFloat(index); trail = CGFloat(index + 1) }
    }

    private func select(_ o: T) {
        guard o != selection else { return }
        Haptics.tap()
        let to = CGFloat(options.firstIndex(of: o) ?? 0)
        selection = o
        if reduceMotion {
            withAnimation(.easeInOut(duration: 0.2)) { lead = to; trail = to + 1 }
            return
        }
        let movingRight = to > lead
        // The edge on the side we move toward leads; the far edge follows and overshoots slightly.
        withAnimation(.spring(response: 0.22, dampingFraction: 0.9)) {
            if movingRight { trail = to + 1 } else { lead = to }
        }
        withAnimation(.spring(response: 0.45, dampingFraction: 0.68).delay(0.08)) {
            if movingRight { lead = to } else { trail = to + 1 }
        }
    }
}
```

- [ ] **Step 2: Build** (`xcodebuild build -quiet -project Farmsy.xcodeproj -scheme Farmsy -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO`), expect success. If `Font.ui(_:_:)` has a different signature, match the one in `Theme.swift`.
- [ ] **Step 3: Commit** `git add Farmsy/App/Glass.swift && git commit -m "Glass surface and stretchy segmented control"`

---

### Task 4: Recipes tab replaces Community (iOS)

**Files:**
- Create: `Farmsy/Features/Recipes/RecipesScreen.swift`
- Create: `Farmsy/Assets.xcassets/Tabs/tab-recipes.imageset/{Contents.json,tab-recipes.svg}`, `Farmsy/Assets.xcassets/Tabs/tab-recipes-fill.imageset/{Contents.json,tab-recipes-fill.svg}`
- Modify: `Farmsy/Features/Main/AppShell.swift` (enum `AppTab`, `TabView`)
- Modify: `Farmsy/Localizable.xcstrings` (new strings)

**Interfaces:**
- Consumes: `RecipesStore.shared`, `RecipeFilter`, `RecipeSegment`, `StretchySegmentedControl`, `glassSurface`, `AnalyticsValue.Trigger.recipe`, `shell.openPlus`, `session.hasFullAccess`.
- Produces: `struct RecipesScreen: View`, `AppTab.recipes`. `CommunityScreen` is no longer a tab (Task 6 adds it to the menu).

- [ ] **Step 1: Glyphs.** `tab-recipes.svg`:

```svg
<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#000" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 11.5h18c0 4.1-3.4 7.5-7.5 7.5h-3C6.4 19 3 15.6 3 11.5z"/><path d="M9 21h6"/><path d="M14 11.5l4.5-7.5"/><path d="M8 8.5c0-1 .8-1.5.8-2.5S8 4.5 8 3.5"/></svg>
```

`tab-recipes-fill.svg`: same, with `fill="#000"` on the first path only. `Contents.json` for each: copy `tab-community.imageset/Contents.json` and change the filename. Delete nothing yet (Community glyphs stay until Task 6 confirms no other use: `grep -rn "tab-community" Farmsy`).

- [ ] **Step 2: Screen**

```swift
// Farmsy/Features/Recipes/RecipesScreen.swift
import SwiftUI

/// The Recipes tab: a stretchy segment filter, chips, and a two-column grid.
/// Free recipes open for everyone; the rest are Plus (pivot 14 Dec 2026).
struct RecipesScreen: View {
    @Environment(SessionStore.self) private var session
    @Environment(\.shell) private var shell
    @State private var store = RecipesStore.shared
    @State private var filter = RecipeFilter()

    private let month = Calendar.current.component(.month, from: .now)
    private let lang = Locale.current.language.languageCode?.identifier ?? "nl"
    private var shown: [Recipe] { filter.apply(store.all, month: month) }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: Space.s4) {
                ScreenHeader(String(localized: "Recipes"))
                StretchySegmentedControl(RecipeSegment.allCases, selection: $filter.segment) { $0.title }
                chips
                if store.loaded && shown.isEmpty {
                    EmptyState(icon: "fork.knife", title: String(localized: "No recipes here yet"),
                               message: String(localized: "Try another filter."))
                } else {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: Space.s3), GridItem(.flexible())], spacing: Space.s3) {
                        ForEach(shown) { card($0) }
                    }
                }
            }
            .padding(.horizontal, Space.s4)
            .padding(.bottom, TabBarInset.content)
        }
        .background(Color.cream.ignoresSafeArea())
        .task { await store.loadIfNeeded() }
    }

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.s2) {
                Chip(String(localized: "Vegetarian"), selected: filter.vegetarian) { filter.vegetarian.toggle() }
                Chip(String(localized: "Under 30 min"), selected: filter.quick) { filter.quick.toggle() }
                if filter.showsCourses {
                    ForEach(RecipeFilter.courses, id: \.self) { c in
                        Chip(courseTitle(c), selected: filter.course == c) {
                            filter.course = filter.course == c ? nil : c
                        }
                    }
                }
            }
        }
    }

    private func card(_ r: Recipe) -> some View {
        let locked = !r.isFree && !session.hasFullAccess
        return Button {
            Haptics.tap()
            if locked { shell.openPlus(.recipe) }
            // Unlocked: opens the recipe detail (separate spec); nothing yet.
        } label: {
            VStack(alignment: .leading, spacing: Space.s2) {
                ZStack(alignment: .topTrailing) {
                    RoundedRectangle(cornerRadius: Radius.tile).fill(Color.creamFill)
                        .overlay(Image(systemName: "fork.knife").font(.system(size: 28)).foregroundStyle(Color.inkFaint))
                        .aspectRatio(1, contentMode: .fit)
                    if locked {
                        Image(systemName: "lock.fill").font(.system(size: 12, weight: .bold))
                            .padding(6).glassSurface(Circle()).padding(Space.s2)
                    }
                }
                Text(r.title(lang: lang)).role(.subheading).lineLimit(2).multilineTextAlignment(.leading)
                HStack(spacing: Space.s2) {
                    if let m = r.minutes { Text("\(m) min") }
                    if r.vegetarian { Image(systemName: "leaf") }
                }
                .role(.caption, .inkMuted)
            }
        }
        .buttonStyle(.plain)
    }

    private func courseTitle(_ c: String) -> String {
        switch c {
        case "soup": String(localized: "Soup")
        case "main": String(localized: "Main")
        case "salad_side": String(localized: "Salad & side")
        case "breakfast_lunch": String(localized: "Breakfast & lunch")
        case "sweet": String(localized: "Sweet")
        default: String(localized: "Leftovers")
        }
    }
}
```

Before building, check the real signatures of `Chip`, `EmptyState` and `.role(...)` in `Farmsy/App/UI.swift` / `Theme.swift` (`grep -n "struct Chip\|struct EmptyState\|func role" Farmsy/App/*.swift`) and adapt the call sites to them; do not change the primitives. Recipe photos: `image_path` is empty for most drafts, so the card draws the placeholder tile; wire `AsyncImage` when the storage path format is known (ponytail note in the code).

- [ ] **Step 3: Shell.** In `AppShell.swift`: rename `case community` to `case recipes` in `AppTab`, title `String(localized: "Recipes")`, update the doc comment (Home · Shopping · Map · Discover · Recipes), and replace `CommunityScreen().tag(AppTab.community)` with `RecipesScreen().tag(AppTab.recipes)`. Run `grep -rn "\.community" Farmsy` and fix any other reference (Task 6 gives Community its new entry point; until then a `showTab(.community)` call site becomes `openProfile()`).
- [ ] **Step 4: Strings.** Add every new `String(localized:)` key to `Localizable.xcstrings` with `nl` translations: In season = Nu in seizoen, Dishes = Gerechten, Preserving = Inmaken, Storing = Bewaren, Recipes = Recepten, Vegetarian = Vegetarisch, Under 30 min = Onder 30 min, Soup = Soep, Main = Hoofdgerecht, Salad & side = Salade & bijgerecht, Breakfast & lunch = Ontbijt & lunch, Sweet = Zoet, Leftovers = Restjes, No recipes here yet = Hier nog geen recepten, Try another filter. = Probeer een ander filter.
- [ ] **Step 5: Build and run tests** (iOS test command). Expect PASS.
- [ ] **Step 6: Look at it.** Run the app in the simulator, open Recipes, tap each segment and drag across the control; with 091 not applied the list is empty and the empty state shows. Screenshot for the PR.
- [ ] **Step 7: Commit** `git add -A Farmsy && git commit -m "Recipes tab with stretchy filter replaces Community"`

---

### Task 5: Glass tab bar with lens (iOS)

**Files:**
- Modify: `Farmsy/App/UI.swift` (`FloatingTabBar`)

**Interfaces:**
- Consumes: `glassSurface`, `SegmentMath.index`, `AppTab.allCases`.
- Produces: same `FloatingTabBar(selected:)` API; no caller changes.

- [ ] **Step 1: Implement** — replace the body of `FloatingTabBar`:

```swift
struct FloatingTabBar: View {
    @Binding var selected: AppTab
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Tab under the finger while it is down; nil when nothing is pressed.
    @State private var hover: AppTab?

    private let tabs = AppTab.allCases
    private let slot = CGSize(width: 56, height: 44)

    var body: some View {
        let lensAt = hover ?? selected
        HStack(spacing: 0) {
            ForEach(tabs) { tab in
                let on = tab == selected
                Image(on ? tab.filledIcon : tab.icon)
                    .renderingMode(.template).resizable().scaledToFit()
                    .frame(width: 26, height: 26)
                    .foregroundStyle(on || tab == hover ? Color.ink : Color.inkMuted)
                    .scaleEffect(tab == hover && !reduceMotion ? 1.2 : 1)
                    .frame(width: slot.width, height: slot.height)
                    .accessibilityElement()
                    .accessibilityLabel(tab.title)
                    .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { choose(tab) }
            }
        }
        .background(alignment: .leading) {
            // The lens: one tab wide, a bit taller than the slot. It grows while pressed.
            Capsule()
                .fill(Color.white.opacity(0.7))
                .frame(width: slot.width, height: slot.height + (hover == nil ? 0 : 8))
                .glassSurface(Capsule())
                .scaleEffect(hover == nil || reduceMotion ? 1 : 1.08)
                .offset(x: CGFloat(tabs.firstIndex(of: lensAt) ?? 0) * slot.width)
                .shadow(color: Color.ink.opacity(hover == nil ? 0 : 0.12), radius: 8, y: 4)
        }
        .contentShape(Capsule())
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged { g in
                let t = tabs[SegmentMath.index(atX: g.location.x, width: slot.width * CGFloat(tabs.count), count: tabs.count)]
                if t != hover {
                    if hover != nil { Haptics.tap() }
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.75)) { hover = t }
                }
            }
            .onEnded { _ in
                if let t = hover { choose(t) }
                withAnimation(.spring(response: 0.4, dampingFraction: 0.7)) { hover = nil }
            })
        .padding(.horizontal, Space.s3)
        .frame(height: TabBarInset.height)
        .glassSurface(Capsule())
        .shadow(color: Color.ink.opacity(0.10), radius: 12, y: 8)
    }

    private func choose(_ tab: AppTab) {
        if tab != selected { Haptics.tap() }
        withAnimation(.spring(response: 0.4, dampingFraction: 0.8)) { selected = tab }
    }
}
```

Note: the "bulge" (lens merging with the pill) on iOS 26 comes from wrapping the pill and lens in a `GlassEffectContainer`. Add it only if the device check in Step 3 shows the plain version does not read as glass; then wrap the `HStack` in `GlassEffectContainer(spacing: 0) { ... }` behind `#available(iOS 26, *)`.

- [ ] **Step 2: Build + tests** (iOS test command). Expect PASS.
- [ ] **Step 3: Look at it** in the simulator on iOS 26 and on an iOS 17/18 runtime if installed: tap each tab, press and drag across the pill, check VoiceOver reads five tabs and activates them. Switch on Reduce Motion and Reduce Transparency in the simulator's Accessibility settings and check both.
- [ ] **Step 4: Commit** `git commit -am "Tab bar: glass pill with a lens that follows the thumb"`

---

### Task 6: Glass menu drawer replaces the Profile sheet (iOS)

**Files:**
- Create: `Farmsy/Features/Main/GlassMenu.swift`
- Modify: `Farmsy/Features/Profile/ProfileScreen.swift` (`inDrawer` mode)
- Modify: `Farmsy/Features/Main/AppShell.swift`

**Interfaces:**
- Consumes: `glassSurface`, `AnalyticsEvent.menuOpened`, `AnalyticsValue.MenuSource`, `ProfileScreen`, `CommunityScreen`.
- Produces: `struct GlassMenu<Content: View>: View { init(isOpen: Binding<Bool>, @ViewBuilder content: () -> Content) }` (overlay; content behind is passed separately, see step 2), `ShellActions.openProfile` keeps its name and now opens the drawer.

- [ ] **Step 1: ProfileScreen drawer mode.** Add `var inDrawer = false` and `var onClose: () -> Void = {}` stored properties (so `ProfileScreen()` still compiles). In `body`:
  - replace the `ScreenHeader("Profile")` with, when `inDrawer`, a greeting `Text(greeting).role(.heading)` + close `IconButton("xmark", …) { onClose() }`; keep the old header otherwise;
  - every `dismiss()` call becomes `inDrawer ? onClose() : dismiss()`;
  - `.background(Color.cream...)` only when `!inDrawer` (the drawer draws glass);
  - in the `RowGroup(title: "Community")` add first: `Row(icon: "person.2", title: String(localized: "Community")) { showCommunity = true }` with `@State private var showCommunity = false` and `.sheet(isPresented: $showCommunity) { CommunityScreen().presentationDetents([.large]).presentationDragIndicator(.visible).presentationCornerRadius(Radius.sheet) }`.

```swift
private var greeting: String {
    let first = session.displayName.split(separator: " ").first.map(String.init)
    let hour = Calendar.current.component(.hour, from: .now)
    let hello = hour < 12 ? String(localized: "Good morning")
        : hour < 18 ? String(localized: "Good afternoon") : String(localized: "Good evening")
    guard session.isAuthenticated, let first else { return String(localized: "Welcome to Farmsy") }
    return "\(hello), \(first)"
}
```

  Check `CommunityScreen` works inside a sheet (it was a tab root: if it reads `TabBarInset.content` for bottom padding, that only adds space, which is fine).

- [ ] **Step 2: Drawer**

```swift
// Farmsy/Features/Main/GlassMenu.swift
import SwiftUI

/// The menu: a frosted panel that slides in from the left over the current
/// tab. Holds the profile (identity, membership, settings, Community).
struct GlassMenu: View {
    @Binding var isOpen: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drag: CGFloat = 0

    var body: some View {
        GeometryReader { geo in
            let width = min(geo.size.width * 0.84, 360)
            ZStack(alignment: .leading) {
                Color.ink.opacity(isOpen ? 0.2 : 0)
                    .ignoresSafeArea()
                    .onTapGesture { close() }
                    .allowsHitTesting(isOpen)
                    .accessibilityHidden(true)
                if isOpen {
                    ProfileScreen(inDrawer: true, onClose: close)
                        .frame(width: width)
                        .frame(maxHeight: .infinity)
                        .glassSurface(UnevenRoundedRectangle(bottomTrailingRadius: Radius.sheet, topTrailingRadius: Radius.sheet))
                        .ignoresSafeArea(edges: .vertical)
                        .offset(x: min(0, drag))
                        .gesture(DragGesture()
                            .onChanged { drag = $0.translation.width }
                            .onEnded { g in
                                if g.translation.width < -width / 3 || g.predictedEndTranslation.width < -width / 2 { close() }
                                withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { drag = 0 }
                            })
                        .transition(reduceMotion ? .opacity : .move(edge: .leading))
                        .accessibilityAddTraits(.isModal)
                }
            }
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(response: 0.4, dampingFraction: 0.85), value: isOpen)
    }

    private func close() { isOpen = false }
}
```

- [ ] **Step 3: Shell.** In `AppShell`:
  - `openProfile: { showProfile = true; Observability.capture(.menuOpened, [AnalyticsProp.source: AnalyticsValue.MenuSource.avatar.rawValue]) }`;
  - in the root `ZStack`, after `FloatingTabBar`, add `GlassMenu(isOpen: $showProfile)`; give the `TabView` + tab bar group `.scaleEffect(showProfile && !reduceMotion ? 0.94 : 1)` (add `@Environment(\.accessibilityReduceMotion) private var reduceMotion`);
  - edge swipe on Home: on the `HomeScreen()` tab item add `.simultaneousGesture(DragGesture(minimumDistance: 20).onEnded { g in if g.startLocation.x < 24, g.translation.width > 60 { showProfile = true; Observability.capture(.menuOpened, [AnalyticsProp.source: AnalyticsValue.MenuSource.swipe.rawValue]) } })`;
  - delete the `.sheet(isPresented: $showProfile) { ProfileScreen() ... }` block and the `showPlusInProfile` / `showAuthInProfile` bindings;
  - `showPlusAtRoot` / `showAuthAtRoot`: drop `!showProfile` from both getters (the drawer is not a sheet, so the root presents above it);
  - Plus and Auth opened from the drawer present as root sheets over the open drawer; that is intended (closing them returns to the drawer).
- [ ] **Step 4: Strings** (`nl`): Good morning = Goedemorgen, Good afternoon = Goedemiddag, Good evening = Goedenavond, Welcome to Farmsy = Welkom bij Farmsy, Community = Community.
- [ ] **Step 5: Build + tests.** Expect PASS. `grep -rn "showPlusInProfile\|showAuthInProfile" Farmsy` returns nothing.
- [ ] **Step 6: Look at it** in the simulator: open from the avatar and by edge swipe on Home, close by tap outside, by drag and by the close button; from the drawer open Plus, sign-in, Language, Community, delete-account info; check text contrast with the Map tab behind the drawer; VoiceOver focus stays inside the drawer.
- [ ] **Step 7: Commit** `git add -A Farmsy && git commit -m "Glass menu drawer replaces the Profile sheet; Community moves into it"`

---

### Task 7: Android — glass primitives, recipes tab, tab bar lens

**Files:**
- Create: `android/app/src/main/java/app/farmsy/android/ui/theme/Glass.kt`
- Create: `android/app/src/main/java/app/farmsy/android/features/recipes/RecipesScreen.kt`
- Create: `android/app/src/main/res/drawable/ic_tab_recipes.xml`, `ic_tab_recipes_fill.xml`
- Modify: `android/app/src/main/java/app/farmsy/android/features/main/MainScreen.kt`
- Modify: `android/app/src/main/res/values*/strings.xml`

**Interfaces:**
- Consumes: `RecipesStore`, `RecipeFilter`, `RecipeSegment`, `SegmentMath` (Task 1), `AnalyticsValue.Trigger.RECIPE` (Task 2), `LocalShell.current.openPlus`, `LocalSession`.
- Produces: `fun Modifier.glassSurface(shape: Shape): Modifier`, `@Composable fun <T> StretchySegmentedControl(options: List<T>, selected: T, onSelect: (T) -> Unit, title: @Composable (T) -> String)`, `@Composable fun RecipesScreen()`, `AppTab.RECIPES`.

- [ ] **Step 1: Glass.kt**

```kotlin
package app.farmsy.android.ui.theme

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farmsy.android.core.SegmentMath

/**
 * Frosted surface. Compose cannot blur what is behind a view, so API 31+ gets a
 * translucent cream with a light rim (reads as glass over the cream canvas and
 * the map) and older devices a near-solid cream. ponytail: real backdrop blur
 * needs a library (Haze); add it if the device check shows this reads flat.
 */
fun Modifier.glassSurface(shape: Shape): Modifier {
    val fill = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) FarmsyColors.cream.copy(alpha = 0.78f)
               else FarmsyColors.cream.copy(alpha = 0.92f)
    return this.clip(shape).background(fill, shape).border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f), shape)
}

/** Segments with a highlight whose edges move on different springs: it stretches, then snaps. */
@Composable
fun <T> StretchySegmentedControl(options: List<T>, selected: T, onSelect: (T) -> Unit, title: @Composable (T) -> String) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    var movingRight by remember { mutableStateOf(true) }
    var last by remember { mutableIntStateOf(index) }
    if (index != last) { movingRight = index > last; last = index }
    val fast = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
    val slow = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)
    val lead by animateFloatAsState(index.toFloat(), if (movingRight) slow else fast, label = "lead")
    val trail by animateFloatAsState(index + 1f, if (movingRight) fast else slow, label = "trail")
    val tap = rememberTapHaptic()

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(44.dp).glassSurface(CircleShape)
            .pointerInput(options) {
                detectHorizontalDragGestures { change, _ ->
                    val o = options[SegmentMath.index(change.position.x, size.width.toFloat(), options.size)]
                    if (o != selected) { tap(); onSelect(o) }
                }
            },
    ) {
        val seg = maxWidth / options.size
        Box(
            Modifier.offset(x = seg * lead + 4.dp).padding(vertical = 4.dp)
                .width(seg * (trail - lead) - 8.dp).fillMaxHeight()
                .background(FarmsyColors.ink, CircleShape),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { o ->
                val on = o == selected
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .semantics { role = Role.Tab; this.selected = on; onClick { onSelect(o); true } }
                        .then(Modifier.clickableNoRipple { if (!on) { tap(); onSelect(o) } }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title(o), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                         color = if (on) androidx.compose.ui.graphics.Color.White else FarmsyColors.inkMuted)
                }
            }
        }
    }
}
```

Before compiling: check `rememberTapHaptic` and a no-ripple clickable helper exist (`grep -rn "fun rememberTapHaptic\|clickableNoRipple\|indication = null" android/app/src/main/java | head`); if there is no `clickableNoRipple`, use `.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { … }` as `FloatingTabBar` does. Reduce Motion: if `Settings.Global.ANIMATOR_DURATION_SCALE == 0`, Compose already skips spring animations; nothing extra.

- [ ] **Step 2: Glyphs** — `ic_tab_recipes.xml` (`ic_tab_recipes_fill.xml` the same with `android:fillColor="#000"` on the first path):

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#00000000" android:strokeColor="#000" android:strokeWidth="1.8" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="M3,11.5h18c0,4.1 -3.4,7.5 -7.5,7.5h-3C6.4,19 3,15.6 3,11.5z" />
    <path android:fillColor="#00000000" android:strokeColor="#000" android:strokeWidth="1.8" android:strokeLineCap="round" android:pathData="M9,21h6" />
    <path android:fillColor="#00000000" android:strokeColor="#000" android:strokeWidth="1.8" android:strokeLineCap="round" android:pathData="M14,11.5l4.5,-7.5" />
    <path android:fillColor="#00000000" android:strokeColor="#000" android:strokeWidth="1.8" android:strokeLineCap="round"
        android:pathData="M8,8.5c0,-1 0.8,-1.5 0.8,-2.5S8,4.5 8,3.5" />
</vector>
```

- [ ] **Step 3: RecipesScreen.kt** — same layout as iOS Task 4 Step 2: `LaunchedEffect(Unit) { RecipesStore.loadIfNeeded() }`, `val all by RecipesStore.all.collectAsState()`, `var filter by remember { mutableStateOf(RecipeFilter()) }`, header `ScreenHeader(stringResource(R.string.recipes))`, `StretchySegmentedControl(RecipeSegment.entries, filter.segment, { filter = filter.copy(segment = it) }) { segmentTitle(it) }`, a `LazyRow` of `Chip`s (vegetarian, under 30, courses when `filter.showsCourses`), then `LazyVerticalGrid(GridCells.Fixed(2))` of cards: placeholder tile (`FarmsyColors.creamFill`, `Icons.Outlined.Restaurant`), lock badge with `glassSurface(CircleShape)` when `!r.isFree && !hasFullAccess`, tap on a locked card calls `shell.openPlus(AnalyticsValue.Trigger.RECIPE)`. Empty state when `all != null && shown.isEmpty()`. Bottom padding `TabBarInset.content`. Use the existing `Chip`, `ScreenHeader`, `EmptyState` composables from `ui/theme/Components.kt` with their real signatures (`grep -n "fun Chip\|fun ScreenHeader\|fun EmptyState" android/app/src/main/java/app/farmsy/android/ui/theme/Components.kt`). Language: `Locale.getDefault().language`.

- [ ] **Step 4: Strings** — add the same keys as iOS Task 4 Step 4 to `values/strings.xml` (English) and `values-nl/strings.xml` (Dutch); other locale folders get the English text (`ls android/app/src/main/res | grep values-`).

- [ ] **Step 5: MainScreen.** `COMMUNITY(...)` becomes `RECIPES(R.string.recipes, R.drawable.ic_tab_recipes, R.drawable.ic_tab_recipes_fill)`; in the pager `AppTab.RECIPES -> RecipesScreen()`. `FloatingTabBar`: replace `.background(FarmsyColors.surface, CircleShape).border(...)` with `.glassSurface(CircleShape)`, and add the lens:

```kotlin
var hover by remember { mutableStateOf<AppTab?>(null) }
val lensIndex by animateFloatAsState((hover ?: selected).ordinal.toFloat(), spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "lens")
val lensScale by animateFloatAsState(if (hover != null) 1.08f else 1f, label = "lensScale")
// inside the Row's parent Box, drawn before the icons:
Box(Modifier.offset(x = Space.s3 + 56.dp * lensIndex).size(56.dp, 44.dp).graphicsLayer { scaleX = lensScale; scaleY = lensScale }
    .background(Color.White.copy(alpha = 0.7f), CircleShape))
// on the Row: replace per-icon clickable with one gesture
.pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        fun at(x: Float) = AppTab.entries[SegmentMath.index(x - Space.s3.toPx(), 56.dp.toPx() * AppTab.entries.size, AppTab.entries.size)]
        hover = at(down.position.x)
        drag(down.id) { c -> val t = at(c.position.x); if (t != hover) { tap(); hover = t } }
        hover?.let { if (it != selected) tap(); onSelect(it) }
        hover = null
    }
}
```

  Icons under `hover` get `Modifier.graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }` and `FarmsyColors.ink`. Keep the per-icon `semantics { contentDescription; selected; onClick { onSelect(tab); true } }` so TalkBack still works.

- [ ] **Step 6: Build + tests**: `./gradlew assembleDebug testDebugUnitTest` (Android command from Setup). Expect BUILD SUCCESSFUL. `grep -rn "COMMUNITY" android/app/src/main/java` only shows analytics/other non-tab uses.
- [ ] **Step 7: Commit** `git add -A android && git commit -m "Android: recipes tab with stretchy filter, glass tab bar with lens"`

---

### Task 8: Android — glass menu drawer replaces the Profile sheet

**Files:**
- Create: `android/app/src/main/java/app/farmsy/android/features/main/GlassMenu.kt`
- Modify: `android/app/src/main/java/app/farmsy/android/features/profile/ProfileScreen.kt`
- Modify: `android/app/src/main/java/app/farmsy/android/features/main/MainScreen.kt`

**Interfaces:**
- Consumes: `glassSurface` (Task 7), `AnalyticsEvent.MENU_OPENED`, `AnalyticsValue.MenuSource`, `ProfileScreen(onClose, onOpenPlus)`, `CommunityScreen()`.
- Produces: `@Composable fun GlassMenu(open: Boolean, onClose: () -> Unit, onOpenPlus: () -> Unit)`.

- [ ] **Step 1: ProfileScreen.** Add parameter `inDrawer: Boolean = false`. When `inDrawer`: header shows the greeting (same rules as iOS Task 6 Step 1: Goedemorgen/-middag/-avond + first name, or "Welkom bij Farmsy" signed out) and the close button; no cream background. Add a "Community" row first in the Community group that opens `CommunityScreen()` in a `ModalBottomSheet` (same pattern as the survey sheet at `ProfileScreen.kt:400`). Strings in `values` and `values-nl`.

- [ ] **Step 2: GlassMenu.kt**

```kotlin
package app.farmsy.android.features.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.farmsy.android.features.profile.ProfileScreen
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.glassSurface
import kotlin.math.roundToInt

/** The menu: a frosted panel from the left over the current tab, holding the profile. */
@Composable
fun GlassMenu(open: Boolean, onClose: () -> Unit, onOpenPlus: () -> Unit) {
    BackHandler(enabled = open, onBack = onClose)
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(FarmsyColors.ink.copy(alpha = 0.2f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    AnimatedVisibility(
        open,
        enter = slideInHorizontally(spring(dampingRatio = 0.85f)) { -it },
        exit = slideOutHorizontally(spring(dampingRatio = 0.85f)) { -it },
    ) {
        var drag by remember { mutableFloatStateOf(0f) }
        BoxWithConstraints {
            val width = minOf(maxWidth * 0.84f, 360.dp)
            Box(
                Modifier.width(width).fillMaxHeight()
                    .offset { IntOffset(drag.coerceAtMost(0f).roundToInt(), 0) }
                    .glassSurface(RoundedCornerShape(topEnd = Radius.sheet, bottomEnd = Radius.sheet))
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { if (drag < -size.width / 3f) onClose(); drag = 0f },
                        ) { _, dx -> drag += dx }
                    },
            ) {
                ProfileScreen(onClose = onClose, onOpenPlus = onOpenPlus, inDrawer = true)
            }
        }
    }
}
```

  Check `Radius.sheet` exists in `ui/theme` (`grep -n "sheet" android/app/src/main/java/app/farmsy/android/ui/theme/Theme.kt`) and use the real name.

- [ ] **Step 3: MainScreen.** `openProfile = { showProfile = true; Observability.capture(AnalyticsEvent.MENU_OPENED, mapOf(AnalyticsProp.SOURCE to AnalyticsValue.MenuSource.AVATAR.key)) }`. Replace the `if (showProfile) { ModalBottomSheet(...) { ProfileScreen(...) } }` block (around line 448) with `GlassMenu(open = showProfile, onClose = { showProfile = false }, onOpenPlus = { /* same body the old sheet's onOpenPlus had */ })`, placed last in the root `Box` so it draws over the pager and tab bar. Scale the pager + tab bar with `Modifier.graphicsLayer { val s = if (showProfile) 0.94f else 1f; scaleX = s; scaleY = s }` (animated with `animateFloatAsState`). Edge swipe: on the Home page wrap `HomeScreen()` in a `Box(Modifier.pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { start = it.x }) { _, dx -> total += dx; if (start < 24.dp.toPx() && total > 60.dp.toPx() && !showProfile) { showProfile = true; capture MENU_OPENED with SWIPE } } })` — leave it out if it fights Home's horizontal rails during the device check, and note that in the PR.
- [ ] **Step 4: Build + tests** (Android command). Expect BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `git add -A android && git commit -m "Android: glass menu drawer replaces the Profile sheet"`

---

### Task 9: Device check and PR

- [ ] **Step 1:** iOS 26 simulator + one iOS 17/18 runtime; Android emulator on API 34 and API 29. For each: open/close the menu (avatar, swipe, outside tap, drag, back on Android), open Plus/sign-in/Community/Language from the menu, press-drag across the tab bar, tap and drag the recipe filter, toggle chips, locked card opens Plus. Reduce Motion + Reduce Transparency on iOS; "Remove animations" on Android.
- [ ] **Step 2:** Screenshots of menu, tab bar mid-drag and recipe filter on both platforms into `docs/assets/` for the PR.
- [ ] **Step 3:** `bash scripts/analytics-parity.sh` and the full iOS + Android test commands pass.
- [ ] **Step 4:** Push the branch (`git push -u origin feat/glass-recipes`). `gh` is not authenticated on this Mac: open the PR in the browser from the push output link, with the screenshots and a note that the list is empty until web migration 091 is applied and recipes are published.
