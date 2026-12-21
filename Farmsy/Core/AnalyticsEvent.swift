import Foundation

// Every product event the app sends to PostHog, with its property keys and the
// closed set of values those properties may take.
//
// This is THE place event names are spelled. Never a string literal at a call
// site: `Observability.capture` only accepts an `AnalyticsEvent`, so a typo cannot
// quietly create a fourteenth event. The Android twin is
// android/.../core/AnalyticsEvent.kt, kept in the same order, and
// scripts/analytics-parity.sh diffs the two — that diff is the acceptance test.
//
// The web fires the same names (P0-2), so PostHog can follow one person from a
// web signup to an app purchase.
//
// Privacy: no email, name, coordinates or search text goes into any property.
// osm_id identifies a farm, not a person.

/// Event names, as PostHog shows them.
enum AnalyticsEvent: String, CaseIterable {
    case appOpened = "app_opened"
    case onboardingStepCompleted = "onboarding_step_completed"
    case onboardingSkipped = "onboarding_skipped"
    case signupCompleted = "signup_completed"
    case farmOpened = "farm_opened"
    case farmSaved = "farm_saved"
    case filtersOpened = "filters_opened"
    case proFilterTapped = "pro_filter_tapped"
    case paywallViewed = "paywall_viewed"
    case planTapped = "plan_tapped"
    /// A plan card tapped on the Plus sheet, before any purchase — `plan` is
    /// free, yearly or lifetime. Says whether people pick the free card to leave.
    case planSelected = "plan_selected"
    case purchaseCompleted = "purchase_completed"
    case purchaseFailed = "purchase_failed"
    case restoreTapped = "restore_tapped"
    // The four outcome events — did the farm open lead to a real intent? They fire
    // on the TAP, not a result: the OS is already taking the user to Maps, the
    // dialler or a browser and this screen is about to go, so the capture is queued
    // before the hand-off. No membership check on any of them — a free visitor
    // driving out to a farm shop is the product working, and gating them would
    // measure a different question.
    case farmDirections = "farm_directions"
    case farmCalled = "farm_called"
    case farmWebsite = "farm_website"
    case routePlanned = "route_planned"
    /// Which of the five tabs is on screen. Once per selection change and once
    /// for the initial tab — never per re-render.
    case tabViewed = "tab_viewed"
    /// An item joined `wantedProducts`. Fired by TripStore itself, so no call
    /// site can forget; `source` says which surface added it.
    case shoppingItemAdded = "shopping_item_added"
    /// The sign-in sheet opened because a signed-out person asked for something
    /// that needs an account. `trigger` names what they asked for.
    case authPrompted = "auth_prompted"
    /// A farm page link (universal link) opened the app on that farm. `farm` is
    /// the osm_id, `source` the link's utm_source ("qr", "web") or "link".
    case appOpenedFromLink = "app_opened_from_link"
    /// Android only: the Play Install Referrer on the first start. Spelled here
    /// too so the two constants files stay in parity.
    case installReferrer = "install_referrer"
    /// The glass menu opened. `source` says whether it came from the avatar or a swipe.
    case menuOpened = "menu_opened"
    /// A recipe detail opened. `locked` says whether the method was hidden.
    case recipeViewed = "recipe_viewed"
    /// Something on the Season tab was tapped: `product` (product or recipe slug) and `block`.
    case seasonItemTapped = "season_item_tapped"
    /// The weekly "in season now" local notification was queued. `product` is the slug.
    case seasonNotificationScheduled = "season_notification_scheduled"
    /// That notification was tapped. `product` is the slug.
    case seasonNotificationOpened = "season_notification_opened"
}

