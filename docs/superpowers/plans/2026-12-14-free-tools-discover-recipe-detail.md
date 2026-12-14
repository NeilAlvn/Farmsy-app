# Free tools, Discover shop window and recipe detail — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Farmsy Plus mean "recipes" in the app: every tool (routes, alerts, live availability) becomes free behind one switch, Discover becomes the shop window for recipes, and a recipe detail screen shows a locked recipe as photo + ingredients with the steps behind Plus.

**Architecture:** One compile-time switch per platform (`Access.toolsFree`) plus a derived `hasTools` replaces `hasFullAccess` at every tool gate; `hasFullAccess` stays only where membership itself matters (recipes, the purchase sheet, the membership card). `RecipesStore` learns which products each recipe uses (embedded `recipe_ingredients(product_id)`) so Discover can show hints and counts. The detail screen fetches intro, ingredients and body in one PostgREST query; RLS returns no body for a locked recipe.

**Tech Stack:** SwiftUI (iOS 17+), Swift Testing; Kotlin + Jetpack Compose (minSdk 26), JUnit4; supabase-swift / supabase-kt postgrest.

**Spec:** No separate spec. The decisions below were made by the user on 14 Dec 2026 in the session that built `docs/superpowers/plans/2026-12-14-glass-menu-tabbar-recipes.md`; that plan's spec (`docs/superpowers/specs/2026-12-14-glass-menu-tabbar-recipes-design.md`) still governs look and motion.

### Decisions (binding)
1. Plus = recipes only. Routes (any stop count), shopping-list matching, product alerts and live availability ("confirmed open today", "confirmed 18 min ago", minute-level freshness) are free.
2. The switch flips together with the website's free-tier switch, when recipes go live. Until then release builds keep today's gates.
3. Discover sub-tab chips: **Farms · Season · Discover**, Farms selected on open.
4. The season rail starts at the current month and runs twelve months forward (Dec, Jan, … Nov in December).
5. Discover (the sub-tab) is the recipe shop window: free recipe of the month, a rail of locked recipe tiles, "· N recipes" hints, a counter card. Grandmother's tips stay free.
6. A month in the season rail shows "Cook this season": up to three recipe cards (the free one first).
7. A locked recipe shows photo, title, minutes, serves and ingredients; intro, steps and tips are behind Plus. The free recipe of the month sits at the top of the Recipes tab.

## Global Constraints

- Tab order stays home, shopping, map, discover, recipes. Do not touch the glass tab bar, the menu drawer or `StretchySegmentedControl` beyond what a task names.
- `Access.toolsFree` is `true` in DEBUG builds and `false` in release builds, on both platforms, in exactly one place per platform. Every tool gate reads `hasTools` (iOS `session.hasTools`, Android `Access.hasTools(profile)`); nothing else reads `Access.toolsFree` except copy that differs between the two worlds.
- `hasFullAccess` is still used (and only) by: recipe locks, `ProUpsellSheet` purchase logic, the Profile membership card, `Observability.isMemberProvider`, `MainActivity` paid-refresh.
- Copy: every new user-facing string goes through `String(localized:)` (iOS, `Localizable.xcstrings` with `nl`) and `strings_extra.xml` in `values`, `values-nl`, `values-de`, `values-fr` (English text in de/fr). Before adding a string, search for an existing one with the same English text and reuse it. Never change an existing string's value.
- Recipe language: `title(lang:)` falls back to `nl`, then slug. Use the app's current language code (`Locale.current.language.languageCode?.identifier ?? "nl"` on iOS, `Locale.getDefault().language` on Android), same as `RecipesScreen`.
- Recipe image URL: `image_path` is either a full `http…` URL or `<bucket>/<path>` in public storage → `\(Backend.supabaseURL)/storage/v1/object/public/\(path)`. No image → the existing placeholder tile.
- Locked = `!recipe.isFree && !hasFullAccess`. Locked cards show a small glass lock badge (existing `glassSurface` on iOS / `Modifier.glassSurface` on Android).
- Reduce Motion: no new animations beyond default sheet presentation. Reduce Transparency: `glassSurface` already handles it.
- Analytics: one new event `recipe_viewed` with props `recipe` (slug) and `locked` ("true"/"false"), identical on both platforms; `scripts/analytics-parity.sh` must pass.
- Commit by explicit paths. Build + tests per task: iOS `xcodebuild test -project Farmsy.xcodeproj -scheme Farmsy -destination 'platform=iOS Simulator,name=iPhone 17 Pro'`; Android `cd android && ./gradlew assembleDebug testDebugUnitTest` (JDK 17).

