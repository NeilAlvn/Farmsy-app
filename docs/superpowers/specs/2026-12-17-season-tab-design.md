# Season tab (replaces Shopping)

Date: 17 Dec 2026. Branch: `feat/season-tab` (app, cut from `feat/glass-recipes`). Web work goes on its own branch in farmsy-web.

## Goal

The Shopping tab becomes **Seizoen**: what is good right now, what people look at this week, and what to cook with it. It must fill itself every week without editorial work. Later each product gets an "Order from the farmer" button and the tab becomes the ordering tab; nothing in this design blocks that.

Decided with Luuk on 17 Dec 2026:
- The tab combines a season feed with trending.
- Trending uses option B: the season fills the row now, and a real interest counter takes over once there is enough data.
- Nearby news is left out until farmers post.

## Why the data looks like this

The production numbers for the last 30 days were:
- 0 farmer or visitor posts (`farm_pings`).
- 4 status reports.
- 0 product alerts.
- 2 new farms.
- 66 saved farms.

Search text is deliberately not sent to PostHog. So there is no usable "trending" signal today. Two sources are always full:
- The season calendar (`/api/seasons`, 57 products with months and peak months).
- The 1106 recipes, which have photos and months.

The design leans on those two, and starts counting interest now so real trending can take over later.

Product ids line up. `recipe_ingredients.product_id` uses the 57 season slugs plus 21 all-year farm categories (`milk`, `cheese`, `eggs`, …). The shopping list uses shopping-item ids. `ProductSheet` already resolves both.

## Part 1: interest counter (web, Supabase)

### Migration `093_product_interest.sql`

```sql
create table public.product_interest_daily (
  product_id text not null check (product_id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  day        date not null default (now() at time zone 'Europe/Amsterdam')::date,
  kind       text not null check (kind in ('recipe', 'list')),
  n          int  not null default 0,
  primary key (product_id, day, kind)
);
alter table public.product_interest_daily enable row level security;
-- No policies: nobody reads or writes the table directly.
```

The table also gets a function `bump_product_interest(ids text[], kind text)`:
- It is `security definer` and granted to `anon` and `authenticated`.
- It takes at most 20 distinct ids per call and ignores the rest.
- It drops ids that fail the slug check.
- It upserts `n = n + 1` per id for today.
- It returns nothing.

Privacy: the table stores no user id, location or free text. Custom shopping items (`custom:` prefix) are never sent.

Abuse: anyone can inflate a count. That is acceptable for a "most viewed" row:
- The cap of 20 ids keeps one call small.
- The threshold below keeps noise from showing.

If it becomes a problem, add a per-IP rate limit in the endpoint. It is not needed now.

### Endpoint `GET /api/season-feed`

Web route, `revalidate = 3600`, with `Cache-Control: public, max-age=3600, stale-while-revalidate=86400`. There is one response for everyone, without location.

```jsonc
{
  "week": 51, "month": 12,
  "hero":     { "slug": "boerenkool", "nl": "...", "en": "...", "image": "...", "note": {...}, "recipe": "<slug>|null" },
  "arriving": [ /* season items whose first month is this month */ ],
  "leaving":  [ /* season items whose last month is this month */ ],
  "trending": { "source": "interest" | "season", "items": [ /* up to 5 */ ] },
  "recipes":  [ /* up to 10 recipe summaries of this month, the free one first */ ]
}
```

- **Items** use the same shape as `/api/seasons` items, so the apps reuse their `SeasonalItem` decoder.
- **hero:** the product at peak this month with the most interest in the last 7 days. With no interest data, pick by week number from the peak items, so the hero still changes every week.
- **hero.recipe:** the published recipe of this month that uses the hero product. Prefer the free one; otherwise take the first by title.
- **arriving / leaving:** these follow the month wrap. A season of 11, 12, 1, 2 starts in 11 and ends in 2. Items available all year are excluded.
- **trending.source = "interest"** only when, over the last 7 days, the total `n` is at least 20 and at least 5 products have interest. It then returns the top 5 by summed `n`. Otherwise `"season"` returns the 5 peak items of this month, rotated by week. Counts are never sent.
- **recipes:** published recipes whose `months` contain this month. Each one has the same fields the apps' recipe list query selects (`id, slug, kind, course, vegetarian, months, is_free, title, minutes, image_path, recipe_ingredients(product_id)`), so the existing `Recipe` decoder reads them.

The server reads the counter with the service role. The anon key never reads it.

## Part 2: the screen (iOS + Android, same layout)

The tab **"Seizoen"** takes the Shopping slot, with a leaf icon. `AppTab.shopping` becomes `.season`.

