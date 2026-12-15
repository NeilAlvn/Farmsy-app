# Glass menu + recipes: open checks before release

Branch feat/glass-recipes. Code reviewed per task and as a whole branch; these items were not verified at runtime.

## Release gate
- The Recipes tab replaces Community. Before an app release from main: migration 091 applied, recipes published (`published_at` set).
- The recipe list is paged (1000 rows per request) because Supabase `max_rows` is 1000 and there are about 1100 recipes; keep it paged on both platforms.
- In `Farmsy/Core/Access.swift` set the `#else` value to true; in `android/app/src/main/java/app/farmsy/android/core/Access.kt` replace `BuildConfig.DEBUG` with `true`. Flip iOS, Android and the web free tier in the same release. Until then routes, alerts and live availability are Plus-only in release.

## Device checks (need 091 applied and recipes published)
- iOS: Plus sheet recipe copy, Shopping route button, Map confirmed chip on screen.
- iOS + Android: recipe detail screen (locked and unlocked, recipe_viewed fires once).
- iOS + Android: signed-out sign-in from a recipe's Plus sheet.
- iOS + Android: Discover recipe of the month card, "More from the season" rail, counter card, MonthSheet "Cook this season", per-tile recipe counts.
- Android: Shopping route button, Map chip and Plus sheet copy on screen.
- iOS: stretchy filter (near edge leads), recipe grid / empty / lock / failure states, "Nu in seizoen" width in its segment.
- iOS: Reduce Motion, Reduce Transparency, mid-drag lens, VoiceOver (tab bar, modal drawer), programmatic tab animation.
- iOS: Trips sheet at half height, tap avatar: Trips closes, menu opens, Community opens from the menu. Farm tap from Community. Discover "See all".
- iOS 17–25 fallback (no Liquid Glass) is build-verified only. iOS 26 "bend" (GlassEffectContainer) not added yet.
- Android: recipe grid and lock badge, tab pill translucency (0.78) over Home, TalkBack, "Remove animations" on, drawer below API 31 (solid panel), opening the menu while a farm card or Trips is up.

## Deferred minors (from reviews)
- Recipe `Kind` decode fails on an unknown kind; ship the app before the web adds one.
- "\(m) min" / "$it min" not localized.
- Segmented control: Text + tap gesture instead of Button, fixed 14pt font (Dynamic Type), no outline under Reduce Transparency.
- Tab bar: no cancel when the finger leaves the pill; hovered icon not filled on iOS.
- Drawer drag reset snaps on iOS; Android reduce-motion logic duplicated in AccessibilitySheet.kt and FeedCards.kt.
- `openProfile` / `showProfile` still named after Profile (spec suggested openMenu).
