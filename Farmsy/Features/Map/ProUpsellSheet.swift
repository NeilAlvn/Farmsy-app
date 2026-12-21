import RevenueCat
import SwiftUI

/// The one Plus sheet, presented everywhere via `shell.openPlus(_:)` and from a
/// locked recipe. Sells recipes only (owner, 2026-12-14: map, routes, alerts and
/// live availability are free; the membership opens the recipes). Calm on
/// purpose, like Nime's paywall: a recipe photo, three lines, two plans, one button.
struct ProUpsellSheet: View {
    var onClose: () -> Void = {}
    /// What asked for the sheet; reported on `auth_prompted` when a signed-out
    /// plan tap opens sign-in.
    var trigger: AnalyticsValue.Trigger? = nil

    @Environment(\.dismiss) private var dismiss
    @Environment(PurchaseStore.self) private var purchases
    @Environment(SessionStore.self) private var session
    @Environment(\.requestAuth) private var requestAuth
    @State private var isChecking = false
    /// The tap that was waiting for sign-in. Consumed the moment the session
    /// appears; overwritten by the next tap; cleared when the sheet closes.
    @State private var pending: PendingAction?

    private enum PendingAction { case buy(Package), restore }

    /// Which card is picked. Yearly by default — it carries the trial.
    enum Choice: String { case yearly, lifetime }
    @State private var choice: Choice = .yearly
    /// One plan up front (yearly); the others sit behind "View all plans".
    @State private var showAllPlans = false

    /// Poll the profile after a purchase — the grant lands a few seconds after the
    /// call returns (RevenueCat's webhook writes subscription_status). On success the
    /// sheet closes.
    private func awaitGrant() async {
        isChecking = true
        for _ in 0..<12 {
            await session.refreshProfile()
            if session.hasFullAccess { break }
            try? await Task.sleep(nanoseconds: 1_500_000_000)
        }
        isChecking = false
        if session.hasFullAccess { close() }
    }

    private func close() { onClose(); dismiss() }

    enum PendingBuyOutcome: Equatable { case alreadyMember, proceed, abandon }

    /// What a pending buy does once sign-in completes. One place, like
    /// `TripStore.isRouteLocked`, so the rule can be tested without a store or a
    /// session: never charge an existing member, and never charge on a profile we
    /// could not read. `hasFullAccess` is false for a profile that never loaded,
    /// which is exactly why the loaded flag is a separate argument.
    static func pendingBuyOutcome(profileLoaded: Bool, hasFullAccess: Bool) -> PendingBuyOutcome {
        guard profileLoaded else { return .abandon }
        return hasFullAccess ? .alreadyMember : .proceed
    }

    /// A tap that waited for sign-in must not charge someone who is already a
    /// member — reinstalled, or bought on the web or the other store. The session
    /// lands before the profile does, so wait for one before deciding. On doubt,
    /// do nothing: a second tap costs a tap, a second charge costs money (iOS
    /// lifetime is non-renewing, so StoreKit will happily sell it twice).
    private func resumePendingBuy(_ package: Package) async {
        isChecking = true
        for attempt in 0..<6 {
            if attempt > 0 { try? await Task.sleep(nanoseconds: 500_000_000) }
            await session.refreshProfile()
            if session.profile != nil { break }
        }
        isChecking = false
        switch Self.pendingBuyOutcome(profileLoaded: session.profile != nil,
                                      hasFullAccess: session.hasFullAccess) {
        case .alreadyMember: close()
        case .proceed: buy(package)
        // Leave the sheet open rather than guess un-subscribed: the person taps again.
        case .abandon: break
        }
    }

    /// Sign-in first, then the store. Signed in already: straight to the store.
    private func buy(_ package: Package?) {
        guard let uid = session.session?.user.id else {
            if let package { pending = .buy(package) }
            AuthView.nextMode = .signUp
            Observability.capture(.authPrompted, [AnalyticsProp.trigger: (trigger ?? .homeRow).rawValue])
            requestAuth()
            return
        }
        Task { if await purchases.purchase(package, userId: uid, source: source) { Haptics.success(); await awaitGrant() } }
    }

