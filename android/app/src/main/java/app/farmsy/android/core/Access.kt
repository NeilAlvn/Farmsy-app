package app.farmsy.android.core

/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free. Flipped on 22 Dec 2026 in 1.7.1 / 1.0.9, together
/// with the website's free tier and Farmsy/Core/Access.swift.
/// ponytail: kept as a switch so a tool can go back behind Plus in one place.
object Access {
    val TOOLS_FREE: Boolean = true
    fun hasTools(member: Boolean): Boolean = TOOLS_FREE || member
}