---

## File map

iOS
- Create `Farmsy/Core/Access.swift` — the switch.
- Modify `Farmsy/Core/SessionStore.swift` — `hasTools`.
- Modify `Farmsy/Core/Recipes.swift` — `productIds`, `imageURL`, store helpers, `RecipeDetail` + `RecipesStore.detail(for:)`.
- Create `Farmsy/Features/Recipes/RecipeCard.swift` — the one card used by Recipes, Discover and MonthSheet.
- Create `Farmsy/Features/Recipes/RecipeDetailView.swift`.
- Modify gates: `Features/Home/HomeScreen.swift`, `Features/Shopping/ShoppingScreen.swift`, `Features/Map/MapScreen.swift`, `Features/Trips/TripsView.swift`, `Features/Trips/ShoppingListSheet.swift`, `Features/Detail/FarmStatusSection.swift`, `Features/Community/CommunityScreen.swift`, `Features/Submit/AddFarmView.swift`, `Features/Profile/ProfileScreen.swift`, `Features/Map/ProUpsellSheet.swift`.
- Modify `Features/Discover/DiscoverScreen.swift`, `Features/Discover/SeasonRail.swift`, `Features/Recipes/RecipesScreen.swift`.
- Modify `Core/AnalyticsEvent.swift`; tests in `FarmsyTests/RecipeFilterTests.swift`, `FarmsyTests/AccessTests.swift` (new).

Android (`android/app/src/main/java/app/farmsy/android/`)
- Create `core/Access.kt`; modify `core/Recipes.kt`, `core/AnalyticsEvent.kt`.
- Create `features/recipes/RecipeCard.kt`, `features/recipes/RecipeDetailSheet.kt`.
- Modify gates: `features/home/HomeScreen.kt`, `features/shopping/ShoppingScreen.kt`, `features/map/MapScreen.kt`, `features/trips/TripsScreen.kt`, `features/trips/ShoppingListSheet.kt`, `features/detail/FarmStatusSection.kt`, `features/community/CommunityScreen.kt`, the add-farm screen (grep `members` note), `features/profile/ProfileScreen.kt`, `features/map/ProUpsellSheet.kt`.
- Modify `features/discover/DiscoverScreen.kt`, `features/discover/SeasonRail.kt`, `features/recipes/RecipesScreen.kt`.
- Tests in `android/app/src/test/java/app/farmsy/android/RecipeFilterTest.kt`, `AccessTest.kt` (new).

---

### Task 1: iOS — access switch and recipe data

**Files:**
- Create: `Farmsy/Core/Access.swift`
- Modify: `Farmsy/Core/SessionStore.swift` (next to `hasFullAccess`, ~line 80)
- Modify: `Farmsy/Core/Recipes.swift`
- Modify: `Farmsy/Core/AnalyticsEvent.swift`
- Test: `FarmsyTests/AccessTests.swift` (new), `FarmsyTests/RecipeFilterTests.swift`

