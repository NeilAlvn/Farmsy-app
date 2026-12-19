import SwiftUI

/// A photo from the network that recovers from a failed load.
///
/// `AsyncImage` loads once: if that load fails (a dropped connection, or a
/// load cancelled mid-scroll) it stays failed until SwiftUI rebuilds the view.
/// The tiles also drew a failure with the same placeholder as loading, so a
/// lost photo looked like one still on its way for as long as the screen was
/// open. This retries a failed load three times, after 1, 3 and 8 seconds, by
/// giving the `AsyncImage` a new identity; only then does it show `failed`,
/// which callers draw differently from `loading`. Coming back on screen
/// starts the retries over.
struct RemotePhoto<Content: View, Loading: View, Failed: View>: View {
    private let url: URL?
    private let content: (Image) -> Content
    private let loading: () -> Loading
    private let failed: () -> Failed

    /// Failed loads so far; also the `AsyncImage`'s identity, so a change starts a new load.
    @State private var failures = 0

    private static var retryDelays: [Duration] { [.seconds(1), .seconds(3), .seconds(8)] }

    init(url: URL?,
         @ViewBuilder content: @escaping (Image) -> Content,
         @ViewBuilder loading: @escaping () -> Loading,
         @ViewBuilder failed: @escaping () -> Failed) {
        self.url = url
        self.content = content
        self.loading = loading
        self.failed = failed
    }

    var body: some View {
        if url == nil {
            failed()
        } else {
            // The ZStack keeps one identity while the AsyncImage inside changes
            // its own, so onAppear means "came on screen", not "started a retry".
            ZStack {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .success(let image):
                        content(image)
                    case .failure where failures < Self.retryDelays.count:
                        loading().task {
                            do { try await Task.sleep(for: Self.retryDelays[failures]) } catch { return }
                            failures += 1
                        }
                    case .failure:
                        failed()
                    default:
                        loading()
                    }
                }
                .id(failures)
            }
            // Out of retries: scrolling the photo away and back tries again.
            .onAppear { if failures >= Self.retryDelays.count { failures = 0 } }
        }
    }
}