    private func restore() {
        guard session.session != nil else {
            pending = .restore
            Observability.capture(.authPrompted, [AnalyticsProp.trigger: AnalyticsValue.Trigger.restore.rawValue])
            requestAuth()
            return
        }
        Task { if await purchases.restore() { await awaitGrant() } }
    }

    var body: some View {
        GeometryReader { geo in
            // iPhone SE and other short screens get a shorter photo, so the plans
            // and the button stay above the fold; the sheet scrolls if it has to.
            let heroHeight = min(300, geo.size.height * (geo.size.height < 640 ? 0.30 : 0.38))
            VStack(spacing: 0) {
                hero.frame(height: heroHeight)
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: Space.s4) {
                        steps
                        purchaseArea
                    }
                    .padding(.horizontal, Space.s4)
                    .padding(.top, Space.s5)
                    .padding(.bottom, Space.s6)
                }
                .scrollBounceBehavior(.basedOnSize)
                .background(Color.cream, in: UnevenRoundedRectangle(topLeadingRadius: Radius.sheet, topTrailingRadius: Radius.sheet))
                .padding(.top, -Radius.sheet)
            }
        }
        .background(Color.cream.ignoresSafeArea())
        .task { await purchases.loadOffering() }
        // The one place `paywall_viewed` is captured: once per presentation, and
        // only for a paywall actually on screen (never for a tap that got sign-in).
        .onAppear { Observability.capture(.paywallViewed, [AnalyticsProp.trigger: source, AnalyticsProp.source: source,
                                                                AnalyticsProp.variant: AnalyticsValue.paywallVariant]) }
        .onChange(of: session.isAuthenticated) { _, authed in
            guard authed, let action = pending else { return }
            pending = nil
            switch action {
            // Restore is safe for an existing member; a buy is not.
            case .buy(let package): Task { await resumePendingBuy(package) }
            case .restore: restore()
            }
        }
    }

    /// `source` on the paywall events: where the sheet was opened from.
    private var source: String { trigger?.rawValue ?? "unknown" }

    /// A recipe photo with the promise on it. Nothing else up here.
    private var hero: some View {
        // Color.clear takes the hero's size; a bare fill image would grow past it on
        // short screens and push the close button and subtitle out of view.
        Color.clear
            .overlay { Image("PaywallHero").resizable().scaledToFill() }
            .clipped()
            .overlay {
                LinearGradient(colors: [.black.opacity(0.25), .clear, .black.opacity(0.65)],
                               startPoint: .top, endPoint: .bottom)
            }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: Space.s1) {
                    Text("Cook with the season.")
                        .font(.ui(28, .semibold)).foregroundStyle(.white)
                    Text("Recipes for what the farms sell now.")
                        .font(.ui(15)).foregroundStyle(.white.opacity(0.88))
                }
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, Space.s5)
                .padding(.bottom, Space.s5 + Radius.sheet)
            }
            .overlay(alignment: .topTrailing) {
                Button { Haptics.tap(); close() } label: {
                    Image(systemName: "xmark").font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 32, height: 32).background(.black.opacity(0.35), in: Circle())
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Close"))
                .padding(.top, Space.s4).padding(.trailing, Space.s2)
            }
            .accessibilityElement(children: .contain)
    }

    /// Three short lines: how the free trial runs (dates from the store's trial
    /// length), or — without a trial — what the membership opens.
    private var steps: some View {
        let trialDays = purchases.yearlyFreeTrialDays
        let rows: [(String, String)]
        if let days = trialDays, choice == .yearly, let price = purchases.yearlyPrice {
            let day = Date.FormatStyle().day().month(.abbreviated)
            let end = Date.now.addingTimeInterval(Double(days) * 86_400)
            var r = [(String(localized: "Today"), String(localized: "Every recipe opens. Nothing to pay today."))]
            // TrialReminder fires two days before the end; only promise it when it can.
            if days > 2 {
                r.append((end.addingTimeInterval(-2 * 86_400).formatted(day), String(localized: "We remind you the trial is ending.")))
            }
            r.append((end.formatted(day), String(localized: "Your year starts at \(price). Cancel any time before.")))
            rows = r
        } else {
            rows = [
                (String(localized: "Seasonal dishes"), String(localized: "Made with what the farms sell this month.")),
                (String(localized: "Preserving"), String(localized: "Jars, freezing and drying, step by step.")),
                (String(localized: "Storing"), String(localized: "Keep your farm haul fresh for longer.")),
            ]
        }
        let isTimeline = trialDays != nil && choice == .yearly
        return VStack(alignment: .leading, spacing: Space.s3) {
            Text(isTimeline ? String(localized: "How your free trial works") : String(localized: "What membership opens"))
                .font(.ui(17, .semibold)).foregroundStyle(Color.ink)
            ForEach(Array(rows.enumerated()), id: \.offset) { i, row in
                HStack(alignment: .top, spacing: Space.s3) {
                    Image(systemName: isTimeline ? "\(i + 1).circle.fill" : "checkmark.circle.fill")
                        .font(.system(size: 20))
                        .foregroundStyle(i == 0 ? Color.farmGreen : Color.farmGreenMap)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(row.0).font(.ui(15, .semibold)).foregroundStyle(Color.ink)
                        Text(row.1).font(.ui(14)).foregroundStyle(Color.inkMuted)
                    }
                    .fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    @ViewBuilder
    private var purchaseArea: some View {
        if let error = purchases.purchaseError {
            Text(error).font(.ui(14, .medium)).foregroundStyle(Color.warnRed)
                .multilineTextAlignment(.center).frame(maxWidth: .infinity)
        }
        if purchases.isPurchasing || isChecking {
            ProgressView().tint(Color.farmGreen).padding(.vertical, Space.s6).frame(maxWidth: .infinity)
        } else if purchases.productsUnavailable {
            VStack(spacing: 10) {
                Text("Memberships can't be loaded right now.")
                    .font(.ui(14, .medium)).foregroundStyle(Color.inkMuted)
                    .multilineTextAlignment(.center)
                Button("Try again") { Haptics.tap(); Task { await purchases.loadOffering(force: true) } }
                    .font(.ui(15, .semibold)).foregroundStyle(Color.farmGreenMap)
            }
            .frame(maxWidth: .infinity)
        } else if let yearlyPrice = purchases.yearlyPrice {
            // nil for anyone who won't actually receive a trial (eligibility is
            // checked, see `yearlyFreeTrialDays`): never advertise a trial someone won't get.
            let trialDays = purchases.yearlyFreeTrialDays
            VStack(spacing: Space.s3) {
                HStack(spacing: Space.s2) {
                    planCard(.yearly, title: String(localized: "Yearly"),
                             price: String(localized: "\(yearlyPrice) / year"),
                             detail: purchases.yearlyWeeklyPrice.map { String(localized: "\($0) per week") },
                             badge: String(localized: "Best value"))
                    if showAllPlans, let lifetime = purchases.lifetimePrice {
                        planCard(.lifetime, title: String(localized: "Lifetime"), price: lifetime,
                                 detail: String(localized: "Pay once"))
                    }
                }
                if !showAllPlans, purchases.lifetimePrice != nil {
                    Button(String(localized: "View all plans")) {
                        Haptics.tap()
                        withAnimation(.snappy) { showAllPlans = true }
                    }
                    .font(.ui(14, .medium)).foregroundStyle(Color.farmGreen)
                }
                ctaButton(trialDays: trialDays)
                if choice == .yearly {
                    Label("No commitment, cancel anytime", systemImage: "checkmark")
                        .font(.ui(13, .medium)).foregroundStyle(Color.farmGreen)
                }
                // Only for someone who would get a trial: without one, the main
                // button already buys straight away. Hidden until the store has the product.
                if choice == .yearly, trialDays != nil, let noTrial = purchases.yearlyNoTrialPackage {
                    Button { Haptics.tap(); buy(noTrial) } label: {
                        VStack(spacing: 2) {
                            Text("Skip the trial – pay less").font(.ui(15, .semibold))
                            Text("\(noTrial.storeProduct.localizedPriceString) / year, no free trial").font(.ui(12))
                        }
                        .foregroundStyle(Color.farmGreen)
                        .frame(maxWidth: .infinity).padding(.vertical, 10)
                        .overlay(Capsule().stroke(Color.farmGreenMap, lineWidth: 1.5))
                    }
                    .buttonStyle(.plain)
                }
                Text(legalLine(yearlyPrice: yearlyPrice, trialDays: trialDays))
                    .font(.ui(12)).foregroundStyle(Color.inkMuted)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: Space.s4) {
                    Button("Restore purchases") { Haptics.tap(); restore() }
                    Link("Terms", destination: URL(string: "https://farmsy.app/terms")!)
                    Link("Privacy", destination: URL(string: "https://farmsy.app/privacy")!)
                }
                .font(.ui(13)).foregroundStyle(Color.inkMuted)
            }
            .padding(.top, Space.s2)
        } else {
            ProgressView().tint(Color.farmGreen).padding(.vertical, Space.s6).frame(maxWidth: .infinity)
        }
    }

    /// One plan card. Yearly shows alone until "View all plans" is tapped.
    private func planCard(_ c: Choice, title: String, price: String, detail: String?, badge: String? = nil) -> some View {
        let on = choice == c
        return Button {
            Haptics.tap()
            choice = c
            Observability.capture(.planSelected, [AnalyticsProp.plan: c.rawValue, AnalyticsProp.source: source,
                                                  AnalyticsProp.variant: AnalyticsValue.paywallVariant])
        } label: {
            VStack(spacing: 4) {
                Text(title).font(.ui(14, on ? .semibold : .medium))
                    .foregroundStyle(on ? Color.farmGreen : Color.ink)
                Text(price).font(.ui(20, .semibold)).foregroundStyle(Color.ink)
                    .minimumScaleFactor(0.6).lineLimit(1)
                if let detail {
                    Text(detail).font(.ui(12, .medium)).foregroundStyle(c == .yearly ? Color.farmGreen : Color.inkMuted)
                        .minimumScaleFactor(0.7).lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 4)
            .padding(.vertical, 14)
            .background(on ? Color.farmGreenSoft : Color.surface,
                        in: RoundedRectangle(cornerRadius: Radius.tile, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: Radius.tile, style: .continuous)
                    .stroke(on ? Color.farmGreenMap : Color.hairline, lineWidth: on ? 2 : 1)
            )
            .overlay(alignment: .top) {
                if let badge {
                    Text(badge).font(.ui(11, .semibold)).foregroundStyle(.white)
                        .padding(.horizontal, 9).frame(height: 22)
                        .background(Color.farmGreenMap, in: Capsule())
                        .fixedSize()
                        .offset(y: -11)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func ctaButton(trialDays: Int?) -> some View {
        let label: String
        switch choice {
        case .yearly:
            // The length comes from the store; "week" only when it is one.
            switch trialDays {
            case nil: label = String(localized: "Get yearly")
            case 7?: label = String(localized: "Start my free week")
            case let days?: label = String(localized: "Try free for \(days) days")
            }
        case .lifetime: label = String(localized: "Buy lifetime access")
        }
        return Button {
            Haptics.tap()
            switch choice {
            case .yearly: buy(purchases.yearlyPackage)
            case .lifetime: buy(purchases.lifetimePackage)
            }
        } label: {
            Text(label).font(.ui(17, .semibold))
                .foregroundStyle(Color.ink)
                .frame(maxWidth: .infinity).padding(.vertical, 17)
                // Solid pumpkin: the one warm colour on a green page, no gradient or glow.
                .background(Color.pumpkin, in: Capsule())
        }
        .buttonStyle(.plain)
    }

    /// Apple's auto-renew disclosure for the picked plan (guideline 3.1.2).
    private func legalLine(yearlyPrice: String, trialDays: Int?) -> String {
        switch choice {
        case .lifetime:
            return String(localized: "One payment. Never renews, nothing to cancel.")
        case .yearly:
            if let days = trialDays {
                return String(localized: "\(days) days free, then \(yearlyPrice) per year. Renews automatically unless you cancel at least 24 hours before the trial ends, in your App Store settings.")
            }
            return String(localized: "\(yearlyPrice) per year. Renews automatically unless you cancel at least 24 hours before the period ends, in your App Store settings.")
        }
    }

}