**Interfaces — Produces:**
- `enum Access { static let toolsFree: Bool; static func hasTools(member: Bool) -> Bool }`
- `SessionStore.hasTools: Bool`
- `Recipe.productIds: [String]`, `Recipe.imageURL: URL?`
- `RecipesStore.freeOfMonth(_ month: Int) -> Recipe?`, `RecipesStore.lockedInSeason(_ month: Int, week: Int, limit: Int) -> [Recipe]`, `RecipesStore.count(forProduct id: String) -> Int`, `RecipesStore.cookThisSeason(_ month: Int) -> [Recipe]` (≤ 3, free first)
- `struct RecipeDetail: Decodable { intro: [String:String]; atTheFarm: [String:String]?; serves: Int?; ingredients: [Ingredient]; body: Body? }` and `RecipesStore.detail(for id: UUID) async throws -> RecipeDetail`
- `AnalyticsEvent.recipeViewed` ("recipe_viewed"), `AnalyticsProp.recipe` ("recipe"), `AnalyticsProp.locked` ("locked")

- [ ] **Step 1: Write the failing tests**

`FarmsyTests/AccessTests.swift`:
```swift
import Testing
@testable import Farmsy

struct AccessTests {
    @Test func membersAlwaysHaveTools() {
        #expect(Access.hasTools(member: true))
    }
    @Test func freeUsersHaveToolsOnlyWhenSwitchIsOn() {
        #expect(Access.hasTools(member: false) == Access.toolsFree)
    }
}
```

