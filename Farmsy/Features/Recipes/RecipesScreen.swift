import SwiftUI

/// The Recipes tab: a stretchy segment filter, chips, and a two-column grid.
/// Free recipes open for everyone; the rest are Plus (pivot 14 Dec 2026).
struct RecipesScreen: View {
    @Environment(SessionStore.self) private var session
    @Environment(\.shell) private var shell
    @State private var store = RecipesStore.shared
    @State private var filter = RecipeFilter()

    private let month = Calendar.current.component(.month, from: .now)
    private let lang = Locale.current.language.languageCode?.identifier ?? "nl"
    private var shown: [Recipe] { filter.apply(store.all, month: month) }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: Space.s4) {
                ScreenHeader(String(localized: "Recipes"))
                StretchySegmentedControl(RecipeSegment.allCases, selection: $filter.segment) { $0.title }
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
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: Space.s3), GridItem(.flexible())], spacing: Space.s3) {
                        ForEach(shown) { card($0) }
                    }
                }
            }
            .padding(.horizontal, Space.s4)
            .padding(.bottom, TabBarInset.content)
        }
        .background(Color.cream.ignoresSafeArea())
        .task { await store.loadIfNeeded() }
    }

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.s2) {
                Chip(label: String(localized: "Vegetarian"), selected: filter.vegetarian) { filter.vegetarian.toggle() }
                Chip(label: String(localized: "Under 30 min"), selected: filter.quick) { filter.quick.toggle() }
                if filter.showsCourses {
                    ForEach(RecipeFilter.courses, id: \.self) { c in
                        Chip(label: courseTitle(c), selected: filter.course == c) {
                            filter.course = filter.course == c ? nil : c
                        }
                    }
                }
            }
        }
    }

    private func card(_ r: Recipe) -> some View {
        let locked = !r.isFree && !session.hasFullAccess
        return Button {
            Haptics.tap()
            if locked { shell.openPlus(.recipe) }
            // Unlocked: opens the recipe detail (separate spec); nothing yet.
        } label: {
            VStack(alignment: .leading, spacing: Space.s2) {
                ZStack(alignment: .topTrailing) {
                    // ponytail: placeholder tile; wire AsyncImage once the image_path storage format is known.
                    RoundedRectangle(cornerRadius: Radius.tile).fill(Color.creamFill)
                        .overlay(Image(systemName: "fork.knife").font(.system(size: 28)).foregroundStyle(Color.inkFaint))
                        .aspectRatio(1, contentMode: .fit)
                    if locked {
                        Image(systemName: "lock.fill").font(.system(size: 12, weight: .bold))
                            .padding(6).glassSurface(Circle()).padding(Space.s2)
                    }
                }
                Text(r.title(lang: lang)).role(.subheading).lineLimit(2).multilineTextAlignment(.leading)
                HStack(spacing: Space.s2) {
                    if let m = r.minutes { Text("\(m) min") }
                    if r.vegetarian { Image(systemName: "leaf") }
                }
                .role(.caption, .inkMuted)
            }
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