/// Property keys.
enum AnalyticsProp {
    static let step = "step"
    static let method = "method"
    static let osmId = "osm_id"
    static let source = "source"
    static let filter = "filter"
    static let trigger = "trigger"
    static let plan = "plan"
    static let store = "store"
    static let reason = "reason"
    /// `route_planned`: how many farms the corridor found, and the radius it used.
    static let count = "count"
    static let radiusKm = "radius_km"
    /// `tab_viewed`: the AppTab rawValue.
    static let tab = "tab"
    /// `shopping_item_added`: the item id, or "custom" for anything typed.
    static let item = "item"
    /// `app_opened_from_link` / `install_referrer`: the farm's osm_id and the
    /// campaign fields of the link that brought the person in.
    static let farm = "farm"
    static let campaign = "campaign"
    static let medium = "medium"
    /// `recipe_viewed`: the recipe slug, and whether the method was locked.
    static let recipe = "recipe"
    static let locked = "locked"
    /// `season_item_tapped`: the slug, and which block of the Season tab.
    static let product = "product"
    static let block = "block"
    // On every event, added by Observability.capture.
    static let isMember = "is_member"
    static let platform = "platform"
    static let appVersion = "app_version"
    /// Which paywall design was on screen, so one change at a time can be compared.
    static let variant = "variant"
}

/// Closed value sets. A property that takes one of these is passed the rawValue,
/// never free text — free text that varies by language would split one thing
/// into four buckets that never add up.
enum AnalyticsValue {
    /// `source` on farm_opened: where the farm card was opened from. This is the
    /// property that says whether the map or the feed sells memberships.
    enum Source: String {
        case mapPin = "map_pin"
        case whatsNew = "whats_new"
        case discover = "discover"
        case trips = "trips"
        case saved = "saved"
        case search = "search"
        case deepLink = "deep_link"
        case onboarding = "onboarding"
    }

    /// `trigger` on paywall_viewed: what put the purchase sheet on screen.
    ///
    /// Every entry point passes one to `shell.openPlus(_:)`, and the Plus sheet
    /// itself reports the view when it appears — so the event fires once per
    /// paywall actually shown, never on a signed-out tap that ends in the sign-in
    /// sheet, and no entry point can forget to report.
    enum Trigger: String {
        case filterRow = "filter_row"
        case farmDetail = "farm_detail"
        case shoppingSample = "shopping_sample"
        case routePreview = "route_preview"
        case homeCard = "home_card"
        /// The "Upgrade to Farmsy Plus" row under Home's greeting.
        case homeRow = "home_row"
        case profile = "profile"
        /// `auth_prompted` only: the trip planner and "Restore purchases".
        case trips = "trips"
        case restore = "restore"
        /// The recipes tab.
        case recipe = "recipe"
        /// The glass menu.
        case menu = "menu"
    }

    /// `source` on menu_opened: which gesture or control opened the glass menu.
    enum MenuSource: String {
        case avatar = "avatar"
        case swipe = "swipe"
    }

    /// `source` on shopping_item_added: which surface put the item on the list.
    enum ListSource: String {
        case picker = "picker"
        case typed = "typed"
        case farmDetail = "farm_detail"
        case onboarding = "onboarding"
        /// The Discover tab: a product sheet or a season card.
        case discover = "discover"
    }

    /// `filter` on pro_filter_tapped for the three time filters. The two axis
    /// groups pass their FarmAxis id through as-is.
    enum Filter {
        static let openNow = "open_now"
        static let openSaturday = "open_saturday"
        static let openSunday = "open_sunday"
    }

    /// `plan` on plan_tapped and purchase_completed; plan_selected adds `free`.
    enum Plan: String {
        case yearly = "yearly"
        /// The yearly plan without a free trial, at a lower price.
        case yearlyNoTrial = "yearly_no_trial"
        case lifetime = "lifetime"
        case free = "free"
    }

    /// `variant` on the paywall events. Change it with every paywall change, so
    /// PostHog can put the old and the new side by side. No framework: one string.
    static let paywallVariant = "v3-solid-pumpkin"

    /// `store` on purchase_completed.
    enum Store: String {
        case appStore = "app_store"
        case playStore = "play_store"
    }

    /// `reason` on purchase_failed. A short code, never the store's localized
    /// message.
    enum Reason: String {
        case cancelled = "cancelled"
        case network = "network"
        case productUnavailable = "product_unavailable"
        case storeError = "store_error"
    }

    /// `method` on signup_completed. Email is the only way in today.
    enum Method: String {
        case email = "email"
    }
}
