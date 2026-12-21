import SwiftUI
import CoreLocation
import Network

/// Discover — inspiration, not utility. Three tabs under one title, the Nime
/// pattern: Farms (search, four chips, farms with a story), Season (the next
/// twelve months as a rail, each with what is ripe and what to make), Discover
/// (the recipe of the month, what just arrived, recipes from the season,
/// grandmother's tips, pick your own, the community).
struct DiscoverScreen: View {
    enum Tab: String, CaseIterable, Identifiable {
        case farms, season, discover
        var id: String { rawValue }
        var title: String {
            switch self {
            case .farms: String(localized: "Farms")
            case .season: String(localized: "Season")
            case .discover: String(localized: "Discover")
            }
        }
    }

    @Environment(FarmsStore.self) private var farms
    @Environment(LocationManager.self) private var locationManager
    @Environment(TripStore.self) private var trip
    @Environment(\.shell) private var shell
    @Environment(SessionStore.self) private var session
    @AppStorage("searchRadiusKm") private var radiusKm = 15.0
    @State private var tab: Tab = .farms
    @State private var seasons = Seasons.shared
    @State private var catalogue = ShoppingItems.shared
    @State private var tips = Tips.shared
    @State private var products = Products.shared
    @State private var recent: [Ping] = []
    @State private var recentLoaded = false
    @State private var openMonth: Int?
    @State private var openRecipe: Recipe?
    @State private var farmQuery = ""
    @State private var farmChips: Set<FarmChip> = []

