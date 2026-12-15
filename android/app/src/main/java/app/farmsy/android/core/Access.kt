package app.farmsy.android.core

import app.farmsy.android.BuildConfig

/// What is free. Farmsy Plus means recipes; every tool (routes, alerts, live
/// availability) is free once TOOLS_FREE is on. Flips with the website's free
/// tier, together with Farmsy/Core/Access.swift.
/// ponytail: compile-time switch; debug shows the free world, release keeps today's gates.
object Access {
    val TOOLS_FREE: Boolean = BuildConfig.DEBUG
    fun hasTools(member: Boolean): Boolean = TOOLS_FREE || member
}