Top to bottom:
1. **Header:** "Seizoen", then "Week 51 · december".
2. **Hero card:**
   - The product photo, its name, the label "Nu op z'n best" and the season note.
   - The button "Bij boeren in de buurt" opens the map filtered on that product. It uses the same terms as the Discover season tiles.
   - The button "Recept" opens `RecipeDetailView` when `hero.recipe` is set. It is hidden otherwise.
3. **"Net binnen"** and **"Bijna voorbij":**
   - Two horizontal rails of product tiles (photo and name), reusing the Discover `SeasonRail` tile.
   - A rail with no items is hidden.
4. **"Veel bekeken deze week":**
   - A numbered top 5 with a small photo and the name. No counts are shown.
   - When `trending.source == "season"` the title reads **"Nu op z'n best"** instead. Same layout.
5. **"Koken met wat er nu is":**
   - Recipe cards (`RecipeCard`, card-size photo), the free one first.
   - The trailing link "Alle recepten" switches to the Recipes tab.

**Tapping any product** opens the existing `ProductSheet` with that slug. The sheet already has "find it nearby" and "put it on the list". Nothing new is built for it.

**Access:** the tab is free. Recipes keep their existing lock.

### Shopping list moves out

`ShoppingScreen` and `LockedSample` are removed. The list already lives in Trips:
- `ShoppingListSheet` and `TripStore.wantedProducts` stay unchanged.
- The Home "Te koop in de buurt → Boodschappen" link opens Trips with `ShoppingListSheet` instead of switching tab.
- Every other `AppTab.shopping` reference moves to `.season` or to the Trips sheet.

No stored data changes, so existing lists stay.

### Counting interest from the app

Counting is fire-and-forget: errors are ignored, and nothing is counted in DEBUG builds.
- **Recipe viewed:** where `recipe_viewed` is captured (once per open), call the counter with the recipe's `productIds`, kind `recipe`.
- **List add:** in `TripStore.toggleProduct`, on the add branch only, call it with the id, kind `list`. Custom items are skipped.

The call is an RPC with the anon key through the existing Supabase client, on both platforms.

### Loading and failure

- The app fetches the feed on tab appear, at most once an hour (memory cache).
- **If the feed fails:** build the screen from `SeasonsStore`, which is already loaded for Home and Discover.
  - **hero:** first peak item.
  - **arriving / leaving:** computed locally.
  - **trending:** season source.
  - **recipes:** from the recipes store if loaded, else the section is hidden.
- There is no error screen unless both the feed and the seasons store fail. Then the existing retry state is shown.

### Analytics

- New event `season_item_tapped`:
  - `product`: slug.
  - `block`: `hero | arriving | leaving | trending | recipes`.
- For recipes, `product` holds the recipe slug.
- `tab_viewed` with the new tab value `season` replaces `shopping`.

### Strings

New keys in nl/en/de/fr on both platforms:
- "Seizoen"
- "Week %lld · %@"
- "Nu op z'n best"
- "Net binnen"
- "Bijna voorbij"
- "Veel bekeken deze week"
- "Koken met wat er nu is"
- "Alle recepten"
- "Bij boeren in de buurt"
- "Recept"

## Not in this version

- **Nearby news** (farmer posts, new farms near you). There is nothing to show yet. When it comes, it is a block between 4 and 5, with location passed as a query on a separate endpoint so the shared feed stays cacheable.
- **"Bestel bij de boer"** button per product (needs farmers on board).
- Counting from saved farms, map filters or searches.
- Per-province trending.
- The Discover season rail stays as it is. Seizoen is "this week"; Discover is the reference.

## Release order

1. Web: migration 093, `/api/season-feed`, deployed.
2. App: iOS and Android in the same release. An app without the feed still works through the `SeasonsStore` fallback, so the order is safe either way.

## Testing

- **Web unit tests** (`node --test`):
  - arriving/leaving across the year wrap.
  - Hero rotation by week.
  - Trending threshold (19 vs 20 total; 4 vs 5 products).
  - Free recipe first.
- **SQL:**
  - `bump_product_interest` ignores more than 20 ids and bad slugs.
  - Two calls give `n = 2`.
  - The anon key cannot select from the table.
- **App unit tests** (iOS `FarmsyTests`, Android `test`):
  - Feed decoding.
  - Fallback from `SeasonsStore`.
  - Trending title switches on `source`.
  - Custom list items are not counted.
- **Simulator:**
  - The tab renders with the live feed.
  - Tapping a product opens `ProductSheet`.
  - "Recept" opens the detail.
  - "Alle recepten" switches tab.
  - The Home shopping link opens the list in Trips.