    private var location: CLLocation? { locationManager.location }
    /// Typing in the search field searches farms from any tab, as Recipes does.
    private var searchingFarms: Bool { !farmQuery.trimmingCharacters(in: .whitespaces).isEmpty }

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(String(localized: "Discover"))
                .padding(.horizontal, Space.s4)
            VStack(spacing: Space.s4) {
                SearchField(text: $farmQuery, placeholder: String(localized: "Search farms by name or place"))
                if !searchingFarms {
                    StretchySegmentedControl(Tab.allCases, selection: $tab) { $0.title }
                }
            }
            .padding(.horizontal, Space.s4)
            .padding(.top, Space.s4)
            .padding(.bottom, Space.s4)
            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: Space.s2) {
                    switch searchingFarms ? .farms : tab {
                    case .farms: farmsTab
                    case .season: SeasonRail(openMonth: $openMonth)
                    case .discover: discoverTab
                    }
                }
                .padding(.horizontal, Space.s4)
                .padding(.bottom, TabBarInset.content)
            }
            .refreshable { await reload() }
        }
        .background(Color.cream.ignoresSafeArea())
        .recipeSheet($openRecipe)
        .sheet(item: Binding(get: { openMonth.map(MonthID.init) }, set: { openMonth = $0?.month })) { m in
            MonthSheet(month: m.month)
                .presentationDetents([.large])
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(Radius.sheet)
        }
        .task { await farms.loadGalleriesIfNeeded() }
        .task { await seasons.loadIfNeeded() }
        .task { await catalogue.loadIfNeeded() }
        .task { await tips.loadIfNeeded() }
        .task { await products.loadIfNeeded() }
        .task { await RecipesStore.shared.loadIfNeeded() }
        .task { await loadRecent() }
        .task { await reloadWhenBackOnline() }
    }

    private struct MonthID: Identifiable { let month: Int; var id: Int { month } }

    // MARK: - Discover tab

    /// "Just arrived": products people mentioned at farms in the last month,
    /// most-mentioned first. A post saying "verse aardbeien vandaag" is the
    /// signal — the same one the product-alert cron uses.
    private var justArrived: [(item: ShoppingItem, farms: Int)] {
        guard !recent.isEmpty, !catalogue.items.isEmpty else { return [] }
        return catalogue.items.compactMap { item in
            let farms = Set(recent.filter { ProductMatch.matches($0.body, terms: item.terms) }.map(\.farmOsmId))
            return farms.isEmpty ? nil : (item, farms.count)
        }
        .sorted { $0.farms > $1.farms }
    }

    /// Pick-your-own farms within the radius that open on Saturday or Sunday,
    /// nearest first.
    private var pickYourOwn: [FarmPin] {
        guard let location else { return [] }
        let near = farms.pins.filter {
            FarmFilters.looksLikeZelfpluk($0.name)
                && ($0.distance(from: location) ?? .infinity) / 1000 <= max(radiusKm, 25)
                && (FarmFilters.isOpenOnDay($0.openingHours, dayMon: 5) || FarmFilters.isOpenOnDay($0.openingHours, dayMon: 6))
        }
        return farms.sortedByDistance(near, from: location)
    }

    @ViewBuilder
    private var discoverTab: some View {
        if !recentLoaded && tips.tips.isEmpty {
            ForEach(0..<3, id: \.self) { _ in SkeletonBox(cornerRadius: Radius.card).frame(height: 150) }
        } else {
            recipeOfMonthSection
            justArrivedSection
            moreFromSeasonSection
            tipsSection
            pickYourOwnSection
            recipeCounterCard
            communitySection
            if recent.isEmpty && tips.tips.isEmpty && pickYourOwn.isEmpty {
                EmptyState(icon: "leaf", title: String(localized: "Nothing new yet"),
                           text: String(localized: "Posts and finds from farms near you land here. Allow location, or check back later."))
            }
        }
    }

    @ViewBuilder
    private var justArrivedSection: some View {
        let arrived = Array(justArrived.prefix(8))
        if !arrived.isEmpty {
            SectionHeader(title: String(localized: "Just arrived")).padding(.top, 0)
            Text(String(localized: "Spotted at farms this month."))
                .role(.bodySm, .inkMuted)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Space.s3) {
                    ForEach(arrived, id: \.item.id) { entry in
                        Button {
                            Haptics.tap()
                            shell.openProduct(entry.item.id)
                        } label: {
                            VStack(alignment: .leading, spacing: Space.s2) {
                                ProductImage(slug: entry.item.imageSlug, fallback: entry.item.emoji, size: 64)
                                Text(entry.item.label).role(.subheading).lineLimit(1)
                                Text(entry.farms == 1 ? String(localized: "1 farm") : String(localized: "\(entry.farms) farms"))
                                    .role(.caption, .inkMuted)
                                let n = RecipesStore.shared.count(forProduct: entry.item.id)
                                if n > 0 {
                                    Text(n == 1 ? String(localized: "1 recipe") : String(localized: "\(n) recipes"))
                                        .role(.caption, .inkMuted)
                                }
                            }
                            .frame(width: 124, alignment: .leading)
                            .padding(Space.s4)
                            .background(Color.surface, in: RoundedRectangle(cornerRadius: Radius.tile, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.trailing, Space.s4)
            }
            .padding(.trailing, -Space.s4)
        }
    }

    private var currentMonth: Int { Calendar.current.component(.month, from: Date()) }
    private func locked(_ r: Recipe) -> Bool { !r.isFree && !session.hasFullAccess }

    /// The free recipe of this month, full width. Without one (recipes not loaded
    /// or none free this month) the tab keeps its old top card.
    @ViewBuilder
    private var recipeOfMonthSection: some View {
        if let recipe = RecipesStore.shared.freeOfMonth(currentMonth) {
            SectionHeader(title: String(localized: "Recipe of the month")).padding(.top, 0)
            Button { Haptics.tap(); openRecipe = recipe } label: {
                ZStack(alignment: .topLeading) {
                    RecipeCard(recipe: recipe, locked: locked(recipe))
                    Badge(text: String(localized: "Free this month")).padding(Space.s2)
                }
            }
            .buttonStyle(.plain)
        } else {
            recipeOfWeekSection
        }
    }

    @ViewBuilder
    private var moreFromSeasonSection: some View {
        let picks = RecipesStore.shared.lockedInSeason(
            currentMonth, week: Calendar(identifier: .iso8601).component(.weekOfYear, from: Date()), limit: 6)
        if !picks.isEmpty {
            SectionHeader(title: String(localized: "More from the season"),
                          action: (String(localized: "All recipes"), { shell.showTab(.recipes) }))
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: Space.s3) {
                    ForEach(picks) { recipe in
                        Button { Haptics.tap(); openRecipe = recipe } label: {
                            RecipeCard(recipe: recipe, locked: locked(recipe), width: 160)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.trailing, Space.s4)
            }
            .padding(.trailing, -Space.s4)
        }
    }

    /// For non-members: what Plus unlocks, in numbers.
    @ViewBuilder
    private var recipeCounterCard: some View {
        let all = RecipesStore.shared.all
        if !session.hasFullAccess && !all.isEmpty {
            let inSeason = all.filter { $0.kind == .dish && $0.months.contains(currentMonth) }.count
            HStack(spacing: Space.s3) {
                Image(systemName: "fork.knife")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(Color.farmGreen)
                VStack(alignment: .leading, spacing: 2) {
                    Text(String(localized: "\(all.count) recipes for what the farms sell")).role(.subheading)
                    Text(String(localized: "\(inSeason) in season now")).role(.caption, .inkMuted)
                }
                Spacer(minLength: Space.s2)
                Button(String(localized: "See recipes")) { Haptics.tap(); shell.showTab(.recipes) }
                    .buttonStyle(PillButtonStyle(.soft, size: .small))
            }
            .padding(Space.s4)
            .glassSurface(RoundedRectangle(cornerRadius: Radius.card, style: .continuous))
            .padding(.top, Space.s3)
        }
    }

    /// One idea from a product at its peak this month, fixed for the ISO week
    /// so everyone sees the same one and it changes on Monday.
    private var recipeOfWeek: (ProductProfile, ProductProfile.Idea)? {
        let month = Calendar.current.component(.month, from: Date())
        let pool = products.all.filter { $0.state(in: month) == .peak }.flatMap { p in p.ideas.map { (p, $0) } }
        guard !pool.isEmpty else { return nil }
        let week = Calendar(identifier: .iso8601).component(.weekOfYear, from: Date())
        return pool[week % pool.count]
    }

    @ViewBuilder
    private var recipeOfWeekSection: some View {
        if let (p, idea) = recipeOfWeek {
            SectionHeader(title: String(localized: "Recipe of the week"),
                          action: (p.name, { Haptics.tap(); shell.openProduct(p.slug) }))
            IdeaCard(kicker: nil, title: idea.title, text: idea.body,
                     image: idea.image, fallbackImage: p.image, fallback: "🍽️",
                     ingredients: idea.ingredients)
        }
    }

    @ViewBuilder
    private var tipsSection: some View {
        if !tips.tips.isEmpty {
            SectionHeader(title: String(localized: "Grandmother's tips"))
            Text(String(localized: "How to buy, keep and use farm food. The things people used to know."))
                .role(.bodySm, .inkMuted)
            CardCarousel(items: tips.tips) { tip in
                IdeaCard(kicker: tip.kicker.text, title: tip.title.text, text: tip.body.text,
                         image: tip.image, fallback: "🧺",
                         ingredients: tip.ingredient.map { [$0] } ?? [])
            }
            .padding(.trailing, -Space.s4)
        }
    }

    @ViewBuilder
    private var pickYourOwnSection: some View {
        let picks = pickYourOwn
        if !picks.isEmpty {
            SectionHeader(title: String(localized: "Pick your own this weekend"),
                          action: (String(localized: "Map"), {
                              farms.clearAllFilters()
                              farms.filterZelfpluk = true
                              shell.showTab(.map)
                          }))
            VStack(spacing: Space.s2) {
                ForEach(picks.prefix(3)) { pin in
                    let today = FarmFilters.isOpenToday(pin.openingHours)
                    let km = pin.distance(from: location).map { $0 / 1000 }
                    Button {
                        Haptics.tap()
                        shell.openFarm(pin)
                    } label: {
                        HStack(spacing: Space.s3) {
                            ProductImage(slug: "strawberry", fallback: "🍓", size: 48)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(pin.name).role(.subheading).lineLimit(1)
                                HStack(spacing: 6) {
                                    Circle().fill(today ? Color.vividPositive : Color.hairline).frame(width: 8, height: 8)
                                    Text(today ? String(localized: "Open today") : String(localized: "Open this weekend"))
                                    if let km { Text(verbatim: "· \(km.formatted(.number.precision(.fractionLength(1)))) km") }
                                }
                                .role(.caption, .inkMuted)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(Color.inkMuted)
                        }
                        .padding(Space.s3)
                        .background(Color.surface, in: RoundedRectangle(cornerRadius: Radius.card, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    @ViewBuilder
    private var communitySection: some View {
        if !recent.isEmpty {
            SectionHeader(title: String(localized: "From the community"),
                          action: (String(localized: "See all"), { shell.openCommunity() }))
            VStack(spacing: Space.s2) {
                ForEach(recent.prefix(2)) { ping in
                    PingCard(ping: ping,
                             farmName: farms.pin(forOsmId: ping.farmOsmId)?.name,
                             onOpenFarm: {
                                 if let pin = farms.pin(forOsmId: ping.farmOsmId) { shell.openFarm(pin) }
                             })
                }
            }
        }
    }

    // MARK: - Farms tab

    enum FarmChip: CaseIterable, Identifiable {
        case photos, verified, openToday, pickYourOwn
        var id: Self { self }
        var title: String {
            switch self {
            case .photos: String(localized: "With photos")
            case .verified: String(localized: "Verified")
            case .openToday: String(localized: "Open today")
            case .pickYourOwn: String(localized: "Pick your own")
            }
        }
        func matches(_ p: FarmPin) -> Bool {
            switch self {
            case .photos: p.image != nil
            case .verified: p.isVerified
            case .openToday: FarmFilters.isOpenToday(p.openingHours)
            case .pickYourOwn: FarmFilters.looksLikeZelfpluk(p.name)
            }
        }
    }

    /// Name or city, folded, plus every selected chip. Nearest first.
    private var farmResults: [FarmPin] {
        let q = ProductMatch.fold(farmQuery)
        let hits = farms.pins.filter { pin in
            (q.isEmpty || ProductMatch.fold(pin.name).contains(q) || ProductMatch.fold(pin.city ?? "").contains(q))
                && farmChips.allSatisfy { $0.matches(pin) }
        }
        return farms.sortedByDistance(hits, from: location)
    }

    @ViewBuilder
    private var farmsTab: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.s2) {
                ForEach(FarmChip.allCases) { chip in
                    Chip(label: chip.title, selected: farmChips.contains(chip)) {
                        if farmChips.contains(chip) { farmChips.remove(chip) } else { farmChips.insert(chip) }
                    }
                }
            }
            .padding(.trailing, Space.s4)
        }
        .padding(.trailing, -Space.s4)
        .padding(.bottom, Space.s3)
        if !farmQuery.isEmpty || !farmChips.isEmpty {
            let results = farmResults
            Text(results.count == 1 ? String(localized: "1 farm") : String(localized: "\(results.count) farms"))
                .role(.label, .inkFaint).textCase(.uppercase)
            if results.isEmpty {
                EmptyState(icon: "magnifyingglass", title: String(localized: "No farm matches"),
                           text: String(localized: "Try fewer words, or clear a chip."))
            }
            ForEach(results.prefix(40)) { pin in
                FarmRow(pin: pin, km: pin.distance(from: location).map { $0 / 1000 }) { shell.openFarm(pin) }
            }
        } else {
            SectionHeader(title: String(localized: "Farms with a story")).padding(.top, 0)
            if farms.galleriesFailed && !farms.galleriesLoaded {
                EmptyState(icon: "wifi.slash",
                           title: String(localized: "Couldn't load farms. Check your connection and try again."), text: "",
                           action: (String(localized: "Try again"), { Task { await farms.loadGalleriesIfNeeded() } }))
            } else if !farms.galleriesLoaded {
                ForEach(0..<3, id: \.self) { _ in
                    SkeletonBox(cornerRadius: Radius.card).frame(height: 180)
                }
            } else {
                ForEach(Array(farms.featuredFarms.prefix(10))) { pin in
                    MultiImageFarmCard(pin: pin,
                                       images: farms.galleries[pin.osmId] ?? [],
                                       teaser: farms.featuredTeasers[pin.osmId],
                                       onOpen: { shell.openFarm(pin) })
                }
            }
            TripRecommendations(onOpenFarm: shell.openFarm)
                .padding(.top, Space.s4)
        }
    }

    // MARK: - Data

    private func show(label: String, terms: [String]) {
        Task {
            await farms.showProduct(label: label, terms: terms, userLocation: location, radiusKm: radiusKm)
            shell.showTab(.map)
        }
    }

    /// Every section's loader at once. Each `IfNeeded` returns straight away
    /// when its data is in, so this refetches only what failed, plus the posts.
    /// Pull to refresh used to reload the posts alone, which left a section that
    /// failed offline empty for good (#108).
    private func reload() async {
        // The stores are main-actor classes, so they can go to the child tasks as they are.
        let (farmStore, seasonStore, itemStore, tipStore, productStore, recipeStore) =
            (self.farms, self.seasons, self.catalogue, self.tips, self.products, RecipesStore.shared)
        async let galleries: Void = farmStore.loadGalleriesIfNeeded()
        async let season: Void = seasonStore.loadIfNeeded()
        async let items: Void = itemStore.loadIfNeeded()
        async let tipsLoad: Void = tipStore.loadIfNeeded()
        async let productsLoad: Void = productStore.loadIfNeeded()
        async let recipes: Void = recipeStore.loadIfNeeded()
        await loadRecent()
        _ = await (galleries, season, items, tipsLoad, productsLoad, recipes)
    }

    /// The loaders run from `.task`, once for the screen's life, and the tab bar
    /// keeps this screen alive, so a load that failed offline was never asked
    /// again. When the connection comes back, run them again — after a second,
    /// since a request sent the instant the path turns satisfied often still fails.
    private func reloadWhenBackOnline() async {
        var wasOnline = true
        for await path in NWPathMonitor() {
            let online = path.status == .satisfied
            if online && !wasOnline {
                do { try await Task.sleep(for: .seconds(1)) } catch { return }
                await reload()
            }
            wasOnline = online
        }
    }

    /// Posts from the last thirty days, newest first. A week was the intent,
    /// but with today's posting volume a week is often empty. A failed fetch
    /// keeps the posts already shown.
    private func loadRecent() async {
        defer { recentLoaded = true }
        let since = ISO8601DateFormatter().string(from: Date().addingTimeInterval(-30 * 86400))
        guard let rows: [Ping] = try? await supabase
            .from("farm_pings")
            .select("id, farm_osm_id, author_name, body, like_count, created_at, farm_ping_images(url, sort_order)")
            .eq("status", value: "visible")
            .gte("created_at", value: since)
            .order("created_at", ascending: false)
            .limit(60)
            .execute()
            .value else { return }
        recent = rows
    }
}

/// One farm as a row: cover or category glyph, name, city, distance.
struct FarmRow: View {
    let pin: FarmPin
    var km: Double?
    let action: () -> Void

    var body: some View {
        Button { Haptics.tap(); action() } label: {
            HStack(spacing: Space.s3) {
                ZStack {
                    Color.creamFill
                    if let url = pin.image.flatMap(URL.init) {
                        AsyncImage(url: url) { phase in
                            if case .success(let img) = phase { img.resizable().scaledToFill() }
                            else { Text(pin.primaryCategory.emoji).font(.system(size: 20)) }
                        }
                    } else {
                        Text(pin.primaryCategory.emoji).font(.system(size: 20))
                    }
                }
                .frame(width: 48, height: 48)
                .clipShape(RoundedRectangle(cornerRadius: Radius.thumb, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(pin.name).role(.subheading).lineLimit(1)
                    HStack(spacing: 6) {
                        if let city = pin.city { Text(city) }
                        if let km { Text(verbatim: "· \(km.formatted(.number.precision(.fractionLength(1)))) km") }
                    }
                    .role(.caption, .inkMuted)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Color.inkMuted)
            }
            .padding(Space.s3)
            .background(Color.surface, in: RoundedRectangle(cornerRadius: Radius.card, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
