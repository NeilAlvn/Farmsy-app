import SwiftUI

/// The Season tab: what is good this week, what people look at, what to cook.
/// Fills itself from GET /api/season-feed (falls back to the season calendar
/// already loaded for Home and Discover). Every product opens the one
/// `ProductSheet`; later each product gets an "order from the farmer" button
/// and this becomes the ordering tab.
struct SeasonScreen: View {
    @Environment(SessionStore.self) private var session
    @Environment(\.shell) private var shell
    @State private var store = SeasonFeedStore.shared
    @State private var openRecipe: Recipe?

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 0) {
                ScreenHeader(String(localized: "Season")).padding(.horizontal, -Space.s4)
                if let feed = store.feed {
                    content(feed)
                } else if store.failed {
                    EmptyState(icon: "wifi.slash", title: String(localized: "Couldn't load this page."), text: "",
                               action: (String(localized: "Try again"), { Task { await store.load() } }))
                } else {
                    ProgressView().frame(maxWidth: .infinity).padding(.top, Space.s12)
                }
            }
            .padding(.horizontal, Space.s4)
            .padding(.bottom, TabBarInset.content)
        }
        .background(Color.cream.ignoresSafeArea())
        .task { await store.load() }
        .recipeSheet($openRecipe)
    }

    @ViewBuilder
    private func content(_ feed: SeasonFeed) -> some View {
        Text(String(format: String(localized: "Week %lld · %@"), feed.week, monthName(feed.month)))
            .role(.bodySm, .inkMuted)
            .padding(.top, -Space.s2)
        if let hero = feed.hero { heroCard(hero, recipes: feed.recipes) }
        rail(String(localized: "Just in"), feed.arriving, block: "arriving")
        rail(String(localized: "Nearly over"), feed.leaving, block: "leaving")
        if !feed.trending.items.isEmpty {
            SectionHeader(title: feed.trending.isInterest
                          ? String(localized: "Most viewed this week") : String(localized: "At its best now"))
            VStack(spacing: Space.s2) {
                ForEach(Array(feed.trending.items.enumerated()), id: \.element.id) { i, item in
                    Button { tap(item.slug, "trending"); shell.openProduct(item.slug) } label: {
                        HStack(spacing: Space.s3) {
                            Text("\(i + 1)").role(.heading, .inkMuted).frame(width: 24)
                            ProductImage(slug: item.imageSlug, fallback: item.emoji, size: 48, corner: Radius.thumb)
                            Text(item.label).role(.body)
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(Color.inkMuted)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        if !feed.recipes.isEmpty {
            SectionHeader(title: String(localized: "Cook with what's in season"),
                          action: (String(localized: "All recipes"), { shell.showTab(.recipes) }))
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: Space.s3) {
                    ForEach(feed.recipes) { r in
                        Button { tap(r.slug, "recipes"); openRecipe = r } label: {
                            RecipeCard(recipe: r, locked: !r.isFree && !session.hasFullAccess, width: 160)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.trailing, -Space.s4)
        }
    }

    private func heroCard(_ hero: SeasonHero, recipes: [Recipe]) -> some View {
        let item = hero.item
        let recipe = hero.recipe.flatMap { slug in
            recipes.first { $0.slug == slug } ?? RecipesStore.shared.all.first { $0.slug == slug }
        }
        return VStack(alignment: .leading, spacing: Space.s3) {
            HStack(alignment: .top, spacing: Space.s3) {
                ProductImage(slug: item.imageSlug, fallback: item.emoji, size: 112, corner: Radius.tile)
                VStack(alignment: .leading, spacing: Space.s1) {
                    Badge(text: String(localized: "At its best now"), fill: .vivid, ink: .ink)
                    Text(item.label).role(.title)
                }
            }
            HStack(spacing: Space.s2) {
                Button(String(localized: "At farms near you")) {
                    Haptics.tap(); tap(item.slug, "hero"); shell.openProduct(item.slug)
                }
                .buttonStyle(PillButtonStyle(.primary, size: .medium))
                if let recipe {
                    Button(String(localized: "Recipe")) {
                        Haptics.tap(); tap(recipe.slug, "hero"); openRecipe = recipe
                    }
                    .buttonStyle(PillButtonStyle(.secondary, size: .medium))
                }
            }
        }
        .padding(Space.s4)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.surface, in: RoundedRectangle(cornerRadius: Radius.card, style: .continuous))
        .padding(.top, Space.s4)
    }

    @ViewBuilder
    private func rail(_ title: String, _ items: [SeasonalItem], block: String) -> some View {
        if !items.isEmpty {
            SectionHeader(title: title)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: Space.s3) {
                    ForEach(items) { item in
                        Button { Haptics.tap(); tap(item.slug, block); shell.openProduct(item.slug) } label: {
                            VStack(spacing: Space.s2) {
                                ProductImage(slug: item.imageSlug, fallback: item.emoji, size: 96, corner: Radius.tile)
                                Text(item.label).role(.caption).lineLimit(1).frame(width: 96)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.trailing, -Space.s4)
        }
    }

    private func tap(_ slug: String, _ block: String) {
        Observability.capture(.seasonItemTapped, [AnalyticsProp.product: slug, AnalyticsProp.block: block])
    }

    private func monthName(_ m: Int) -> String {
        let name = Calendar.current.monthSymbols[max(0, min(11, m - 1))]
        return Locale.current.language.languageCode?.identifier == "nl" ? name.lowercased() : name
    }
}
