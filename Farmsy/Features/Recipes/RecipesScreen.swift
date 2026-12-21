import SwiftUI

/// The Recipes tab: a stretchy segment filter, chips, and a two-column grid.
/// Free recipes open for everyone; the rest are Plus (pivot 14 Dec 2026).
struct RecipesScreen: View {
    @Environment(SessionStore.self) private var session
    @State private var store = RecipesStore.shared
    @State private var filter = RecipeFilter()
    @State private var selected: Recipe?

    private let month = Calendar.current.component(.month, from: .now)
    private let lang = Locale.current.language.languageCode?.identifier ?? "nl"
    private var shown: [Recipe] { filter.apply(store.all, month: month) }
    private var searching: Bool { !filter.query.trimmingCharacters(in: .whitespaces).isEmpty }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: Space.s4) {
                ScreenHeader(String(localized: "Recipes"))
                SearchField(text: $filter.query, placeholder: String(localized: "Search recipes or products"))
                if !searching {
                    StretchySegmentedControl(RecipeSegment.allCases, selection: $filter.segment) { $0.title }
                }
                chips
                if store.failed {
                    EmptyState(icon: "wifi.slash", title: String(localized: "Couldn't load recipes."), text: "",
                               action: (String(localized: "Try again"), { Task { await store.loadIfNeeded() } }))
                } else if !store.loaded {
                    ProgressView().frame(maxWidth: .infinity).padding(.top, Space.s12)
                } else if shown.isEmpty {
                    EmptyState(icon: "fork.knife", title: String(localized: "No recipes here yet"),
                               text: String(localized: "Try another filter."))
                } else {
                    if !searching, filter.segment == .inSeason, let free = store.freeOfMonth(month) {
                        VStack(alignment: .leading, spacing: Space.s2) {
                            Badge(text: String(localized: "Free this month"))
                            card(free)
                        }
                    }
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: Space.s3), GridItem(.flexible())], spacing: Space.s3) {
                        ForEach(shown) { card($0) }
                    }
                }
            }
            .padding(.horizontal, Space.s4)
            .padding(.bottom, TabBarInset.content)
        }
        .scrollDismissesKeyboard(.immediately)
        .background(Color.cream.ignoresSafeArea())
        .task { await store.loadIfNeeded() }
        .recipeSheet($selected)
    }

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.s2) {
                Chip(label: String(localized: "Vegetarian"), selected: filter.vegetarian) { filter.vegetarian.toggle() }
                Chip(label: String(localized: "Under 30 min"), selected: filter.quick) { filter.quick.toggle() }
                if filter.showsCourses, !searching {
                    ForEach(RecipeFilter.courses, id: \.self) { c in
                        Chip(label: courseTitle(c), selected: filter.course == c) {
                            filter.course = filter.course == c ? nil : c
                        }
                    }
                }
            }
        }
    }

    private func card(_ r: Recipe, width: CGFloat? = nil) -> some View {
        Button {
            Haptics.tap()
            selected = r
        } label: {
            RecipeCard(recipe: r, locked: !r.isFree && !session.hasFullAccess, width: width)
        }
        .buttonStyle(.plain)
    }

    private func courseTitle(_ c: String) -> String {
        switch c {
        case "soup": String(localized: "Soup")
        case "main": String(localized: "Main")
        case "salad_side": String(localized: "Salad & side")
        case "breakfast_lunch": String(localized: "Breakfast & lunch")
        case "sweet": String(localized: "Sweet")
        default: String(localized: "Leftovers")
        }
    }
}
