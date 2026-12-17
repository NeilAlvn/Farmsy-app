import SwiftUI

extension View {
    /// Presents a recipe's detail as a sheet local to the caller, so it also works inside other sheets.
    func recipeSheet(_ item: Binding<Recipe?>) -> some View {
        sheet(item: item) { RecipeDetailView(recipe: $0).presentationCornerRadius(Radius.sheet) }
    }
}

/// A recipe's photo, meta and ingredients, then the method (member) or a Plus lock panel.
/// Server RLS decides which: `detail.body` is nil when the method is hidden.
struct RecipeDetailView: View {
    let recipe: Recipe
    /// Previews only: skips the fetch.
    var previewDetail: RecipeDetail? = nil

    @Environment(SessionStore.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var detail: RecipeDetail?
    @State private var failed = false
    @State private var showPlus = false
    @State private var showAuth = false
    @State private var viewed = false

    private let lang = Locale.current.language.languageCode?.identifier ?? "nl"
    private func text(_ d: [String: String]) -> String { d[lang] ?? d["nl"] ?? d.values.first ?? "" }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: Space.s4) {
                RecipeImage(url: recipe.imageURL, radius: 0)
                    .overlay(alignment: .topTrailing) {
                        IconButton("xmark", label: String(localized: "Close"), overMedia: true, small: true) { dismiss() }
                            .padding(Space.s3)
                    }
                Group {
                    Text(recipe.title(lang: lang)).role(.heading)
                    meta
                    content
                }
                .padding(.horizontal, Space.s4)
            }
            .padding(.bottom, Space.s8)
        }
        .background(Color.cream.ignoresSafeArea())
        .task(id: session.hasFullAccess) { await load() }
        .sheet(isPresented: $showPlus) {
            ProUpsellSheet(onClose: { showPlus = false }, trigger: .recipe)
                .presentationDetents([.fraction(0.92)])
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(Radius.sheet)
                // The app's root presenter can't show sign-in above this sheet; present it here.
                .environment(\.requestAuth, { showAuth = true })
                .sheet(isPresented: $showAuth) { AuthView() }
                .onAppear { Observability.capture(.paywallViewed, [AnalyticsProp.trigger: AnalyticsValue.Trigger.recipe.rawValue]) }
        }
    }

    private var meta: some View {
        let parts = [recipe.minutes.map { "\($0) min" },
                     detail?.serves.map { String(localized: "\($0) people") }].compactMap { $0 }
        return Group { if !parts.isEmpty { Text(parts.joined(separator: " · ")).role(.caption, .inkMuted) } }
    }

    @ViewBuilder private var content: some View {
        if let d = detail {
            if let body = d.body {
                Text(text(d.intro)).role(.body)
                ingredients(d)
                section(String(localized: "Method")) {
                    ForEach(Array(body.steps.enumerated()), id: \.offset) { i, step in
                        HStack(alignment: .firstTextBaseline, spacing: Space.s3) {
                            Text("\(i + 1)").role(.subheading, .farmGreen).frame(width: 24, alignment: .leading)
                            Text(text(step)).role(.body)
                        }
                    }
                }
                if !body.tips.isEmpty {
                    section(String(localized: "Tips")) {
                        ForEach(Array(body.tips.enumerated()), id: \.offset) { _, tip in Text(text(tip)).role(.body) }
                    }
                }
                if let farm = d.atTheFarm {
                    section(String(localized: "At the farm")) { Text(text(farm)).role(.body) }
                        .padding(Space.s4).background(Color.creamFill, in: RoundedRectangle(cornerRadius: Radius.tile))
                }
            } else {
                ingredients(d)
                lockPanel
            }
        } else if failed {
            EmptyState(icon: "wifi.slash", title: String(localized: "Couldn't load recipes."), text: "",
                       action: (String(localized: "Try again"), { Task { await load() } }))
        } else {
            ProgressView().frame(maxWidth: .infinity).padding(.top, Space.s12)
        }
    }

    private func ingredients(_ d: RecipeDetail) -> some View {
        section(String(localized: "Ingredients")) {
            ForEach(Array(d.ingredients.enumerated()), id: \.offset) { _, ing in
                Text([ing.amount, text(ing.label)].compactMap { $0 }.joined(separator: " ")).role(.body)
            }
        }
    }

    private func section<C: View>(_ title: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            Text(title).role(.subheading)
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var lockPanel: some View {
        VStack(spacing: Space.s3) {
            Image(systemName: "lock.fill").font(.system(size: 24, weight: .semibold))
            Text("The method is part of Farmsy Plus.").role(.subheading).multilineTextAlignment(.center)
            Button(String(localized: "Unlock all recipes")) { Haptics.tap(); showPlus = true }
                .buttonStyle(PillButtonStyle(.primary, size: .medium))
        }
        .frame(maxWidth: .infinity).padding(Space.s6)
        .glassSurface(RoundedRectangle(cornerRadius: Radius.tile))
    }

    private func load() async {
        failed = false
        do {
            if let previewDetail { detail = previewDetail } else { detail = try await RecipesStore.shared.detail(for: recipe.id) }
        } catch {
            failed = true
            return
        }
        guard !viewed else { return }
        viewed = true
        Observability.capture(.recipeViewed, [AnalyticsProp.recipe: recipe.slug,
                                              AnalyticsProp.locked: String(detail?.body == nil)])
        ProductInterest.bump(recipe.productIds, kind: .recipe)
    }
}

#if DEBUG
extension RecipeDetail {
    init(intro: [String: String], atTheFarm: [String: String]?, serves: Int?, ingredients: [Ingredient], body: Body?) {
        self.intro = intro; self.atTheFarm = atTheFarm; self.serves = serves; self.ingredients = ingredients; self.body = body
    }
    static func sample(unlocked: Bool) -> RecipeDetail {
        RecipeDetail(intro: ["nl": "Een romige soep voor de eerste koude dagen."], atTheFarm: ["nl": "Vraag de boer naar de oudste pompoen."],
                     serves: 4,
                     ingredients: [.init(position: 1, amount: "1 kg", label: ["nl": "pompoen"]),
                                   .init(position: 2, amount: "150 g", label: ["nl": "gerookte kaas"])],
                     body: unlocked ? .init(steps: [["nl": "Snijd de pompoen en bak aan."], ["nl": "Voeg water toe en kook gaar."]],
                                            tips: [["nl": "Bewaar tot drie dagen in de koelkast."]]) : nil)
    }
}

#Preview("Locked") {
    RecipeDetailView(recipe: .sample, previewDetail: .sample(unlocked: false))
        .environment(SessionStore()).environment(PurchaseStore())
}
#Preview("Unlocked") {
    RecipeDetailView(recipe: .sample, previewDetail: .sample(unlocked: true))
        .environment(SessionStore()).environment(PurchaseStore())
}
#endif
