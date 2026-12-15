# Glass menu, bending tab bar, recipe filter — design spec (2026-12-14)

Prepares the app for recipes (web branch `feat/recipes`, migration 091). Three
glass effects, taken from a reference video ("3 glass menus your app should
steal"): a frosted menu that slides over the content, a tab bar that bends
where the thumb is, and a highlight that stretches to the next segment and
snaps. iOS and Android ship together in one round.

## Decisions
- **Profile becomes the glass menu.** `ProfileScreen` as a `.large` sheet goes away. Its content moves into a drawer that slides in from the left over the current tab.
- **Recipes replaces Community as the fifth tab.** Tabs: Home · Shopping · Map · Discover · Recipes. Community moves into the menu.
- **Recipe filter = stretchy segmented control** with four segments: Nu in seizoen · Gerechten · Inmaken · Bewaren. Plain chips below it: Vegetarisch, < 30 min, and course chips (only under Gerechten).
- **Both platforms.** iOS 26 uses real Liquid Glass; iOS 17–25 and Android use a frosted fallback.

## 1. Frosted glass menu (replaces Profile)

Open: the avatar button in the Home header (`shell.openProfile()`, renamed `openMenu()`). Also an edge swipe from the left on the Home tab only (the map owns horizontal drags).

Layout, top to bottom:
- Greeting by time of day ("Goedemorgen / Goedemiddag / Goedenavond, {voornaam}"), avatar, Plus badge when active. Signed out: "Welkom bij Farmsy" + Sign in button.
- Badges row (today's contribution badges, tap opens `BadgeSheet`).
- Menu rows: Mijn trips · Community · Lidmaatschap · Taal · Toegankelijkheid · Enquête · Account (sign out, delete).
- Bottom card: Recipe of the week (Plus members) or the Plus upsell (free users, trigger `menu`).
- Version line.

Look:
- Panel width 84% of the screen, max 360pt, full height, corner radius `Radius.sheet` on the trailing edge.
- Content behind it scales to 0.94 and dims 20% ink; tap on it closes.
- Panel: iOS 26 `.glassEffect(.regular, in: shape)`; iOS 17–25 `.ultraThinMaterial` over cream at 60%. Text stays ink; check contrast over the map (busiest backdrop).
- Motion: spring (response 0.4, damping 0.85), interruptible; drag to close follows the finger. Reduce Motion: cross-fade, no scale.

Code impact:
- iOS `AppShell`: replace the `showProfile` sheet with an overlay (`GlassMenu`) in the root `ZStack`. Rows that opened sheets on top of Profile (Plus, Auth, Language, Accessibility, Survey, Badge) now present from the root, and the menu closes first, so the nested-sheet bindings `showPlusInProfile` / `showAuthInProfile` go away.
- `ProfileScreen` is reused inside `GlassMenu` (an `inDrawer` mode: greeting header, no cream background, Community row) instead of being split up. Deferred until the menu is on a device: the bottom Recipe-of-the-week/Plus card and a Mijn trips row.
- Android `MainScreen`: same overlay in the root `Box`; `ProfileScreen` sheet removed.
- Analytics: `menu_opened` with `source` (avatar, swipe). Keep `tab_viewed`.

## 2. Bending tab bar

Tabs: `home, shopping, map, discover, recipes`. New glyph pair `tab-recipes` / `tab-recipes-fill` (iOS asset catalog) and `ic_tab_recipes` / `ic_tab_recipes_fill` (Android), same outline/solid style as the other four. Proposal: a bowl with a spoon.

Behaviour (both platforms):
- Touch down on the pill: a glass lens (one tab wide, slightly taller than the pill) appears under the thumb, the icon under it scales to 1.2.
- Drag along the pill: the lens follows the finger, the pill bulges a little where the lens is, the icon under the lens previews.
- Lift: selects the tab under the lens, lens springs onto the selected tab and settles, haptic tap.
- Plain tap: same, without the drag phase.

Per platform:
- iOS 26: the pill uses `.glassEffect(.regular.interactive(), in: Capsule())`; the lens is a second glass shape in the same `GlassEffectContainer` so the two merge (that merge is the "bend"). `matchedGeometryEffect` moves the lens between tabs.
- iOS 17–25: pill on `.regularMaterial`; lens is a white capsule at 70% with a soft shadow; the pill does not bulge, the lens scales 1.0 → 1.08 under the finger.
- Android: Compose cannot blur what is behind a view (`RenderEffect` blurs the view's own content), so the pill is translucent cream (78% on API 31+, 92% below) with a light rim. Add the Haze library only if that reads flat on a device. Lens = animated offset + scale, no bulge.
- Reduce Motion / Reduce Transparency: no lens animation, solid surface pill, as today.

Community tab removal: `AppTab.community` and Android `AppTab.COMMUNITY` go; `CommunityScreen` opens from the menu row. Existing `tab_viewed` values stay valid for the other four.

## 3. Recipes tab and stretchy filter

Screen: large header "Recepten", the stretchy segmented control, chip row, then a grid of recipe cards (photo, title, minutes, veg mark, lock for non-free recipes when not Plus).

Segments and data (`recipes` table, 091):
| Segment | Query |
|---|---|
| Nu in seizoen (default) | `kind = 'dish'` and current month in `months` |
| Gerechten | `kind = 'dish'` |
| Inmaken | `kind = 'preserve'` |
| Bewaren | `kind = 'storage'` |

Chips (combine with AND): Vegetarisch (`vegetarian`), < 30 min (`minutes < 30`), course (`soup, main, salad_side, breakfast_lunch, sweet, leftover`; only shown under Nu in seizoen and Gerechten).

Stretchy highlight behaviour:
- On tap of another segment, the highlight's leading or trailing edge first stretches to cover both the old and the new segment (about 60% of the duration), then the far edge snaps in with a small overshoot.
- Drag on the control hops the highlight segment by segment under the finger (each hop stretches and snaps).
- iOS: highlight is a capsule whose `x` and `width` animate separately (edge toward the target with a fast spring, the trailing edge with a slower spring); ink fill on all versions (white labels need the contrast); the control's track is glass. Android: same with two `animateDpAsState` values.
- Selected label: ink on the highlight; unselected: `inkMuted`.

Access: free users see all cards; `is_free` recipes open, others show the lock and open Plus with trigger `recipe`. Recipes are the Pro feature (pivot 14 Dec 2026).

## Dependencies and open items
- Recipes need a read path for the app (table or API). Migration 091 is not applied yet; the screen can be built against fixtures first.
- Recipe photos: `image_path` is empty for most drafts; cards need a fallback (product image or emoji tile, as `ProductImage` does).
- Recipe tab glyph to be drawn.
- Device check on iPhone (iOS 26 and an iOS 17/18 device) and an Android phone on API 31+ and below.

## Out of scope
- Recipe detail screen design (follows in its own spec).
- Changes to Community itself.
