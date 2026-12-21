# Season tab Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the Shopping tab with a Seizoen tab built from the season calendar, this month's recipes and an anonymous product-interest counter.

**Architecture:**
- **Web:** `/api/season-feed` is built from three pure functions in `src/lib/seasonFeed.ts`. They read the season table, this month's published recipes, and a 7-day sum from the new `product_interest_daily` table. The app bumps that table through a `security definer` RPC.
- **Apps:** each app fetches the feed once an hour. When the fetch fails, it builds the same screen from the season and recipe data it already holds. Tapping a product reuses `ProductSheet`. The shopping list moves into Trips.

**Tech Stack:** Next.js 16 route handlers, Supabase Postgres, Node test runner; SwiftUI + supabase-swift (iOS); Jetpack Compose + supabase-kt (Android).

**Spec:** `docs/superpowers/specs/2026-12-17-season-tab-design.md` (this repo).

## Global Constraints

- **Repos and branches:**
  - Web work: `~/Developer/farmsy-web`, branch `feat/season-feed` from `origin/main`.
  - App work: `~/Developer/Farmsy-app-glass`, branch `feat/season-tab`.
- **Counter table:** stores no user id, location or free text. Custom list items (`custom:` prefix) are never sent. Nothing is counted in DEBUG builds.
- **RPC limits:** at most 20 distinct ids per call; ids must match `^[a-z0-9]+(-[a-z0-9]+)*$`; kind is `recipe` or `list`.
- **Trending threshold:** "interest" only when, over the last 7 days, total `n` ≥ 20 and ≥ 5 distinct products have interest. Otherwise source is "season". Counts are never sent to the apps.
- **Cache:** feed is one response for everyone: `Cache-Control: public, max-age=3600, stale-while-revalidate=86400`.
- **Parity:** iOS and Android get the same layout and strings, in nl/en/de/fr.
- **Access:** the tab is free. Recipes keep their lock: `!isFree && !hasFullAccess`.
- **New analytics event:** `season_item_tapped` with `product` (slug) and `block` (`hero|arriving|leaving|trending|recipes`).

---

## Task 1: Migration 093 (web)

**Files:**
- Create: `supabase/migrations/093_product_interest.sql`

**Interfaces:**
- Produces: table `public.product_interest_daily(product_id text, day date, kind text, n int)`; function `public.bump_product_interest(ids text[], kind text) returns void`, executable by `anon` and `authenticated`.

- [ ] **Step 1: Write the migration**

```sql
-- 093_product_interest.sql
-- How often people show interest in a product, per day, for the app's
-- Season tab ("Veel bekeken deze week"). Anonymous on purpose: no user id,
-- no location, no free text. Written only through bump_product_interest;
-- read only by the web server with the service role.
--
-- Additive. Idempotent. Run in the Supabase SQL editor.

create table if not exists public.product_interest_daily (
  product_id text not null check (product_id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  day        date not null default (now() at time zone 'Europe/Amsterdam')::date,
  kind       text not null check (kind in ('recipe', 'list')),
  n          int  not null default 0,
  primary key (product_id, day, kind)
);
alter table public.product_interest_daily enable row level security;
-- No policies: nobody reads or writes the table directly.

create or replace function public.bump_product_interest(ids text[], kind text)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  if kind not in ('recipe', 'list') then return; end if;
  insert into public.product_interest_daily as t (product_id, kind, n)
  select id, kind, 1
  from (
    select distinct id from unnest(coalesce(ids, '{}')) as id
    where id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'
    limit 20
  ) s
  on conflict (product_id, day, kind) do update set n = t.n + 1;
end;
$$;

revoke all on function public.bump_product_interest(text[], text) from public;
grant execute on function public.bump_product_interest(text[], text) to anon, authenticated;

-- Rollback:
--   drop function if exists public.bump_product_interest(text[], text);
--   drop table if exists public.product_interest_daily;
```

- [ ] **Step 2: Apply and check in one transaction that is rolled back**

Run:

```bash
psql "$SUPABASE_DB_URL" -v ON_ERROR_STOP=1 -f supabase/migrations/093_product_interest.sql
psql "$SUPABASE_DB_URL" -v ON_ERROR_STOP=1 <<'SQL'
begin;
select bump_product_interest(array['pompoen','pompoen','Bad Slug','boerenkool'], 'recipe');
select bump_product_interest(array['pompoen'], 'recipe');
select bump_product_interest(array(select 'p' || g from generate_series(1,30) g), 'list');
select bump_product_interest(array['pompoen'], 'nope');
select product_id, kind, n from product_interest_daily where product_id in ('pompoen','boerenkool') order by 1;
select count(*) from product_interest_daily where kind = 'list';
set local role anon;
select count(*) from product_interest_daily;
rollback;
SQL
```

Expected:
- `boerenkool|recipe|1` and `pompoen|recipe|2`.
- The list count is `20`.
- The anon select returns `0` rows (RLS, no policy).

- [ ] **Step 3: Commit** `Season feed: anonymous product interest counter (093)`

---

## Task 2: Feed logic (web, pure functions + tests)

