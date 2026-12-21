package app.farmsy.android.core

// Every product event the app sends to PostHog, with its property keys and the
// closed set of values those properties may take.
//
// This is THE place event names are spelled. Never a string literal at a call
// site: `Observability.capture` only accepts an `AnalyticsEvent`, so a typo cannot
// quietly create a fourteenth event. The iOS twin is Farmsy/Core/AnalyticsEvent.swift,
// kept in the same order, and scripts/analytics-parity.sh diffs the two — that
// diff is the acceptance test.
//
// The web fires the same names (P0-2), so PostHog can follow one person from a
// web signup to an app purchase.
//
// Privacy: no email, name, coordinates or search text goes into any property.
// osm_id identifies a farm, not a person.

/// Event names, as PostHog shows them.
enum class AnalyticsEvent(val key: String) {
    APP_OPENED("app_opened"),
    ONBOARDING_STEP_COMPLETED("onboarding_step_completed"),
    ONBOARDING_SKIPPED("onboarding_skipped"),
    SIGNUP_COMPLETED("signup_completed"),
    FARM_OPENED("farm_opened"),
    FARM_SAVED("farm_saved"),
    FILTERS_OPENED("filters_opened"),
    PRO_FILTER_TAPPED("pro_filter_tapped"),
    PAYWALL_VIEWED("paywall_viewed"),
    PLAN_TAPPED("plan_tapped"),
    /** A plan card tapped on the Plus sheet, before any purchase. */
    PLAN_SELECTED("plan_selected"),
    PURCHASE_COMPLETED("purchase_completed"),
    PURCHASE_FAILED("purchase_failed"),
    RESTORE_TAPPED("restore_tapped"),
    // The four outcome events — did the farm open lead to a real intent? They fire
    // on the TAP, not a result: the OS is already taking the user to Maps, the
    // dialler or a browser and this screen is about to go, so the capture is queued
    // before the hand-off. No membership check on any of them — a free visitor
    // driving out to a farm shop is the product working, and gating them would
    // measure a different question.
    FARM_DIRECTIONS("farm_directions"),
    FARM_CALLED("farm_called"),
    FARM_WEBSITE("farm_website"),
    ROUTE_PLANNED("route_planned"),
    /// Which of the five tabs is on screen. Once per selection change and once
    /// for the initial tab — never per recomposition.
    TAB_VIEWED("tab_viewed"),
    /// An item joined `wantedProducts`. Fired by TripStore itself, so no call
    /// site can forget; `source` says which surface added it.
    SHOPPING_ITEM_ADDED("shopping_item_added"),
    /// The sign-in sheet opened because a signed-out person asked for something
    /// that needs an account. `trigger` names what they asked for.
    AUTH_PROMPTED("auth_prompted"),
    /// A farm page link (App Link) opened the app on that farm. `farm` is the
    /// osm_id, `source` the link's utm_source ("qr", "web") or "link".
    APP_OPENED_FROM_LINK("app_opened_from_link"),
    /// The Play Install Referrer on the first start: `campaign`, `medium`, `farm`.
    INSTALL_REFERRER("install_referrer"),
    /** The glass menu opened. `source` says whether it came from the avatar or a swipe. */
    MENU_OPENED("menu_opened"),
    /** A recipe detail opened. `locked` says whether the method was hidden. */
    RECIPE_VIEWED("recipe_viewed"),
    /** Something on the Season tab was tapped: `product` (product or recipe slug) and `block`. */
    SEASON_ITEM_TAPPED("season_item_tapped"),
    /** The weekly "in season now" local notification was armed. `product` is the slug. */
    SEASON_NOTIFICATION_SCHEDULED("season_notification_scheduled"),
    /** That notification was tapped. `product` is the slug. */
    SEASON_NOTIFICATION_OPENED("season_notification_opened"),
}

