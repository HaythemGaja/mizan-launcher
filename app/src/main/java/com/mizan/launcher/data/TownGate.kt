package com.mizan.launcher.data

/**
 * tvtown-merge Phase 2 (v3.24): the app-launch gate contract a
 * Sreeb host registers for TV Town surfaces whose instances it
 * does not create — the universal search page (TvKeyboard is
 * package-private town code and builds its own views deep
 * inside Home's search flow, so the gate cannot be handed to
 * an instance). The Cinema host registers itself while it is
 * in front and unregisters on pause; null = no gate, and the
 * search page launches apps exactly as upstream.
 *
 * The launch proceeds only when [proceed] runs — the same
 * contract as HomeView.LaunchGate, which covers the launches
 * out of HomeView itself (dock + All Apps grid).
 */
fun interface TownLaunchGate {
    fun check(pkg: String, label: String, proceed: Runnable)
}

object TownGate {
    /** The search page's launch gate (Sreeb's app lock, via the Cinema host). */
    @JvmField
    @Volatile
    var searchGate: TownLaunchGate? = null
}