**Files:**
- Create: `src/lib/seasonFeed.ts`, `src/lib/seasonFeed.test.ts`
- Modify: `src/app/api/seasons/route.ts`, to use the shared `toApiItem`.

**Interfaces:**
- Consumes: `SEASONAL`, `atPeak`, `justStarted`, `endingSoon` from `src/lib/seasons.ts`; `seasonalNow`, `seasonalTerms` from `src/lib/seasonMatch.ts`; `imageFor` from `src/lib/productImages.ts`.
- Produces:
  - `toApiItem(i: SeasonalItem, month: number)` returns the `/api/seasons` item shape.
  - `isoWeek(d: Date): number`
  - `pickTrending(sums: {product_id: string, n: number}[], month: number, week: number): {source: 'interest'|'season', slugs: string[]}`
  - `pickHero(sums, month, week): SeasonalItem | undefined`
  - `arriving(month)`, `leaving(month)`: `SeasonalItem[]`, excluding items available all year.
  - `orderRecipes<T extends {is_free: boolean, title: {nl: string}}>(rs: T[]): T[]`
  - `heroRecipe<T extends {slug: string, is_free: boolean, title: {nl: string}, recipe_ingredients: {product_id: string|null}[]}>(rs: T[], slug: string): string | null`

- [ ] **Step 1: Write the failing tests** (`src/lib/seasonFeed.test.ts`)

```ts
// Run: npm run test:unit
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { arriving, leaving, pickTrending, pickHero, orderRecipes, heroRecipe, isoWeek } from './seasonFeed.ts'
import { atPeak } from './seasons.ts'

test('arriving and leaving follow the year wrap and skip all-year items', () => {
  for (let m = 1; m <= 12; m++) {
    for (const i of arriving(m)) {
      assert.ok(i.months.includes(m) && !i.months.includes(m === 1 ? 12 : m - 1))
      assert.ok(i.months.length < 12)
    }
    for (const i of leaving(m)) {
      assert.ok(i.months.includes(m) && !i.months.includes(m === 12 ? 1 : m + 1))
      assert.ok(i.months.length < 12)
    }
  }
})

const sums = (pairs: [string, number][]) => pairs.map(([product_id, n]) => ({ product_id, n }))

test('trending is interest only from 20 total over 5 products', () => {
  const five = sums([['a', 4], ['b', 4], ['c', 4], ['d', 4], ['e', 4]])
  assert.equal(pickTrending(five, 12, 51).source, 'interest')
  assert.deepEqual(pickTrending(five, 12, 51).slugs.length, 5)
  const nineteen = sums([['a', 4], ['b', 4], ['c', 4], ['d', 4], ['e', 3]])
  assert.equal(pickTrending(nineteen, 12, 51).source, 'season')
  const four = sums([['a', 10], ['b', 10], ['c', 10], ['d', 10]])
  assert.equal(pickTrending(four, 12, 51).source, 'season')
})

test('interest trending is the top 5 by n', () => {
  const s = sums([['a', 1], ['b', 9], ['c', 8], ['d', 7], ['e', 6], ['f', 5]])
  assert.deepEqual(pickTrending(s, 12, 51).slugs, ['b', 'c', 'd', 'e', 'f'])
})

test('season trending rotates with the week and stays within peak items', () => {
  const peak = atPeak(12).map(i => i.slug)
  const a = pickTrending([], 12, 50).slugs, b = pickTrending([], 12, 51).slugs
  for (const s of [...a, ...b]) assert.ok(peak.includes(s))
  assert.ok(a.length === Math.min(5, peak.length))
  if (peak.length > 5) assert.notDeepEqual(a, b)
})

test('hero prefers the peak item with most interest, else rotates by week', () => {
  const peak = atPeak(12)
  assert.ok(peak.length >= 2)
  const target = peak[1].slug
  assert.equal(pickHero(sums([[target, 3], ['not-in-season', 50]]), 12, 51)?.slug, target)
  const w0 = pickHero([], 12, 0)?.slug, w1 = pickHero([], 12, 1)?.slug
  assert.equal(w0, peak[0].slug)
  assert.equal(w1, peak[1].slug)
})

test('recipes: the free one first, then by title', () => {
  const r = [{ is_free: false, title: { nl: 'B' } }, { is_free: false, title: { nl: 'A' } }, { is_free: true, title: { nl: 'Z' } }]
  assert.deepEqual(orderRecipes(r).map(x => x.title.nl), ['Z', 'A', 'B'])
})

test('hero recipe uses the product and prefers the free one', () => {
  const r = [
    { slug: 'x', is_free: false, title: { nl: 'A' }, recipe_ingredients: [{ product_id: 'pompoen' }] },
    { slug: 'y', is_free: true, title: { nl: 'B' }, recipe_ingredients: [{ product_id: 'pompoen' }] },
    { slug: 'z', is_free: true, title: { nl: 'C' }, recipe_ingredients: [{ product_id: 'prei' }] },
  ]
  assert.equal(heroRecipe(r, 'pompoen'), 'y')
  assert.equal(heroRecipe(r, 'asperge'), null)
})

test('iso week', () => {
  assert.equal(isoWeek(new Date('2026-12-17T12:00:00Z')), 51)
  assert.equal(isoWeek(new Date('2027-01-01T12:00:00Z')), 53)
})
```