/// Property keys.
object AnalyticsProp {
    const val STEP = "step"
    const val METHOD = "method"
    const val OSM_ID = "osm_id"
    const val SOURCE = "source"
    const val FILTER = "filter"
    const val TRIGGER = "trigger"
    const val PLAN = "plan"
    const val STORE = "store"
    const val REASON = "reason"
    /// `route_planned`: how many farms the corridor found, and the radius it used.
    const val COUNT = "count"
    const val RADIUS_KM = "radius_km"
    /// `tab_viewed`: the AppTab name, lowercased.
    const val TAB = "tab"
    /// `shopping_item_added`: the item id, or "custom" for anything typed.
    const val ITEM = "item"
    /// `app_opened_from_link` / `install_referrer`: the farm's osm_id and the
    /// campaign fields of the link that brought the person in.
    const val FARM = "farm"
    const val CAMPAIGN = "campaign"
    const val MEDIUM = "medium"
    /** `recipe_viewed`: the recipe slug, and whether the method was locked. */
    const val RECIPE = "recipe"
    const val LOCKED = "locked"
    /** `season_item_tapped`: the slug, and which block of the Season tab. */
    const val PRODUCT = "product"
    const val BLOCK = "block"
    // On every event, added by Observability.capture.
    const val IS_MEMBER = "is_member"
    const val PLATFORM = "platform"
    const val APP_VERSION = "app_version"
    /// Which paywall design was on screen, so one change at a time can be compared.
    const val VARIANT = "variant"
}

/// Closed value sets. A property that takes one of these is passed the key,
/// never free text — free text that varies by language would split one thing
/// into four buckets that never add up.
object AnalyticsValue {
    /// `source` on farm_opened: where the farm card was opened from. This is the
    /// property that says whether the map or the feed sells memberships.
    enum class Source(val key: String) {
        MAP_PIN("map_pin"),
        WHATS_NEW("whats_new"),
        DISCOVER("discover"),
        TRIPS("trips"),
        SAVED("saved"),
        SEARCH("search"),
        DEEP_LINK("deep_link"),
        ONBOARDING("onboarding"),
    }

    /// `trigger` on paywall_viewed: what put the purchase sheet on screen.
    ///
    /// Every entry point passes one to `shell.openPlus(...)`, and the Plus sheet
    /// itself reports the view when it appears — so the event fires once per
    /// paywall actually shown, never on a signed-out tap that ends in the sign-in
    /// sheet, and no entry point can forget to report.
    enum class Trigger(val key: String) {
        FILTER_ROW("filter_row"),
        FARM_DETAIL("farm_detail"),
        SHOPPING_SAMPLE("shopping_sample"),
        ROUTE_PREVIEW("route_preview"),
        HOME_CARD("home_card"),
        /// The "Upgrade to Farmsy Plus" row under Home's greeting.
        HOME_ROW("home_row"),
        PROFILE("profile"),
        /// `auth_prompted` only: the trip planner and "Restore purchases".
        TRIPS("trips"),
        RESTORE("restore"),
        /** The recipes tab. */
        RECIPE("recipe"),
        /** The glass menu. */
        MENU("menu"),
    }

    /** `source` on menu_opened: which gesture or control opened the glass menu. */
    enum class MenuSource(val key: String) {
        AVATAR("avatar"),
        SWIPE("swipe"),
    }

    /// `source` on shopping_item_added: which surface put the item on the list.
    enum class ListSource(val key: String) {
        PICKER("picker"),
        TYPED("typed"),
        FARM_DETAIL("farm_detail"),
        ONBOARDING("onboarding"),
        /// The Discover tab: a product sheet or a season card.
        DISCOVER("discover"),
    }

    /// `filter` on pro_filter_tapped for the three time filters. The two axis
    /// groups pass their FarmAxis id through as-is.
    object Filter {
        const val OPEN_NOW = "open_now"
        const val OPEN_SATURDAY = "open_saturday"
        const val OPEN_SUNDAY = "open_sunday"
    }

    /// `plan` on plan_tapped and purchase_completed.
    /// `variant` on the paywall events. Change it with every paywall change, so
    /// PostHog can put the old and the new side by side. No framework: one string.
    const val PAYWALL_VARIANT = "v3-solid-pumpkin"

    enum class Plan(val key: String) {
        YEARLY("yearly"),
        /// The yearly plan without a free trial, at a lower price.
        YEARLY_NO_TRIAL("yearly_no_trial"),
        LIFETIME("lifetime"),
        FREE("free"),
    }

    /// `store` on purchase_completed.
    enum class Store(val key: String) {
        APP_STORE("app_store"),
        PLAY_STORE("play_store"),
    }

    /// `reason` on purchase_failed. A short code, never the store's localized
    /// message.
    enum class Reason(val key: String) {
        CANCELLED("cancelled"),
        NETWORK("network"),
        PRODUCT_UNAVAILABLE("product_unavailable"),
        STORE_ERROR("store_error"),
    }

    /// `method` on signup_completed. Email is the only way in today.
    enum class Method(val key: String) {
        EMAIL("email"),
    }
}
