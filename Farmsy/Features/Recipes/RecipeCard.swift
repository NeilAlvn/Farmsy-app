import SwiftUI

/// One recipe tile: photo, title, minutes. Locked recipes get a glass lock badge.
/// A recipe without a photo (or one that fails to load) shows the fork-and-knife tile.
struct RecipeCard: View {
    let recipe: Recipe
    let locked: Bool
    var width: CGFloat? = nil

    private let lang = Locale.current.language.languageCode?.identifier ?? "nl"

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            ZStack(alignment: .topTrailing) {
                RecipeImage(url: recipe.imageURL)
                if locked {
                    Image(systemName: "lock.fill").font(.system(size: 12, weight: .bold))
                        .padding(6).glassSurface(Circle()).padding(Space.s2)
                        .accessibilityLabel(String(localized: "Farmsy Plus"))
                }
            }
            Text(recipe.title(lang: lang)).role(.subheading).lineLimit(2).multilineTextAlignment(.leading)
            HStack(spacing: Space.s2) {
                if let m = recipe.minutes { Text("\(m) min") }
                if recipe.vegetarian { Image(systemName: "leaf") }
            }
            .role(.caption, .inkMuted)
        }
        .frame(width: width, alignment: .leading)
    }
}

/// 4:3 photo: a shimmer while it loads (and retries), the placeholder tile
/// when there is no photo or it would not load.
struct RecipeImage: View {
    let url: URL?
    var radius: CGFloat = Radius.tile

    var body: some View {
        Color.creamFill
            .aspectRatio(4 / 3, contentMode: .fit)
            .overlay {
                RemotePhoto(url: url) { image in
                    image.resizable().scaledToFill()
                } loading: {
                    SkeletonBox(cornerRadius: 0)
                } failed: {
                    Image(systemName: "fork.knife").font(.system(size: 28)).foregroundStyle(Color.inkFaint)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: radius))
    }
}

#if DEBUG
#Preview {
    HStack {
        RecipeCard(recipe: .sample, locked: false, width: 170)
        RecipeCard(recipe: .sample, locked: true, width: 170)
    }
    .padding().background(Color.cream)
}

extension Recipe {
    /// Preview-only sample.
    static let sample = Recipe(id: UUID(), slug: "pompoensoep", kind: .dish, course: "soup", vegetarian: true,
                               months: [10, 11], isFree: false,
                               title: ["nl": "Pompoensoep met gerookte kaas", "en": "Pumpkin soup with smoked cheese"], minutes: 35)
}
#endif