- [ ] **Step 2: Run and confirm failure.** Run `node --test src/lib/seasonFeed.test.ts`. Expected: fails because the module is not found.

- [ ] **Step 3: Implement `src/lib/seasonFeed.ts`**

```ts
// The Season tab's feed: what is good now, what people look at, what to cook.
// Pure functions so the route stays a thin read-and-shape layer.
import { type SeasonalItem, atPeak, justStarted, endingSoon } from './seasons.ts'
import { seasonalNow, seasonalTerms } from './seasonMatch.ts'
import { imageFor } from './productImages.ts'

export type InterestSum = { product_id: string; n: number }

/** One season item as /api/seasons serves it; the apps decode this shape. */
export function toApiItem(i: SeasonalItem, month: number) {
  const now = seasonalNow(month).some(s => s.slug === i.slug)
  return {
    slug: i.slug, nl: i.nl, en: i.en, months: i.months, peak: i.peak, category: i.category,
    image: imageFor(i.slug), storage: i.storage ?? null, note: i.note ?? null,
    terms: seasonalTerms([i]), now,
  }
}

export function isoWeek(d: Date): number {
  const t = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()))
  const day = t.getUTCDay() || 7
  t.setUTCDate(t.getUTCDate() + 4 - day)
  const yearStart = new Date(Date.UTC(t.getUTCFullYear(), 0, 1))
  return Math.ceil(((t.getTime() - yearStart.getTime()) / 86400000 + 1) / 7)
}

const seasonal = (i: SeasonalItem) => i.months.length < 12
export const arriving = (month: number) => justStarted(month).filter(seasonal)
export const leaving = (month: number) => endingSoon(month).filter(seasonal)

/** `count` items from `list`, starting at `week` and wrapping, so the row changes weekly. */
function rotate<T>(list: T[], week: number, count: number): T[] {
  if (list.length <= count) return list
  const start = week % list.length
  return Array.from({ length: count }, (_, k) => list[(start + k) % list.length])
}

const MIN_TOTAL = 20
const MIN_PRODUCTS = 5

export function pickTrending(sums: InterestSum[], month: number, week: number) {
  const live = sums.filter(s => s.n > 0)
  const total = live.reduce((a, s) => a + s.n, 0)
  if (total >= MIN_TOTAL && live.length >= MIN_PRODUCTS) {
    const slugs = [...live].sort((a, b) => b.n - a.n || a.product_id.localeCompare(b.product_id))
      .slice(0, 5).map(s => s.product_id)
    return { source: 'interest' as const, slugs }
  }
  return { source: 'season' as const, slugs: rotate(atPeak(month).filter(seasonal), week, 5).map(i => i.slug) }
}

export function pickHero(sums: InterestSum[], month: number, week: number): SeasonalItem | undefined {
  const peak = atPeak(month).filter(seasonal)
  if (peak.length === 0) return undefined
  const n = new Map(sums.map(s => [s.product_id, s.n]))
  const best = [...peak].sort((a, b) => (n.get(b.slug) ?? 0) - (n.get(a.slug) ?? 0))[0]
  return (n.get(best.slug) ?? 0) > 0 ? best : peak[week % peak.length]
}

type Titled = { is_free: boolean; title: { nl: string } }
export function orderRecipes<T extends Titled>(rs: T[]): T[] {
  return [...rs].sort((a, b) => Number(b.is_free) - Number(a.is_free) || a.title.nl.localeCompare(b.title.nl, 'nl'))
}

export function heroRecipe<T extends Titled & { slug: string; recipe_ingredients: { product_id: string | null }[] }>(
  rs: T[], slug: string,
): string | null {
  return orderRecipes(rs.filter(r => r.recipe_ingredients.some(i => i.product_id === slug)))[0]?.slug ?? null
}
```

- [ ] **Step 4: Run the tests.** Run `node --test src/lib/seasonFeed.test.ts`. Expected: all pass. If `isoWeek` 2027-01-01 differs, check by hand (1 Jan 2027 is a Friday, so ISO week 53 of 2026) and fix the test only if the hand check disagrees.

- [ ] **Step 5: Refactor `/api/seasons` to reuse `toApiItem`.**
  - Replace the inline item object with `items: SEASONAL.map(i => toApiItem(i, month))`.
  - Drop the now-unused imports.
  - Check the output is unchanged: save `curl -s localhost:3000/api/seasons` before and after with `npm run dev`, then `diff` the two files.

- [ ] **Step 6: Commit** `Season feed: hero, arriving/leaving, trending threshold (pure, tested)`

---

## Task 3: `/api/season-feed` route (web)

**Files:**
- Create: `src/app/api/season-feed/route.ts`

**Interfaces:**
- Consumes: everything from Task 2; table and RPC from Task 1.
- Produces: `GET /api/season-feed` →
  ```
  { week, month, hero: (Item & { recipe: string | null }) | null,
    arriving: Item[], leaving: Item[],
    trending: { source, items: Item[] }, recipes: RecipeRow[] }
  ```
  `RecipeRow` has the fields `id, slug, kind, course, vegetarian, months, is_free, title, minutes, image_path, recipe_ingredients(product_id)`.

