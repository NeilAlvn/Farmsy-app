import SwiftUI

// Glass for the menu, the tab pill and the recipe filter. iOS 26 draws real
// Liquid Glass; older systems a material; Reduce Transparency a solid surface.

private struct GlassSurface<S: Shape>: ViewModifier {
    let shape: S
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        if reduceTransparency {
            content.background(Color.surface, in: shape)
        } else if #available(iOS 26, *) {
            content.glassEffect(.regular, in: shape)
        } else {
            content
                .background(.ultraThinMaterial, in: shape)
                .background(Color.cream.opacity(0.6), in: shape)
                .overlay(shape.stroke(Color.white.opacity(0.5), lineWidth: 1))
        }
    }
}

extension View {
    func glassSurface<S: Shape>(_ shape: S) -> some View { modifier(GlassSurface(shape: shape)) }
}

/// Segments with a highlight that stretches toward the new segment, then
/// snaps: the leading and trailing edges animate on different springs, so for
/// a moment the highlight covers both segments.
struct StretchySegmentedControl<T: Hashable>: View {
    let options: [T]
    @Binding var selection: T
    let title: (T) -> String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var lead: CGFloat    // highlight's leading edge, in segments
    @State private var trail: CGFloat   // trailing edge, in segments
    @State private var settle: Task<Void, Never>?

    init(_ options: [T], selection: Binding<T>, title: @escaping (T) -> String) {
        self.options = options
        self._selection = selection
        self.title = title
        let i = CGFloat(options.firstIndex(of: selection.wrappedValue) ?? 0)
        self._lead = State(initialValue: i)
        self._trail = State(initialValue: i + 1)
    }

    private var index: Int { options.firstIndex(of: selection) ?? 0 }

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width / CGFloat(options.count)
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Color.ink)
                    .frame(width: max(w, (trail - lead) * w) - 8, height: geo.size.height - 8)
                    .offset(x: lead * w + 4)
                HStack(spacing: 0) {
                    ForEach(options, id: \.self) { o in
                        Text(title(o))
                            .font(.ui(14, .semibold))
                            .foregroundStyle(o == selection ? Color.white : Color.inkMuted)
                            .lineLimit(1).minimumScaleFactor(0.7)
                            .padding(.horizontal, 8) // keep the label inside the highlight's 4pt inset
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .contentShape(Rectangle())
                            .onTapGesture { select(o) }
                            .accessibilityAddTraits(o == selection ? [.isButton, .isSelected] : .isButton)
                    }
                }
            }
            .gesture(DragGesture(minimumDistance: 8).onChanged { g in
                select(options[SegmentMath.index(atX: g.location.x, width: geo.size.width, count: options.count)])
            })
        }
        .frame(height: 44)
        .glassSurface(Capsule())
        .onChange(of: selection) { old, new in move(from: options.firstIndex(of: old) ?? 0, to: options.firstIndex(of: new) ?? 0) }
        .onChange(of: options) { settle?.cancel(); lead = CGFloat(index); trail = CGFloat(index + 1) }
    }

    private func select(_ o: T) {
        guard o != selection else { return }
        Haptics.tap()
        selection = o
    }

    /// Runs for taps and for outside selection changes alike.
    private func move(from: Int, to: Int) {
        settle?.cancel()
        let (to, from) = (CGFloat(to), CGFloat(from))
        if reduceMotion {
            lead = to; trail = to + 1   // Reduce Motion: no slide, both edges jump
            return
        }
        let movingRight = to > from
        // The edge on the side we move toward leads on a fast spring.
        withAnimation(.spring(response: 0.22, dampingFraction: 0.9)) {
            if movingRight { trail = to + 1 } else { lead = to }
        }
        // The far edge follows in a later update, so it gets its own transaction
        // (one update would animate the whole highlight on a single spring).
        settle = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(80))
            guard !Task.isCancelled else { return }
            withAnimation(.spring(response: 0.45, dampingFraction: 0.68)) {
                if movingRight { lead = to } else { trail = to + 1 }
            }
        }
    }
}

#Preview {
    @Previewable @State var pick = "Alles"
    StretchySegmentedControl(["Alles", "Soep", "Taart", "Jam"], selection: $pick) { $0 }
        .padding()
        .background(Color.cream)
}
