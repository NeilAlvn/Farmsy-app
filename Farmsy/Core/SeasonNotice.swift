import CoreLocation
import Foundation
import UserNotifications

/// "In season now": one local notification on Saturday at 09:30, when farm
/// shops get their visits, about a product that just came into season. A tap
/// opens the Season tab.
///
/// No server: every time the app goes to the background it reads the season
/// feed and (re)queues the one request under a fixed id, so there is never
/// more than one pending, and Saturday fires it at most once a week. A product
/// is only announced once (remembered for 12 notifications); when the feed has
/// nothing new, nothing is queued.
///
/// ponytail: only the next Saturday is queued, so someone who never opens the
/// app again gets one notification, not one a week. Queue a few weeks ahead
/// from the season calendar if lapsed users turn out to need more nudges.
enum SeasonNotice {
    static let id = "season-weekly"
    /// The Profile switch. Missing means on.
    static let toggleKey = "seasonNotifications"
    /// `userInfo` key carrying the product slug.
    static let payloadKey = "season"
    private static let pendingKey = "seasonNoticePending"       // "<slug>|<unix fire time>"
    private static let announcedKey = "seasonNoticeAnnounced"   // slugs already sent, oldest first
    private static let memory = 12

    struct Pick: Equatable {
        let slug: String
        let name: String
        /// Farms within the search radius that list it; nil when unknown
        /// (no location, or the farm produce not loaded).
        let count: Int?
    }

    /// What to announce: the week's hero, else the first product that just
    /// arrived, skipping all-year products, anything already announced, and
    /// anything no farm near you sells (an unknown count still goes).
    static func pick(_ feed: SeasonFeed, announced: Set<String>, nearby: (SeasonalItem) -> Int?) -> Pick? {
        var seen = Set<String>()
        let candidates = ([feed.hero?.item].compactMap { $0 } + feed.arriving)
            .filter { seen.insert($0.slug).inserted && $0.months.count < 12 && !announced.contains($0.slug) }
        for item in candidates {
            let n = nearby(item)
            if n != 0 { return Pick(slug: item.slug, name: item.label, count: n) }
        }
        return nil
    }

    /// The next Saturday 09:30 strictly after `now`, local time.
    static func nextFire(after now: Date, calendar: Calendar = .current) -> Date {
        calendar.nextDate(after: now, matching: DateComponents(hour: 9, minute: 30, weekday: 7),
                          matchingPolicy: .nextTime) ?? now.addingTimeInterval(7 * 86_400)
    }

    /// The announced list once a queued notification whose time has passed is
    /// counted as sent. Nil when nothing changed.
    static func settle(announced: [String], pending: String?, now: Date) -> [String]? {
        guard let pending, let bar = pending.lastIndex(of: "|"),
              let at = TimeInterval(pending[pending.index(after: bar)...]),
              at <= now.timeIntervalSince1970 else { return nil }
        return Array((announced + [String(pending[..<bar])]).suffix(memory))
    }

    @MainActor
    static func refresh(farms: FarmsStore, location: CLLocation?) async {
        let d = UserDefaults.standard
        let center = UNUserNotificationCenter.current()
        if let settled = settle(announced: d.stringArray(forKey: announcedKey) ?? [],
                                pending: d.string(forKey: pendingKey), now: .now) {
            d.set(settled, forKey: announcedKey)
            d.removeObject(forKey: pendingKey)
        }
        func clear() {
            center.removePendingNotificationRequests(withIdentifiers: [id])
            d.removeObject(forKey: pendingKey)
        }
        let status = await center.notificationSettings().authorizationStatus
        guard d.object(forKey: toggleKey) as? Bool ?? true, status == .authorized || status == .provisional else {
            return clear()
        }
        await SeasonFeedStore.shared.load()
        guard let feed = SeasonFeedStore.shared.feed else { return }   // offline: keep what is queued
        await farms.loadFlagsIfNeeded()
        let radius = d.object(forKey: "searchRadiusKm") as? Double ?? 15
        let pick = pick(feed, announced: Set(d.stringArray(forKey: announcedKey) ?? [])) { item in
            guard let location, farms.flagsLoaded else { return nil }
            let product = ShoppingItem(id: item.slug, nl: item.nl, en: item.en, terms: item.terms, category: nil, image: nil)
            return FarmsStore.productsNearby(items: [product], pins: farms.pins, produce: farms.produceByOsm,
                                             origin: location.coordinate, radiusKm: radius).first?.count ?? 0
        }
        guard let pick else { return clear() }

        let fire = nextFire(after: .now)
        let content = UNMutableNotificationContent()
        content.title = String(localized: "In season now: \(pick.name)")
        content.body = switch pick.count {
        case nil: String(localized: "See what's fresh at farms near you this week.")
        case 1: String(localized: "1 farm near you has it")
        case let n?: String(localized: "\(n) farms near you have it")
        }
        content.sound = .default
        content.userInfo = [payloadKey: pick.slug]
        let when = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
        try? await center.add(UNNotificationRequest(identifier: id, content: content,
                                                    trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: false)))
        let stamp = "\(pick.slug)|\(Int(fire.timeIntervalSince1970))"
        guard d.string(forKey: pendingKey) != stamp else { return }
        d.set(stamp, forKey: pendingKey)
        Observability.capture(.seasonNotificationScheduled, [AnalyticsProp.product: pick.slug])
    }
}