- [ ] **Step 1: Implement**

```ts
import { createClient } from '@supabase/supabase-js'
import { findBySlug, monthOf } from '@/lib/seasons'
import { arriving, heroRecipe, isoWeek, leaving, orderRecipes, pickHero, pickTrending, toApiItem, type InterestSum } from '@/lib/seasonFeed'

// The app's Season tab in one request. One answer for everyone (no location),
// so it caches for an hour at the edge. Interest counts stay on the server.
export const revalidate = 3600

const RECIPE_FIELDS = 'id,slug,kind,course,vegetarian,months,is_free,title,minutes,image_path,recipe_ingredients(product_id)'

export async function GET() {
  const now = new Date()
  const month = monthOf(now), week = isoWeek(now)
  const db = createClient(process.env.NEXT_PUBLIC_SUPABASE_URL!, process.env.SUPABASE_SERVICE_ROLE_KEY!, { auth: { persistSession: false } })

  const since = new Date(now.getTime() - 7 * 86400000).toISOString().slice(0, 10)
  const [interest, recipes] = await Promise.all([
    db.from('product_interest_daily').select('product_id,n').gte('day', since),
    db.from('recipes').select(RECIPE_FIELDS).not('published_at', 'is', null).contains('months', [month]).limit(1000),
  ])
  // A failed read degrades to the season-only feed rather than an error: the
  // tab must never be empty.
  const sumMap = new Map<string, number>()
  for (const r of interest.data ?? []) sumMap.set(r.product_id, (sumMap.get(r.product_id) ?? 0) + r.n)
  const sums: InterestSum[] = [...sumMap].map(([product_id, n]) => ({ product_id, n }))
  const rs = orderRecipes((recipes.data ?? []) as any[])

  const hero = pickHero(sums, month, week)
  const trending = pickTrending(sums, month, week)
  const item = (slug: string) => { const i = findBySlug(slug); return i ? toApiItem(i, month) : null }

  return Response.json(
    {
      week, month,
      hero: hero ? { ...toApiItem(hero, month), recipe: heroRecipe(rs, hero.slug) } : null,
      arriving: arriving(month).map(i => toApiItem(i, month)),
      leaving: leaving(month).map(i => toApiItem(i, month)),
      trending: { source: trending.source, items: trending.slugs.map(item).filter(Boolean) },
      recipes: rs.slice(0, 10),
    },
    { headers: { 'Cache-Control': 'public, max-age=3600, stale-while-revalidate=86400' } },
  )
}
```

Interest slugs that are not season items (for example `milk`) are dropped from `items` by `filter(Boolean)`. This is acceptable: the apps can only show a tile for a season item.

- [ ] **Step 2: Verify locally**
  - Run `npm run dev`, then `curl -s localhost:3000/api/season-feed | python3 -m json.tool | head -60`.
  - Expected: `month: 12`, `week: 51`, a `hero` with a `recipe` slug or null, `trending.source` `"season"`, up to 10 `recipes`, and the free one first.
  - Run `npx tsc --noEmit -p .`. Expected: no errors.

- [ ] **Step 3: Commit** `Season feed: /api/season-feed`

---

## Task 4: iOS: feed model, store, counter

**Files:**
- Create: `Farmsy/Core/SeasonFeed.swift`, `FarmsyTests/SeasonFeedTests.swift`
- Modify: `Farmsy/Features/Recipes/RecipeDetailView.swift` (around line 136), `Farmsy/Core/TripStore.swift` (around line 326)

**Interfaces:**
- Consumes: `SeasonalItem` (`Farmsy/Core/Seasons.swift`), `Recipe`, `RecipesStore.shared`, `Seasons.shared`, `supabase` (`Farmsy/Core/Supa.swift`), `Backend.webAPI`.
- Produces:
  - `struct SeasonFeed: Decodable { week, month, hero: SeasonHero?, arriving: [SeasonalItem], leaving: [SeasonalItem], trending: Trending, recipes: [Recipe] }`
  - `SeasonFeed.Trending { source: String; items: [SeasonalItem]; var isInterest: Bool }`
  - `struct SeasonHero: Decodable { item: SeasonalItem; recipe: String? }`. It decodes the flat JSON: the item fields plus `recipe`.
  - `static func SeasonFeed.fallback(seasons: [SeasonalItem], month: Int, recipes: [Recipe], week: Int) -> SeasonFeed`
  - `@Observable final class SeasonFeedStore { static let shared; private(set) var feed: SeasonFeed?; func load() async }`
  - `enum ProductInterest { static func bump(_ ids: [String], kind: Kind) }` with `enum Kind: String { case recipe, list }`

- [ ] **Step 1: Write the failing tests** (`FarmsyTests/SeasonFeedTests.swift`, Swift Testing like `RecipeFilterTests`)

