/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free once `toolsFree` is on. It flips together with the
/// website's free tier, when recipes go live: change the release value here
/// and in android core/Access.kt.
/// ponytail: compile-time switch; DEBUG shows the free world so it can be
/// tested, release keeps today's gates until the flip.
enum Access {
    #if DEBUG
    static let toolsFree = true
    #else
    static let toolsFree = false
    #endif

    static func hasTools(member: Bool) -> Bool { toolsFree || member }
}
