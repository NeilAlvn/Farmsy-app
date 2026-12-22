/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free. Flipped on 22 Dec 2026 in 1.7.1 / 1.0.9, together
/// with the website's free tier (android core/Access.kt is the twin).
/// ponytail: kept as a switch so a tool can go back behind Plus in one place.
enum Access {
    static let toolsFree = true

    static func hasTools(member: Bool) -> Bool { toolsFree || member }
}