```swift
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

    @Test func fallbackBuildsFromSeasons() {
        let items = [item("a", months: [11, 12], peak: [12]),   // leaving in 12
                     item("b", months: [12, 1], peak: [12]),    // arriving in 12
                     item("c", months: Array(1...12), peak: [12])] // all year: not news
        let feed = SeasonFeed.fallback(seasons: items, month: 12, recipes: [], week: 0)
        #expect(feed.hero?.item.slug == "a")
        #expect(feed.arriving.map(\.slug) == ["b"])
        #expect(feed.leaving.map(\.slug) == ["a"])
        #expect(feed.trending.source == "season")
        #expect(feed.trending.items.map(\.slug).sorted() == ["a", "b"])
    }

    @Test func customListItemsAreNotCounted() {
        #expect(ProductInterest.countable(["custom:zeep", "pompoen", "Bad"]) == ["pompoen"])
    }
}
```

- [ ] **Step 2: Run and confirm failure.**
  - Run: `xcodebuild test -project Farmsy.xcodeproj -scheme Farmsy -destination 'platform=iOS Simulator,id=592F6609-2E07-4BC1-92B4-4E96F3C0743F' -only-testing:FarmsyTests/SeasonFeedTests`.
  - Expected: build fails because `SeasonFeed` is undefined.

- [ ] **Step 3: Implement `Farmsy/Core/SeasonFeed.swift`**

```swift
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
        let rotated = peak.isEmpty ? [] : (0..<min(5, peak.count)).map { peak[(week + $0) % peak.count] }
        let cook = recipes.filter { $0.months.contains(month) }
            .sorted { $0.isFree != $1.isFree ? $0.isFree : ($0.title["nl"] ?? "") < ($1.title["nl"] ?? "") }
        let hero = peak.isEmpty ? nil : peak[week % peak.count]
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
```

`Seasons.items` and `Seasons.month` must be readable from outside the class; they already are (`private(set) var`). If `Seasons.shared` or `RecipesStore.shared` is not `@MainActor`, the store compiles as is. If the compiler flags actor isolation, mark `load()` the same way `Seasons.loadIfNeeded` is marked.

- [ ] **Step 4: Hook the counter**
  - In `RecipeDetailView.load()`, right after `Observability.capture(.recipeViewed, …)`, add `ProductInterest.bump(recipe.productIds, kind: .recipe)`.
  - In `TripStore.toggleProduct`, on the add branch after `Observability.capture(.shoppingItemAdded, …)`, add `ProductInterest.bump([id], kind: .list)`. The custom prefix is filtered by `countable`, because `custom:` fails the regex.

- [ ] **Step 5: Run the tests.** Same command as Step 2. Expected: 3 pass. Also run `-only-testing:FarmsyTests/RecipeFilterTests` (still 14 pass).

- [ ] **Step 6: Commit** `iOS: season feed store, fallback and interest counter`

---

## Task 5: iOS: Season tab UI, tab swap, list moves to Trips

**Files:**
- Create:
  - `Farmsy/Features/Season/SeasonScreen.swift`
  - `Farmsy/Assets.xcassets/Tabs/tab-season.imageset/{Contents.json,tab-season.svg}`
  - `Farmsy/Assets.xcassets/Tabs/tab-season-fill.imageset/{Contents.json,tab-season-fill.svg}`
- Modify:
  - `Farmsy/Features/Main/AppShell.swift`: `AppTab`, add `ShellActions.openShoppingList`, swap the screen.
  - `Farmsy/Features/Trips/TripsView.swift`: open the list when asked.
  - `Farmsy/Core/TripStore.swift`: `var openListOnAppear = false`.
  - The four `shell.showTab(.shopping)` call sites: `SeasonRail.swift:292`, `ProductSheet.swift:197`, `HomeScreen.swift:205`, `FarmProductsSection.swift:57`.
  - `Farmsy/Core/AnalyticsEvent.swift`: `seasonItemTapped`, props `product` and `block`.
  - `Farmsy/Localizable.xcstrings`: new keys. Insert them without re-sorting, as done for "Search recipes or products".
- Delete: `Farmsy/Features/Shopping/ShoppingScreen.swift`, `Farmsy/Features/Shopping/LockedSample.swift`. Grep for other users of `LockedSample` first; keep it if anything else uses it.

**Interfaces:**
- Consumes: `SeasonFeedStore.shared`, `SeasonFeed`, `ProductInterest`, `RecipeCard(recipe:locked:width:)`, `.recipeSheet(_:)`, `shell.openProduct(slug)`, `shell.showTab(.recipes)`, `session.hasFullAccess`, `ScreenHeader`, `SectionHeader(title:action:)`, the product tile from `SeasonRail.swift`.
- Produces: `AppTab.season` (raw value `"season"`) and `ShellActions.openShoppingList: () -> Void`.

- [ ] **Step 1: Tab swap.**
  - In `AppTab`, replace `shopping` with `season`. The title is `String(localized: "Season")`; this is the en source, nl "Seizoen", de "Saison", fr "Saison".
  - Update the header comment: Home · Season · Map · Discover · Recipes.
  - In the TabView, replace `ShoppingScreen()` with `SeasonScreen().tag(AppTab.season)`.
  - Add the icon assets. Outline `tab-season.svg`:
    ```svg
    <svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#000" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 19c0-8 5-13 14-14 0 9-5 14-13 14z"/><path d="M5 19c3-4 6-7 9-9"/></svg>
    ```
    Filled `tab-season-fill.svg`: the same paths with `fill="#000"` on the first path. `Contents.json` is copied from `tab-shopping.imageset`, with the filename changed.

