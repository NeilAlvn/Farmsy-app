import SwiftUI

/// Five tabs, one floating pill: Home · Season · Map · Discover · Recipes.
/// The menu drawer opens from the Home header avatar (Community lives in it). Sheets that any tab can raise — the farm
/// card, sign-in, the trip planner, the membership sheet — live here once, and
/// screens reach them through `ShellActions` in the environment.
enum AppTab: String, CaseIterable, Identifiable {
    case home, season, map, discover, recipes
    var id: String { rawValue }

    var title: String {
        switch self {
        case .home: String(localized: "Home")
        case .season: String(localized: "Season")
        case .map: String(localized: "Map")
        case .discover: String(localized: "Discover")
        case .recipes: String(localized: "Recipes")
        }
    }

    /// Farmsy's own glyphs (Assets.xcassets/Tabs): a farmhouse, a basket, a
    /// folded map, a seedling, a bowl. Outline at rest, solid when selected.
    var icon: String { "tab-" + rawValue }
    var filledIcon: String { icon + "-fill" }
}

/// What a screen can ask the shell to do.
struct ShellActions {
    var openFarm: (FarmPin) -> Void = { _ in }
    var showTab: (AppTab) -> Void = { _ in }
    var openTrips: () -> Void = {}
    var openProfile: () -> Void = {}
    /// Closes the menu and opens Community as a root sheet.
    var openCommunity: () -> Void = {}
    /// Opens the one Plus sheet, saying what asked for it. The sheet reports
    /// `paywall_viewed` with that trigger when it appears, so a call site can
    /// neither forget to report nor report a paywall that never showed.
    var openPlus: (AnalyticsValue.Trigger) -> Void = { _ in }
    /// A product page, by shopping id or seasonal slug.
    var openProduct: (String) -> Void = { _ in }
    /// The shopping list, which lives in the trip planner.
    var openShoppingList: () -> Void = {}
}

private struct ShellActionsKey: EnvironmentKey {
    static let defaultValue = ShellActions()
}

extension EnvironmentValues {
    var shell: ShellActions {
        get { self[ShellActionsKey.self] }
        set { self[ShellActionsKey.self] = newValue }
    }
}

struct ProductRoute: Identifiable { let slug: String; var id: String { slug } }

struct AppShell: View {
    /// Set right after onboarding: open the map on this farm, card up, so the
    /// first session ends one tap from Directions.
    var landingFarm: FarmPin? = nil

    @Environment(SessionStore.self) private var session
    @Environment(FarmsStore.self) private var farms
    @Environment(TripStore.self) private var trip
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var tab: AppTab = .home
    @State private var push = PushRegistrar.shared
    @State private var links = FarmLinkInbox.shared
    /// The open farm. A bound value (not a `.sheet(item:)`) so tapping another pin
    /// swaps the card's contents in place rather than dismissing and re-presenting.
    @State private var selectedPin: FarmPin?
    @State private var showAuth = false
    @State private var showProfile = false
    @State private var showTrips = false
    @State private var showCommunity = false
    /// What a Community sheet action asked for; runs once the sheet is gone,
    /// because a second presentation requested while it is up is dropped.
    @State private var afterCommunity: (() -> Void)?
    @State private var showPlus = false
    /// What asked for the Plus sheet — read once by the sheet itself, in
    /// `onAppear`, so `paywall_viewed` fires exactly once per presentation.
    /// Set whenever Plus is asked for; signed-out people see the sheet too and
    /// are asked to sign in at the plan tap (Task 3, conversion fixes).
    @State private var plusTrigger: AnalyticsValue.Trigger?
    @State private var productSlug: ProductRoute?
    @State private var tripDetent: PresentationDetent = .fraction(0.92)
    /// The card opens at half and can be dragged to peek or full.
    @State private var farmDetent: PresentationDetent = .fraction(0.55)
    /// A pin the map should fly to (set when a farm is opened from another tab).
    @State private var flyTarget: FarmPin?