Append to `FarmsyTests/RecipeFilterTests.swift` (reuse the file's existing recipe factory if it has one; otherwise add this helper):
```swift
private func r(_ slug: String, kind: Recipe.Kind = .dish, months: [Int] = [12], free: Bool = false,
               products: [String] = []) -> Recipe {
    Recipe(id: UUID(), slug: slug, kind: kind, course: nil, vegetarian: false, months: months,
           isFree: free, title: ["nl": slug], minutes: nil, imagePath: nil, productIds: products)
}

@Test func freeOfMonthPicksTheFreeDishForThatMonth() {
    let all = [r("a", months: [12]), r("b", months: [12], free: true), r("c", months: [1], free: true)]
    #expect(RecipesStore.freeOfMonth(all, month: 12)?.slug == "b")
    #expect(RecipesStore.freeOfMonth(all, month: 3) == nil)
}

@Test func cookThisSeasonPutsTheFreeOneFirstAndStopsAtThree() {
    let all = [r("a"), r("b"), r("c"), r("d", free: true), r("e", kind: .preserve)]
    let picked = RecipesStore.cookThisSeason(all, month: 12)
    #expect(picked.map(\.slug) == ["d", "a", "b"])
}

@Test func lockedInSeasonRotatesByWeekAndSkipsFree() {
    let all = [r("a"), r("b", free: true), r("c"), r("d")]
    #expect(RecipesStore.lockedInSeason(all, month: 12, week: 0, limit: 2).map(\.slug) == ["a", "c"])
    #expect(RecipesStore.lockedInSeason(all, month: 12, week: 1, limit: 2).map(\.slug) == ["c", "d"])
}

@Test func countForProductCountsRecipesNotIngredients() {
    let all = [r("a", products: ["pompoen", "ui"]), r("b", products: ["pompoen"]), r("c", products: ["ui"])]
    #expect(RecipesStore.count(all, forProduct: "pompoen") == 2)
    #expect(RecipesStore.count(all, forProduct: "prei") == 0)
}

@Test func imageURLHandlesFullURLAndStoragePath() {
    var x = r("a"); x.imagePath = "https://cdn.example/x.jpg"
    #expect(x.imageURL?.absoluteString == "https://cdn.example/x.jpg")
    x.imagePath = "recipe-images/a.jpg"
    #expect(x.imageURL?.absoluteString == "\(Backend.supabaseURL.absoluteString)/storage/v1/object/public/recipe-images/a.jpg")
    x.imagePath = nil
    #expect(x.imageURL == nil)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `xcodebuild test -project Farmsy.xcodeproj -scheme Farmsy -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:FarmsyTests/AccessTests -only-testing:FarmsyTests/RecipeFilterTests`
Expected: build failure — `Access`, `productIds`, `freeOfMonth` not defined.

- [ ] **Step 3: Implement**

`Farmsy/Core/Access.swift`:
```swift
/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free once `toolsFree` is on. It flips together with the
/// website's free tier, when recipes go live: change the release value here
/// and in android core/Access.kt.
/// ponytail: compile-time switch; DEBUG shows the free world so it can be
/// tested, release keeps today's gates until the flip.
enum Access {
    #if DEBUG
    static let toolsFree = true
    #else
    static let toolsFree = false
    #endif

    static func hasTools(member: Bool) -> Bool { toolsFree || member }
}
```

`SessionStore.swift`, below `hasFullAccess`:
```swift
    /// Routes, alerts and live availability. Recipes still use `hasFullAccess`.
    var hasTools: Bool { Access.hasTools(member: hasFullAccess) }
```

`Recipes.swift`:
- `Recipe` becomes `var imagePath` (tests mutate it) and gains `productIds: [String]`, decoded from the embedded `recipe_ingredients: [{product_id: String?}]`; give `Recipe` a memberwise init the tests use (the struct's synthesized one is fine once the custom `init(from:)` lives in an extension):
```swift
    var imagePath: String?
    let productIds: [String]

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
```
```swift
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
```
- The list query selects `"id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path,recipe_ingredients(product_id)"`.
- Store helpers are `static` pure functions over `[Recipe]` (tested) with thin instance wrappers over `all`:
```swift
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
```
- Detail:
```swift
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
```
- Analytics: add `case recipeViewed = "recipe_viewed"` to `AnalyticsEvent` and `static let recipe = "recipe"`, `static let locked = "locked"` to `AnalyticsProp` (check neither name exists first; if one does, reuse it).

- [ ] **Step 4: Run tests to verify they pass**

Run the Step 2 command. Expected: all AccessTests and RecipeFilterTests pass. Then run the full suite once; expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add Farmsy/Core/Access.swift Farmsy/Core/SessionStore.swift Farmsy/Core/Recipes.swift Farmsy/Core/AnalyticsEvent.swift FarmsyTests/AccessTests.swift FarmsyTests/RecipeFilterTests.swift
git commit -m "iOS: access switch for free tools, recipe product ids, images and detail query"
```

---

### Task 2: iOS — tools free at every gate, Plus copy about recipes

**Files:** the iOS gate files in the file map.

**Interfaces — Consumes:** `session.hasTools`, `Access.toolsFree`, `RecipesStore.freeOfMonth(_:)`.

Rules, applied file by file (line numbers from today's code; find by content):
- Replace `session.hasFullAccess` with `session.hasTools` in: `HomeScreen.swift` (`if !session.hasFullAccess { plusRow }`, the `.task(id:)` refresh, `confirmedLine`, the route card badge, `forYouSection`), `ShoppingScreen.swift` (route button action, icon, label, and the second gate ~line 277; the trailing `Badge(text: "PLUS")` shows only when `!session.hasTools`), `MapScreen.swift` (`isRouteLocked`, the onChange lock ~192, the "Confirmed open today" chip icon/action, the confirmed pin highlight ~482), `TripsView.swift` (`isLocked`), `ShoppingListSheet.swift` (both gates), `FarmStatusSection.swift` (`plusRow`, `headline`), `CommunityScreen.swift` (`when(_:)`), `AddFarmView.swift` (`membersNote`). `TripStore.isRouteLocked(hasFullAccess:stopCount:)` keeps its signature; callers pass `session.hasTools`.
- `ProfileScreen.swift` "Product alerts" row: subtitle `session.hasTools ? nil : "Farmsy Plus"`, open the alerts URL when `session.hasTools`, else `shell.openPlus(.profile)`. The membership card keeps `hasFullAccess`; when `Access.toolsFree` and not a member, its text becomes "Unlock every recipe, preserving guide and storage tip." (new string; heading unchanged).
- `HomeScreen.swift` Plus row: when `Access.toolsFree && !session.hasFullAccess`, show a recipe teaser instead of `plusRow`: same row layout, icon `fork.knife`, title "Recipes with Plus", subtitle = the free recipe of the month's title when `RecipesStore.shared.freeOfMonth(month)` exists, else "Seasonal dishes, preserving and storing.", trailing `Badge(text: "PLUS", fill: .vivid, ink: .ink)`, tap → `shell.showTab(.recipes)`. Members see nothing there (as today).
- `ProUpsellSheet.swift`: when `Access.toolsFree`, headline "Cook with the season.", body "Every recipe, preserving guide and storage tip for what the farms sell this month.", and `rows` become: ("Every farm on the map", true), ("Open today, confirmed", true), ("Routes and shopping list", true), ("A heads-up when it's fresh in", true), ("All recipes, preserving and storing", false). When off, today's copy and rows, unchanged.

- [ ] **Step 1:** Grep the gate list first: `grep -rn "hasFullAccess" Farmsy --include=*.swift` and confirm every remaining hit after the change is one of the allowed uses in Global Constraints.
- [ ] **Step 2:** Make the edits above. New strings into `Localizable.xcstrings` with `nl`: "Recipes with Plus" → "Recepten met Plus"; "Seasonal dishes, preserving and storing." → "Seizoensgerechten, inmaken en bewaren."; "Unlock every recipe, preserving guide and storage tip." → "Ontgrendel alle recepten, inmaakgidsen en bewaartips."; "Cook with the season." → "Kook met het seizoen."; "Every recipe, preserving guide and storage tip for what the farms sell this month." → "Elk recept, elke inmaakgids en bewaartip voor wat de boeren deze maand verkopen."; "Routes and shopping list" → "Routes en boodschappenlijst"; "All recipes, preserving and storing" → "Alle recepten, inmaken en bewaren". Add de/fr only if the catalog already carries de/fr for its neighbours (match what the file does).
- [ ] **Step 3:** Build and run the full test suite. Expected: pass (existing `TripStore.isRouteLocked` tests still pass — the signature is unchanged).
- [ ] **Step 4:** Simulator (DEBUG = free world): Home shows no PLUS badge on the route card and shows the "Recipes with Plus" teaser; Shopping route button has no lock; Map "Confirmed open today" chip has no lock; Profile alerts row has no Plus subtitle; Plus sheet (open via the Recipes tab lock) shows the recipe copy. Screenshot Home and the Plus sheet.
- [ ] **Step 5: Commit** by explicit paths: "iOS: tools free behind Access switch, Plus copy about recipes".

---

### Task 3: iOS — recipe card and recipe detail

**Files:**
- Create: `Farmsy/Features/Recipes/RecipeCard.swift`, `Farmsy/Features/Recipes/RecipeDetailView.swift`
- Modify: `Farmsy/Features/Recipes/RecipesScreen.swift`

**Interfaces — Produces:** `RecipeCard(recipe: Recipe, locked: Bool, width: CGFloat? = nil)`, `RecipeDetailView(recipe: Recipe)`, and a view modifier `.recipeSheet(_ item: Binding<Recipe?>)` that presents `RecipeDetailView` as a `.sheet(item:)` (local to the caller, so it works inside other sheets).

- `RecipeCard`: the card RecipesScreen draws today, moved into its own file: image (`AsyncImage(url: recipe.imageURL)` with the existing placeholder as both empty and failure state, 4:3, `Radius.tile` corners), title (2 lines), "\(minutes) min" caption when present, glass lock badge top-right when `locked`. RecipesScreen uses it (no visual change except the real image).
- `RecipesScreen`: tapping any card sets `selected = recipe` (locked or not) and the screen gets `.recipeSheet($selected)`; remove the direct `shell.openPlus(.recipe)` on tap. Above the grid, when `RecipesStore.shared.freeOfMonth(month)` exists and the segment is `.inSeason`, a full-width "Free this month" header card: the same `RecipeCard` at full width with a `Badge(text: "Free this month")` (new string, nl "Gratis deze maand").
- `RecipeDetailView(recipe:)`:
  - Loads `try await RecipesStore.shared.detail(for: recipe.id)` in `.task`; spinner while loading; on error `EmptyState` "Couldn't load recipes." (reuse) with "Try again".
  - Fires `recipe_viewed` once on appear with `recipe` = slug, `locked` = "true"/"false".
  - Layout (ScrollView, cream background, close button top-right like other sheets): hero image (full width, 4:3), title (`.role(.heading)`), meta line "\(minutes) min · \(serves) people" (new string "\(serves) people", nl "\(serves) personen"; omit nil parts), then:
  - **Unlocked** (`detail.body != nil`): intro text; section "Ingredients" (reuse key if present, else new: nl "Ingrediënten") listing `amount` + `label(lang)`; section "Method" (nl "Bereiding") numbered steps; section "Tips" (only if non-empty); "At the farm" box when `atTheFarm` exists (nl "Bij de boer").
  - **Locked** (`!recipe.isFree && !session.hasFullAccess`): ingredients list shown in full; intro hidden; then a lock panel on `glassSurface`: lock icon, "The method is part of Farmsy Plus." (nl "De bereiding hoort bij Farmsy Plus."), primary button "Unlock all recipes" (nl "Ontgrendel alle recepten") presenting `ProUpsellSheet(trigger: .recipe)` from a local `.sheet` on this view (not `shell.openPlus`, which can't present over a sheet).
  - When the member state flips to paid while the sheet is open (purchase completed), re-run the load (`.task(id: session.hasFullAccess)`).
- [ ] **Step 1:** Build the card + detail; wire RecipesScreen.
- [ ] **Step 2:** Build + full tests: pass.
- [ ] **Step 3:** Simulator: Recipes tab still shows the failure state until 091 is applied (expected); verify the detail view with the SwiftUI `#Preview` using a sample `Recipe` and a sample `RecipeDetail` (add `#Preview`s for locked and unlocked; the detail view takes an optional `previewDetail: RecipeDetail?` used only by previews to skip the fetch). Screenshot both previews via Xcode preview or a temporary DEBUG entry — do not commit a temporary entry.
- [ ] **Step 4: Commit** "iOS: recipe card with images and recipe detail with locked method".

---

### Task 4: iOS — Discover: farms first, season from now, recipe shop window

**Files:** `Farmsy/Features/Discover/DiscoverScreen.swift`, `Farmsy/Features/Discover/SeasonRail.swift`

**Interfaces — Consumes:** `RecipeCard`, `.recipeSheet`, `RecipesStore` helpers, `MonthSheet`.

- `DiscoverScreen.Tab` order becomes `case farms, season, discover`; `@State private var tab: Tab = .farms`. Update the doc comment at the top to the new order.
- `.task` on DiscoverScreen also calls `await RecipesStore.shared.loadIfNeeded()`.
- `SeasonRail.months`: `let now = seasons.month; return (0..<12).map { (now - 1 + $0) % 12 + 1 }`. A month is never "past" any more: the state for a month other than `now` is the plain "future" state (the rail runs forward a year). Keep a pure helper `static func rotated(from now: Int) -> [Int]` and test it in `RecipeFilterTests` (or a new `SeasonRailTests`): `rotated(from: 12) == [12,1,2,…,11]`, `rotated(from: 1) == [1…12]`.
- `MonthSheet`: after the "what is ripe"/ideas sections, section "Cook this season" (nl "Koken met dit seizoen") with up to three `RecipeCard`s from `RecipesStore.shared.cookThisSeason(month)` in a horizontal row (width 160), tap → `.recipeSheet`. Hidden when the list is empty.
- Discover sub-tab (`discoverTab`), new order:
  1. **Free recipe of the month** (`freeOfMonth(currentMonth)`): full-width `RecipeCard` with "Free this month" badge, section title "Recipe of the month" (nl "Recept van de maand"). When there is none (recipes not loaded/empty), fall back to today's `recipeOfWeekSection` (product idea) so the tab never loses its top card.
  2. `justArrivedSection` — each tile gains a caption line "\(n) recipes" (nl "\(n) recepten"; "1 recipe"/"1 recept") when `RecipesStore.shared.count(forProduct: entry.item.id) > 0`, under the farm count.
  3. **"More from the season"** rail (nl "Meer uit het seizoen"): `lockedInSeason(currentMonth, week: isoWeek, limit: 6)` as `RecipeCard(locked: !session.hasFullAccess)` width 160, tap → `.recipeSheet`. Section action "All recipes" (nl "Alle recepten") → `shell.showTab(.recipes)`. Hidden when empty.
  4. `tipsSection` (unchanged).
  5. `pickYourOwnSection` (unchanged).
  6. **Counter card** (only for non-members and when `RecipesStore.shared.all.count > 0`): `glassSurface` card, icon `fork.knife`, "\(count) recipes for what the farms sell" (nl "\(count) recepten voor wat de boeren verkopen"), sub "\(inSeason) in season now" (nl "\(inSeason) nu in het seizoen"), button "See recipes" (nl "Bekijk recepten") → `shell.showTab(.recipes)`.
  7. `communitySection` (unchanged).
- [ ] **Step 1:** Add the `rotated(from:)` test, run it (fails), implement, run (passes).
- [ ] **Step 2:** Implement the rest; build + full tests pass.
- [ ] **Step 3:** Simulator: Discover opens on Farms, chips read Farms · Season · Discover; Season starts at December; Discover sub-tab shows the fallback top card (recipes not loaded) and no empty recipe sections. Screenshot Season and Discover.
- [ ] **Step 4: Commit** "iOS: Discover opens on farms, season from this month, recipes shop window".

---

### Task 5: Android — access switch and recipe data

Mirror of Task 1.

**Files:** create `core/Access.kt`; modify `core/Recipes.kt`, `core/AnalyticsEvent.kt`; tests `AccessTest.kt` (new), `RecipeFilterTest.kt`.

```kotlin
package app.farmsy.android.core

import app.farmsy.android.BuildConfig

/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free once TOOLS_FREE is on. Flips with the website's free
/// tier, together with Farmsy/Core/Access.swift.
/// ponytail: compile-time switch; debug shows the free world, release keeps today's gates.
object Access {
    val TOOLS_FREE: Boolean = BuildConfig.DEBUG
    fun hasTools(member: Boolean): Boolean = TOOLS_FREE || member
}
```
(If `buildFeatures { buildConfig = true }` is not already on, check `app/build.gradle.kts`; MainActivity/Backend may already use BuildConfig.)

- `Recipe` gains `productIds: List<String>` and `imageUrl: String?` (same rule as iOS, using `Backend.SUPABASE_URL`). Decode the embedded `recipe_ingredients: [{product_id}]` with a `@SerialName("recipe_ingredients") val ingredients: List<Ing> = emptyList()` field and expose `productIds` as `ingredients.mapNotNull { it.productId }.distinct().sorted()`.
- List select: `"id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path,recipe_ingredients(product_id)"`.
- Pure helpers in a `RecipePicks` object: `freeOfMonth`, `cookThisSeason`, `lockedInSeason`, `count` — same logic and same tests as Task 1 (port the five iOS tests verbatim to JUnit, plus two `AccessTest` cases).
- `RecipeDetail` (`@Serializable`): `intro: Map<String,String>`, `at_the_farm: Map<String,String>?`, `serves: Int?`, `recipe_ingredients: List<Ingredient>`, `recipe_bodies: JsonElement?` decoded to `Body?` accepting object or array (same tolerance as iOS). `RecipesStore.detail(id): RecipeDetail` with the same select string, `eq("id", id)`, `decodeSingle()`; rethrow `CancellationException`.
- Analytics: `RECIPE_VIEWED("recipe_viewed")`, props `RECIPE = "recipe"`, `LOCKED = "locked"`.
- [ ] TDD steps as Task 1; run `./gradlew testDebugUnitTest`; `bash scripts/analytics-parity.sh` passes; commit "Android: access switch, recipe product ids, images and detail query".

---

### Task 6: Android — tools free at every gate, Plus copy about recipes

Mirror of Task 2. Android derives membership from the collected profile (`val plus = profile?.hasFullAccess == true`); at tool gates this becomes `val tools = Access.hasTools(profile?.hasFullAccess == true)` and the gate uses `tools`. Files: `HomeScreen.kt` (~160), `FarmStatusSection.kt` (~101), `ShoppingScreen.kt` (~148 and its uses 305/428/441/446), `MapScreen.kt` (~340 and uses 575/624/741/745), `CommunityScreen.kt` (~148), `ShoppingListSheet.kt` (callers pass `tools` for its `hasFullAccess` parameter — rename the parameter to `hasTools`), `TripsScreen.kt` (~159), the add-farm members note, `ProfileScreen.kt` alerts row, `ProUpsellSheet.kt` copy/rows when `Access.TOOLS_FREE`. Home recipe teaser and Profile membership text as in Task 2. Strings in values/nl/de/fr (English in de/fr), reusing keys that exist.
- [ ] Grep `hasFullAccess` before/after; only allowed uses remain.
- [ ] Build + unit tests; emulator check of Home, Shopping button, Map chip, Plus sheet; screenshot Home.
- [ ] Commit "Android: tools free behind Access switch, Plus copy about recipes".

---

### Task 7: Android — recipe card and recipe detail

Mirror of Task 3. `RecipeCard(recipe, locked, modifier)` with Coil `AsyncImage` if Coil is already a dependency (check `build.gradle.kts`; if not, keep the placeholder and add `// ponytail: no image loader yet` — do not add a dependency in this task). `RecipeDetailSheet(recipe, onDismiss)` as a `ModalBottomSheet` (full height, `skipPartiallyExpanded = true`), same sections, locked panel with "Unlock all recipes" opening `ProUpsellSheet(trigger = RECIPE)` from inside the sheet, reload on membership change, `RECIPE_VIEWED` once. RecipesScreen: tap → detail; "Free this month" header card. Compose `@Preview`s for locked/unlocked.
- [ ] Build + tests; commit "Android: recipe card and recipe detail with locked method".

---

### Task 8: Android — Discover: farms first, season from now, recipe shop window

Mirror of Task 4: `DiscoverTab` order `FARMS, SEASON, DISCOVER`, default `FARMS`; season list `rotated(seasonMonth)` (pure fun + JUnit test); month sheet "Cook this season"; Discover sub-tab order and sections exactly as Task 4 (recipe of the month with fallback, "N recipes" on just-arrived tiles, "More from the season" rail, counter card for non-members); load `RecipesStore` on Discover.
- [ ] Rotation test first; build + tests; emulator screenshots of Season and Discover; commit "Android: Discover opens on farms, season from this month, recipes shop window".

---

### Task 9: Checks and handoff

- [ ] iOS full tests, Android `assembleDebug testDebugUnitTest`, `bash scripts/analytics-parity.sh`.
- [ ] `grep -rn hasFullAccess` on both platforms: only the allowed uses.
- [ ] Release-build sanity: `xcodebuild -configuration Release build` compiles (proves `toolsFree = false` path builds); Android `./gradlew assembleRelease` if signing allows, else `compileReleaseKotlin`.
- [ ] Update `docs/superpowers/2026-12-14-glass-recipes-open-checks.md`: add "Flip `Access.toolsFree` (iOS) and `Access.TOOLS_FREE` (Android) release value to true in the release that ships with the web free tier", and the device checks for the recipe detail once 091 is applied and recipes are published.
- [ ] Commit; report to the user. Pushing waits for the user.