- [ ] **Step 2: Move the list to Trips.**
  - Add `var openShoppingList: () -> Void = {}` to `ShellActions`, wired as `{ trip.openListOnAppear = true; requireAuth(.trips) { showTrips = true } }`. Use the same `requireAuth` as `openTrips`; read how `trip` is reachable in `AppShell` (environment `TripStore`) and use that.
  - In `TripsView`, add `.onAppear { if trip.openListOnAppear { trip.openListOnAppear = false; showShoppingList = true } }`.
  - Replace the four `shell.showTab(.shopping)` calls with `shell.openShoppingList()`.
  - The `HomeScreen` link label stays "Shopping"; it opens the list.

- [ ] **Step 3: Write `SeasonScreen.swift`.** One file, one `ScrollView`, sections built from `SeasonFeedStore.shared.feed`:
  - **Header:** `ScreenHeader(String(localized: "Season"))` plus a subtitle `Text("Week \(feed.week) · \(monthName)")`. The month name comes from `Calendar.current.monthSymbols[feed.month - 1]`, lower-cased for nl.
  - **Hero card:**
    - Product image: same image source as the `SeasonRail` tiles, `item.imageSlug`.
    - Label `String(localized: "At its best now")`, then `item.label` and `item.note`.
    - Button `String(localized: "At farms near you")` calls `shell.openProduct(item.slug)`. `ProductSheet` already has "find it nearby".
    - Button `String(localized: "Recipe")` is shown when `hero.recipe` matches a recipe in `feed.recipes`, else in `RecipesStore.shared.all`. It sets `openRecipe`.
  - **Rails:** `String(localized: "Just in")` over `feed.arriving` and `String(localized: "Nearly over")` over `feed.leaving`.
    - Horizontal `ScrollView`s of product tiles. Reuse the tile view from `SeasonRail.swift`; if it is `private`, make it `internal`.
    - Each tile tap calls `shell.openProduct(slug)`.
    - An empty rail is hidden.
  - **Trending:**
    - Title is `feed.trending.isInterest ? String(localized: "Most viewed this week") : String(localized: "At its best now")`.
    - A `VStack` of up to 5 rows: rank number, small image, label.
    - A tap calls `shell.openProduct`.
  - **Recipes:**
    - `SectionHeader(title: String(localized: "Cook with what's in season"), action: (String(localized: "All recipes"), { shell.showTab(.recipes) }))`.
    - A horizontal `ScrollView` of `RecipeCard(recipe:locked:width: 160)`.
    - A tap sets `openRecipe`. `.recipeSheet($openRecipe)` sits on the screen root.
  - **Taps:** every tap also calls `Observability.capture(.seasonItemTapped, [AnalyticsProp.product: slug, AnalyticsProp.block: "<block>"])`.
  - **Loading:**
    - `.task { await SeasonFeedStore.shared.load() }` on appear.
    - While `feed == nil && !failed`, show a skeleton: reuse `NearbySkeleton` or a plain `ProgressView`.
    - When `failed`, show the existing retry pattern from `RecipesScreen` (find "retry" in that file and mirror it).

- [ ] **Step 4: Strings.** Add these keys to `Localizable.xcstrings` (en source, then nl / de / fr):

  | Key (en) | nl | de | fr |
  |---|---|---|---|
  | Season | Seizoen | Saison | Saison |
  | At its best now | Nu op z'n best | Jetzt am besten | Au meilleur maintenant |
  | Just in | Net binnen | Gerade da | Tout juste arrivé |
  | Nearly over | Bijna voorbij | Bald vorbei | Bientôt fini |
  | Most viewed this week | Veel bekeken deze week | Diese Woche oft angesehen | Les plus vus cette semaine |
  | Cook with what's in season | Koken met wat er nu is | Kochen mit dem, was gerade da ist | Cuisiner avec la saison |
  | All recipes | Alle recepten | Alle Rezepte | Toutes les recettes |
  | At farms near you | Bij boeren in de buurt | Bei Höfen in der Nähe | Dans les fermes près de chez vous |
  | Recipe | Recept | Rezept | Recette |
  | Week %lld · %@ | Week %lld · %@ | Woche %lld · %@ | Semaine %lld · %@ |

  Write the file with `json.dumps(indent=2, ensure_ascii=False)` plus a trailing newline. Do not sort, and keep the existing key order.

- [ ] **Step 5: Build and run the tests.** Build with the simulator build tool (scheme Farmsy), then run `xcodebuild test … -only-testing:FarmsyTests`. Expected: the build succeeds and all tests pass. Fix any test that referenced `AppTab.shopping`.

- [ ] **Step 6: Commit** `iOS: Season tab replaces Shopping; list opens in Trips`

---

## Task 6: Android: feed model, store, counter

**Files:**
- Create:
  - `android/app/src/main/java/app/farmsy/android/core/SeasonFeed.kt`
  - `android/app/src/test/java/app/farmsy/android/core/SeasonFeedTest.kt`