    private var actions: ShellActions {
        ShellActions(
            openFarm: { openFarm($0, source: .whatsNew) },
            showTab: { tab = $0 },
            openTrips: { requireAuth(.trips) { showTrips = true } },
            openProfile: {
                closeRootSheets()
                showProfile = true
                Observability.capture(.menuOpened, [AnalyticsProp.source: AnalyticsValue.MenuSource.avatar.rawValue])
            },
            openCommunity: { closeRootSheets(); showProfile = false; showCommunity = true },
            openPlus: { trigger in plusTrigger = trigger; showPlus = true },
            openProduct: { productSlug = ProductRoute(slug: $0) },
            openShoppingList: { trip.openListOnAppear = true; requireAuth(.trips) { showTrips = true } })
    }

    /// The shell actions as Community sees them: anything that presents or
    /// navigates waits for the sheet to close first.
    private var communityActions: ShellActions {
        var a = actions
        a.showTab = { t in afterCommunity = { tab = t }; showCommunity = false }
        a.openPlus = { trigger in afterCommunity = { plusTrigger = trigger; showPlus = true }; showCommunity = false }
        return a
    }

    /// The frontmost surface, for `$screen` and the `$screen_name` on rage clicks.
    /// Sheets nested inside these (the farm card's photo viewer, Profile's
    /// pages) report as their host.
    private var screenName: String {
        if showPlus { return "plus" }
        if showAuth { return "auth" }
        if productSlug != nil { return "product" }
        if showCommunity { return "community" }
        if selectedPin != nil { return "farm_detail" }
        if showTrips { return "trips" }
        if showProfile { return "menu" }
        return tab.rawValue
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            ZStack(alignment: .bottom) {
            // A TabView with its own bar hidden: each tab keeps its scroll position,
            // camera and loaded state across switches, which a `switch` would drop.
            // iOS 26 draws its glass tab bar unless every tab's own content
            // hides it; the modifier on the TabView alone left a blank slab
            // behind our pill.
            TabView(selection: $tab) {
                HomeScreen().tag(AppTab.home).toolbar(.hidden, for: .tabBar)
                    .simultaneousGesture(DragGesture(minimumDistance: 20).onEnded { g in
                        if g.startLocation.x < 24, g.translation.width > 60, g.translation.width > abs(g.translation.height) {
                            closeRootSheets()
                            showProfile = true
                            Observability.capture(.menuOpened, [AnalyticsProp.source: AnalyticsValue.MenuSource.swipe.rawValue])
                        }
                    })
                SeasonScreen().tag(AppTab.season).toolbar(.hidden, for: .tabBar)
                MapScreen(onOpenFarm: { openFarm($0, source: .mapPin) }, focusPin: flyTarget).tag(AppTab.map).toolbar(.hidden, for: .tabBar)
                DiscoverScreen().tag(AppTab.discover).toolbar(.hidden, for: .tabBar)
                RecipesScreen().tag(AppTab.recipes).toolbar(.hidden, for: .tabBar)
            }
            .toolbar(.hidden, for: .tabBar)

            FloatingTabBar(selected: $tab)
                .padding(.bottom, Space.s3)
            }
            .scaleEffect(showProfile && !reduceMotion ? 0.94 : 1)
            .animation(reduceMotion ? nil : .spring(response: 0.4, dampingFraction: 0.85), value: showProfile)
            .accessibilityHidden(showProfile)

            GlassMenu(isOpen: $showProfile)
        }
        .background(Color.cream.ignoresSafeArea())
        .ignoresSafeArea(.keyboard)
        .tint(.farmGreen)
        // A notification tap lands here: open the farm it was about.
        .onChange(of: push.pendingOsmId, initial: true) { _, osmId in
            guard let osmId, let pin = farms.pin(forOsmId: osmId) else { return }
            push.pendingOsmId = nil
            openFarm(pin, source: .whatsNew)
        }
        // The weekly season notification: straight to the Season tab.
        .onChange(of: push.pendingSeason, initial: true) { _, slug in
            guard let slug else { return }
            push.pendingSeason = nil
            closeRootSheets(); showProfile = false; showCommunity = false; productSlug = nil
            tab = .season
            Observability.capture(.seasonNotificationOpened, [AnalyticsProp.product: slug])
        }
        // A farm page link lands here (F3). Keyed on the resolved pin, not the
        // id, so a link that arrives before the pins have loaded opens the farm
        // the moment they do (the push hook above only fires on the id).
        .onChange(of: links.pendingOsmId.flatMap { farms.pin(forOsmId: $0) }?.osmId, initial: true) { _, osmId in
            guard let osmId, let pin = farms.pin(forOsmId: osmId) else { return }
            links.pendingOsmId = nil
            openFarm(pin, source: .deepLink)
        }
        // Readable `$screen` for whatever is frontmost (see `screenName`). Before
        // tab_viewed, so that event carries the new tab's `$screen_name`.
        .onChange(of: screenName, initial: true) { _, name in
            Observability.screen(name)
        }
        .task {
            if let landingFarm { openFarm(landingFarm, source: .onboarding) }
        }
        // One event per tab selection, and one for the tab the shell opens on.
        .onChange(of: tab, initial: true) { _, t in
            Observability.capture(.tabViewed, [AnalyticsProp.tab: t.rawValue])
        }
        // The farm card — three resting heights, opening at half, and the map
        // stays interactive behind it up through half.
        .sheet(isPresented: Binding(
            get: { selectedPin != nil },
            set: { if !$0 { selectedPin = nil } }
        )) {
            if let pin = selectedPin {
                FarmDetailView(pin: pin)
                    .id(pin.osmId)   // swap contents when another pin is tapped
                    .presentationDetents([.height(180), .fraction(0.55), .large], selection: $farmDetent)
                    .presentationBackgroundInteraction(.enabled(upThrough: .fraction(0.55)))
                    .presentationContentInteraction(.scrolls)
                    .presentationDragIndicator(.visible)
                    .presentationCornerRadius(Radius.sheet)
                    // Same reason as Trips below: `FarmStatusSection`'s
                    // "Confirmed today — see when with Plus" row calls
                    // `shell.openPlus(_:)` from inside this sheet, which needs
                    // to present ON TOP of the farm card, not get dropped by
                    // the same one-sheet-per-presenter limit.
                    .sheet(isPresented: showPlusInFarmCard) { plusSheetContent() }
                    // The farm card is reachable signed out, and its "Was it
                    // open?" report asks for an account (`onNeedsSignIn`); this
                    // is the presenter for that ask. A plan tap inside the Plus
                    // sheet above the card is `showAuthInPlus`'s instead.
                    .sheet(isPresented: showAuthInFarmCard) { AuthView() }
            }
        }
        .sheet(isPresented: $showTrips) {
            TripsView(onOpenFarm: { openFarm($0, source: .trips) }, selectedOsmId: selectedPin?.osmId, detent: $tripDetent)
                .presentationDetents([.fraction(0.5), .fraction(0.92)], selection: $tripDetent)
                .presentationBackgroundInteraction(.enabled(upThrough: .fraction(0.5)))
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(Radius.sheet)
                // Same reason as the farm card above: nested so the route-preview
                // "Unlock the route" / "Show route" taps (Task 4) actually open
                // Plus instead of doing nothing while the trip sheet is up, and
                // so closing/purchasing returns to the same trip, now unlocked.
                .sheet(isPresented: showPlusInTrips) { plusSheetContent() }
        }
        // Community: its actions (open a farm, sign in, show the map) need a
        // presenter that is free, so each one closes the sheet and runs in
        // `onDismiss`. `showAuthAtRoot`/`showPlusAtRoot` are not blocked by
        // `showCommunity`: the action only runs after the sheet is gone.
        .sheet(isPresented: $showCommunity, onDismiss: {
            let run = afterCommunity
            afterCommunity = nil
            run?()
        }) {
            CommunityScreen()
                .presentationDetents([.large])
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(Radius.sheet)
                .environment(\.requestAuth, { afterCommunity = { showAuth = true }; showCommunity = false })
                .environment(\.shell, communityActions)
        }
        .sheet(item: $productSlug) { r in
            ProductSheet(slug: r.slug)
                .presentationDetents([.large])
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(Radius.sheet)
        }
        // The root presentation — used when neither Trips nor the farm
        // card owns the request (every other Plus entry point — Shopping's
        // pinned bar, Home's lock card, the Map chip — calls `shell.openPlus(_:)`
        // while no AppShell-owned sheet is up, so this is the one they hit).
        .sheet(isPresented: showPlusAtRoot) { plusSheetContent() }
        // Root presentation for Auth, same shape as Plus above: used only when
        // the farm card, the surface a signed-out `requireAuth`/`requestAuth`
        // can fire from, does not own the request. (Community and the menu
        // drawer close first and re-ask from the root.)
        .sheet(isPresented: showAuthAtRoot) { AuthView() }
        // Task 4 fix round 4: a sheet's presented content inherits the
        // environment of the view its `.sheet(...)` modifier is attached to —
        // and every `.sheet` above is attached to the chain built so far, so
        // these two have to be the LAST modifiers, after every `.sheet`, or
        // none of the sheets (Trips, Community, the farm card, ProductSheet,
        // the nested Plus sheets) see them and every `shell.*`/`requestAuth`
        // call from inside one silently reads the environment's default
        // no-op `ShellActions()` / no-op closure instead. This was also why
        // `onOpenFarm` had to be passed to `TripsView` as an explicit
        // parameter rather than read from `\.shell` — the same bug, worked
        // around in one place instead of fixed at the root.
        .environment(\.requestAuth, { showAuth = true })
        .environment(\.shell, actions)
    }

    /// One source of truth, `showPlus` — presented from whichever surface is
    /// frontmost. SwiftUI drops a second `.sheet(isPresented:)` request from a
    /// presenter that already has one up, so the same boolean is exposed as
    /// three bindings (root / inside Trips / inside the farm
    /// card), each true only when that surface should own the presentation,
    /// each writing back to the single `showPlus` on set.
    ///
    /// What is actually true — not "exactly one is ever true", which the old
    /// comment claimed and which a pin tapped behind the half-open trip sheet
    /// breaks: MORE THAN ONE getter may be true at once, and that is safe.
    /// Only a MOUNTED sheet's nested `.sheet` can present anything, so a true
    /// binding inside a sheet that is not on screen does nothing at all; and
    /// the root binding presents only when no AppShell-owned sheet is up. So
    /// the request lands on the surface that is actually in front, and never
    /// twice.
    ///
    /// Do NOT "harden" the farm-card bindings with `!showTrips`
    /// (that was tried and reverted): those flags go stale. Drag the farm card
    /// to its half detent, tap "Plan a route" on the live map behind it, and
    /// `showTrips` is set while the root presenter is busy with the card — so
    /// Trips never mounts and the flag sticks. With the extra clauses the card's
    /// own Plus row then had NO presenter at all: the farm-card binding was
    /// false because of the stale flag, and `showPlusInTrips` lived inside a
    /// `TripsView` that was never built.
    private var showPlusAtRoot: Binding<Bool> {
        Binding(get: { showPlus && !showTrips && selectedPin == nil }, set: { showPlus = $0 })
    }
    private var showPlusInTrips: Binding<Bool> {
        Binding(get: { showPlus && showTrips }, set: { showPlus = $0 })
    }
    private var showPlusInFarmCard: Binding<Bool> {
        Binding(get: { showPlus && selectedPin != nil }, set: { showPlus = $0 })
    }

    /// The same one-source-of-truth split as `showPlus` above, for `showAuth`,
    /// and the same rule: overlapping getters are fine, an unmounted sheet
    /// presents nothing, and the root only fires when nothing else is up.
    /// The farm card and the Plus sheet need the nested form
    /// (Plus since Task 3: the sheet opens signed out and its plan buttons
    /// are where sign-in is asked for). Trips has none because it cannot be
    /// reached signed out, so nothing inside it ever asks for auth — if that
    /// changes, it wants a `showAuthInTrips` exactly like `showPlusInTrips`, and
    /// the root binding here already excludes it.
    private var showAuthAtRoot: Binding<Bool> {
        Binding(get: { showAuth && !showTrips && selectedPin == nil && !showPlus }, set: { showAuth = $0 })
    }
    /// `!showPlus`: when the Plus sheet is up over the farm card, the plan tap's
    /// auth request belongs to `showAuthInPlus`, not to the presenter underneath.
    private var showAuthInFarmCard: Binding<Bool> {
        Binding(get: { showAuth && selectedPin != nil && !showPlus }, set: { showAuth = $0 })
    }
    /// The plan buttons inside the Plus sheet ask for auth when signed out; the
    /// sheet is up, so only a `.sheet` nested on it can present. Same rule as the
    /// farm card above.
    private var showAuthInPlus: Binding<Bool> {
        Binding(get: { showAuth && showPlus }, set: { showAuth = $0 })
    }

    /// The Plus sheet's one content definition, reused by whichever binding
    /// above is presenting it — never duplicated, so there's still exactly one
    /// `ProUpsellSheet` and no risk of double-firing its analytics.
    ///
    /// It is also the one place `paywall_viewed` is captured. Call sites used to
    /// capture it themselves, which reported a paywall for signed-out taps that
    /// actually got the sign-in sheet, and reported nothing at all for the four
    /// entry points that never had a capture. `onAppear` runs once per
    /// presentation, so one shown paywall is one event.
    private func plusSheetContent() -> some View {
        ProUpsellSheet(trigger: plusTrigger)
            .presentationDetents([.fraction(0.92)])
            .presentationDragIndicator(.visible)
            .presentationCornerRadius(Radius.sheet)
            .sheet(isPresented: showAuthInPlus) { AuthView() }
            .onAppear {
                guard let trigger = plusTrigger else { return }
                Observability.capture(.paywallViewed, [AnalyticsProp.trigger: trigger.rawValue])
            }
    }

    /// Farm cards open for everyone, signed out included. Opening a farm from
    /// another tab switches to the map and flies to it, so "where is it" is
    /// always one tap from "what is it".
    private func openFarm(_ pin: FarmPin, source: AnalyticsValue.Source) {
        if showCommunity { afterCommunity = { openFarm(pin, source: source) }; showCommunity = false; return }
        farmDetent = .fraction(0.55)   // always open at half
        showProfile = false
        if tab != .map { tab = .map }
        flyTarget = pin
        selectedPin = pin
        Observability.capture(.farmOpened, [AnalyticsProp.osmId: pin.osmId,
                                            AnalyticsProp.source: source.rawValue])
    }

    /// The trip planner and the farm card keep the map interactive behind them,
    /// so the menu can be asked for while one is up. It would draw under the
    /// sheet and make later presentations drop: close them first.
    private func closeRootSheets() {
        showTrips = false
        selectedPin = nil
    }

    /// Runs `action` signed in; otherwise opens the sign-in sheet and says why.
    private func requireAuth(_ trigger: AnalyticsValue.Trigger, _ action: @escaping () -> Void) {
        if session.isAuthenticated {
            action()
        } else {
            Observability.capture(.authPrompted, [AnalyticsProp.trigger: trigger.rawValue])
            showAuth = true
        }
    }
}
