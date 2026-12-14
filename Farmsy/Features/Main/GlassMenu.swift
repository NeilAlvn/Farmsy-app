import SwiftUI

/// The menu: a frosted panel that slides in from the left over the current
/// tab. Holds the profile (identity, membership, settings, Community).
struct GlassMenu: View {
    @Binding var isOpen: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @GestureState private var drag: CGFloat = 0

    var body: some View {
        GeometryReader { geo in
            let width = min(geo.size.width * 0.84, 360)
            ZStack(alignment: .leading) {
                Color.ink.opacity(isOpen ? 0.2 : 0)
                    .ignoresSafeArea()
                    .onTapGesture { close() }
                    .allowsHitTesting(isOpen)
                    .accessibilityHidden(true)
                if isOpen {
                    ProfileScreen(inDrawer: true, onClose: close)
                        .frame(width: width)
                        .frame(maxHeight: .infinity)
                        .background {
                            Color.clear
                                .glassSurface(UnevenRoundedRectangle(bottomTrailingRadius: Radius.sheet, topTrailingRadius: Radius.sheet))
                                .ignoresSafeArea()
                        }
                        .offset(x: min(0, drag))
                        // Horizontal drags only, so the list inside keeps scrolling.
                        .simultaneousGesture(DragGesture(minimumDistance: 20)
                            .updating($drag) { g, state, _ in
                                if abs(g.translation.width) > abs(g.translation.height) { state = g.translation.width }
                            }
                            .onEnded { g in
                                guard abs(g.translation.width) > abs(g.translation.height) else { return }
                                if g.translation.width < -width / 3 || g.predictedEndTranslation.width < -width / 2 { close() }
                            })
                        .transition(reduceMotion ? .opacity : .move(edge: .leading))
                        .accessibilityElement(children: .contain)
                        .accessibilityAddTraits(.isModal)
                        .accessibilityAction(.escape) { close() }
                }
            }
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(response: 0.4, dampingFraction: 0.85), value: isOpen)
    }

    private func close() { isOpen = false }
}