- Modify:
  - `features/recipes/RecipeDetailSheet.kt` (around line 92): bump after `RECIPE_VIEWED`.
  - `core/TripStore.kt` (around line 294): bump on add.

**Interfaces:**
- Consumes: the `SeasonalItem` Kotlin class in `core/Seasons.kt` and its JSON setup (read that file first and mirror how it fetches `/api/seasons`); `Recipe` from `core/Recipes.kt`; `supabase.postgrest.rpc` as used in `core/FarmsStore.kt:291`.
- Produces:
  - `@Serializable data class SeasonFeed(week, month, hero: SeasonHero?, arriving, leaving, trending: Trending, recipes: List<Recipe>)`
  - `SeasonFeed.Companion.fallback(seasons: List<SeasonalItem>, month: Int, recipes: List<Recipe>, week: Int): SeasonFeed`
  - `object SeasonFeedStore { val feed: StateFlow<SeasonFeed?>; val failed: StateFlow<Boolean>; suspend fun load() }`
  - `object ProductInterest { enum class Kind { recipe, list }; fun countable(ids: List<String>): List<String>; fun bump(ids: List<String>, kind: Kind) }`

- [ ] **Step 1: Write the failing tests.** These are the same three cases as iOS: decode, fallback, custom not counted.

```kotlin
package app.farmsy.android.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SeasonFeedTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun item(slug: String, months: List<Int>, peak: List<Int>) = json.decodeFromString<SeasonalItem>(
        """{"slug":"$slug","nl":"$slug","en":"$slug","months":$months,"peak":$peak,"category":"produce","image":null,"storage":null,"note":null,"terms":["$slug"],"now":true}""")

    @Test fun decodesFeed() {
        val f = json.decodeFromString<SeasonFeed>("""
          {"week":51,"month":12,"hero":{"slug":"boerenkool","nl":"Boerenkool","en":"Kale","months":[11,12,1,2],"peak":[12,1],
           "category":"produce","image":"boerenkool","storage":null,"note":null,"terms":["boerenkool"],"now":true,"recipe":"stamppot"},
           "arriving":[],"leaving":[],"trending":{"source":"season","items":[]},"recipes":[]}""")
        assertEquals("boerenkool", f.hero?.slug)
        assertEquals("stamppot", f.hero?.recipe)
        assertFalse(f.trending.isInterest)
    }

    @Test fun fallbackBuildsFromSeasons() {
        val items = listOf(item("a", listOf(11, 12), listOf(12)), item("b", listOf(12, 1), listOf(12)), item("c", (1..12).toList(), listOf(12)))
        val f = SeasonFeed.fallback(items, 12, emptyList(), 0)
        assertEquals("a", f.hero?.slug)
        assertEquals(listOf("b"), f.arriving.map { it.slug })
        assertEquals(listOf("a"), f.leaving.map { it.slug })
        assertEquals(listOf("a", "b"), f.trending.items.map { it.slug }.sorted())
    }

    @Test fun customListItemsAreNotCounted() {
        assertEquals(listOf("pompoen"), ProductInterest.countable(listOf("custom:zeep", "pompoen", "Bad")))
    }
}
```

On Android `SeasonHero` is flat: it is the seasonal item fields plus `recipe`, as a data class with those fields. The UI then reads `hero.slug`. Before the hero class, check which `SeasonalItem` fields are nullable in `core/Seasons.kt`, and copy them exactly.

- [ ] **Step 2: Run and confirm failure.**

```bash
cd android && JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew -Dorg.gradle.java.home=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home testDebugUnitTest --tests '*SeasonFeedTest*'
```

Expected: compilation error.

- [ ] **Step 3: Implement `SeasonFeed.kt`.**
  - Mirror the Swift logic one for one:
    - fallback: news = `months.size < 12`; prev/next month; peak sorted by slug; rotated top 5 by week; recipes filtered by month, free first, then by nl title, take 10; hero recipe = first cook recipe whose `productIds` contains the hero slug.
    - Store: memory cache of 1 hour; on failure, `Seasons.loadIfNeeded()` and the recipes store, then fallback.
    - Counter: regex `^[a-z0-9]+(-[a-z0-9]+)*$`, distinct, sorted, take 20; skip when `BuildConfig.DEBUG`; launch on an IO scope; `supabase.postgrest.rpc("bump_product_interest", buildJsonObject { put("ids", JsonArray(ids.map(::JsonPrimitive))); put("kind", kind.name) })` with errors swallowed.
  - Match the fetch helper and coroutine scope that `core/Seasons.kt` uses (read it first).

- [ ] **Step 4: Hook the counter.**
  - In `RecipeDetailSheet.kt`, next to the `RECIPE_VIEWED` capture, add `ProductInterest.bump(recipe.productIds, ProductInterest.Kind.recipe)`.
  - In `TripStore.toggleProduct`, on the add branch, add `ProductInterest.bump(listOf(id), ProductInterest.Kind.list)`.

- [ ] **Step 5: Run the tests.** Same command as Step 2, plus `--tests '*RecipeFilterTest*'`. Expected: all pass.

- [ ] **Step 6: Commit** `Android: season feed store, fallback and interest counter`

---

## Task 7: Android: Season tab UI, tab swap, list moves to Trips

**Files:**
- Create:
  - `android/app/src/main/java/app/farmsy/android/features/season/SeasonScreen.kt`
  - `res/drawable/ic_tab_season.xml`, `res/drawable/ic_tab_season_fill.xml`
- Modify:
  - `features/main/MainScreen.kt`: the `AppTab` enum at line 140, the `when` at line 490, and the shell `openShoppingList`.
  - `features/trips/TripsScreen.kt`: open the list when asked.
  - `core/TripStore.kt`: `openListOnAppear`.
  - The four `shell.showTab(AppTab.SHOPPING)` sites: `SeasonRail.kt:292`, `ProductSheet.kt:192`, `HomeScreen.kt:286`, `FarmProductsSection.kt:123`.
  - `core/AnalyticsEvent.kt`: `SEASON_ITEM_TAPPED("season_item_tapped")`.
  - `res/values*/strings_extra.xml`: new strings.
- Delete: `features/shopping/` screens. Check for other users first.

- [ ] **Step 1: Tab swap.**
  - Change `SHOPPING(R.string.shopping, R.drawable.ic_tab_shopping, R.drawable.ic_tab_shopping_fill)` to `SEASON(R.string.season, R.drawable.ic_tab_season, R.drawable.ic_tab_season_fill)`.
  - Change `AppTab.SHOPPING -> ShoppingScreen()` to `AppTab.SEASON -> SeasonScreen()`.
  - Add the vector drawables, using the same paths as the iOS SVG: `android:pathData="M5,19c0,-8 5,-13 14,-14 0,9 -5,14 -13,14z"` and `"M5,19c3,-4 6,-7 9,-9"`. Use the stroke width, colour and viewport of `ic_tab_shopping.xml`; the fill variant sets `fillColor` on the first path.
  - The analytics tab value derives from the enum name. Check how `TAB_VIEWED` builds its value and make sure it sends `season`.

- [ ] **Step 2: Move the list to Trips.** Mirror iOS Task 5, Step 2:
  - Add `openShoppingList` to the shell actions object.
  - It sets `TripStore.openListOnAppear = true`, then opens Trips through the same auth gate.
  - `TripsScreen` opens its `ShoppingListSheet` on first composition when the flag is set, then clears the flag.
  - Replace the four call sites.

- [ ] **Step 3: Write `SeasonScreen.kt`.**
  - It has the same sections and order as iOS Task 5, Step 3, in one `LazyColumn`.
  - Rails are `LazyRow`s, reusing the product tile composable from `features/discover/SeasonRail.kt`; make it `internal` if it is private.
  - Recipe cards use `features/recipes/RecipeCard.kt`; the detail opens through `RecipeDetailSheet`, as `DiscoverScreen.kt` does.
  - Product taps call `shell.openProduct(slug)`.
  - Analytics: `SEASON_ITEM_TAPPED` with `product` and `block`.
  - Loading: `LaunchedEffect(Unit) { SeasonFeedStore.load() }`, with the skeleton and retry pattern from `RecipesScreen.kt`.

- [ ] **Step 4: Strings.** Add these keys in `values`, `values-nl`, `values-de` and `values-fr` (`strings_extra.xml`): `season`, `season_best_now`, `season_just_in`, `season_nearly_over`, `season_most_viewed`, `season_cook`, `season_all_recipes`, `season_at_farms`, `season_recipe`, `season_week` (`Week %1$d · %2$s`). Use the same texts as the iOS table.

- [ ] **Step 5: Build and run the tests.**

```bash
cd android && JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew -Dorg.gradle.java.home=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home assembleDebug testDebugUnitTest
```

Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit** `Android: Season tab replaces Shopping; list opens in Trips`

---

## Task 8: End-to-end check

- [ ] **Web:**
  - Push `feat/season-feed` and open a PR.
  - Apply 093 to production. This was already applied in Task 1 Step 2; confirm with `select to_regclass('public.product_interest_daily')`.
- [ ] **iOS simulator, against the local web:**
  - Point `Backend.webAPI` at the local dev server only if it already supports an override. Otherwise test against production after the web PR is deployed, and in the meantime check the fallback path, which is what an app sees before deploy.
  - Check that the Seizoen tab renders the header, hero, rails, trending and recipes.
  - A product tap opens `ProductSheet`.
  - "Recept" opens the detail.
  - "Alle recepten" switches tab.
  - Home "Boodschappen" opens the list in Trips.
- [ ] **Counter:** a release build is needed to bump, because DEBUG skips it. Instead, check the RPC with an anon-key `curl` against production:
  ```bash
  curl -s -X POST "$URL/rest/v1/rpc/bump_product_interest" -H "apikey: $ANON" -H "Content-Type: application/json" -d '{"ids":["pompoen"],"kind":"recipe"}'
  ```
  Then delete that test row with `psql`.
- [ ] Push `feat/season-tab`. A PR against `main` waits until PR #97 is merged, or it is stacked on `feat/glass-recipes`.
