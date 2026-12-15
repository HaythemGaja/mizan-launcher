package com.mizan.launcher.core

/**
 * Profile display names (v1.9) — pure codec, no Android imports.
 *
 * Each profile may carry a user-chosen name (set in Settings ›
 * Lock & profiles with the D-pad keyboard). The codec owns every
 * rule about what a name may be, so the Settings UI, the status-bar
 * profile tile, the switch menu/toasts and the Guest pill all agree:
 *
 * - [normalize] is what gets STORED: trimmed, internal whitespace
 *   runs collapsed to one space, capped at [MAX_LEN] characters.
 *   A name that normalizes to empty means "no custom name" — the
 *   profile falls back to its default label (see [display]).
 * - [display] is what gets SHOWN: the custom name when one exists,
 *   otherwise the default — "Guest" for the guest-flagged profile,
 *   "Profile N" for a personal one.
 *
 * Renaming changes the label ONLY: the guest flag, the gates and
 * every per-profile setting are keyed by profile NUMBER, never by
 * name, so a rename can never disturb them.
 */
object ProfileNames {

    /** Hard cap on a stored custom name (characters, after normalize). */
    const val MAX_LEN = 16

    /** The default label for a profile with no custom name. */
    fun defaultLabel(profile: Int, isGuest: Boolean): String =
        if (isGuest) "Guest" else "Profile $profile"

    /**
     * Normalize raw keyboard input into a storable custom name.
     * Returns "" when nothing usable remains (blank / whitespace
     * only) — callers store "" to mean "back to the default label".
     */
    fun normalize(raw: String?): String {
        if (raw == null) return ""
        val collapsed = raw.trim().replace(Regex("\\s+"), " ")
        if (collapsed.isEmpty()) return ""
        return if (collapsed.length > MAX_LEN) {
            collapsed.substring(0, MAX_LEN).trimEnd()
        } else {
            collapsed
        }
    }

    /** The name to show for [profile] everywhere a label appears. */
    fun display(customName: String?, profile: Int, isGuest: Boolean): String {
        val custom = normalize(customName)
        return if (custom.isNotEmpty()) custom else defaultLabel(profile, isGuest)
    }

    /**
     * Picker labels for [profiles] (parallel to [displayNames], already
     * resolved via [display]): every label is UNIQUE, so a picker can
     * map the tapped label back by index exactly — two profiles sharing
     * a display name (or one named "None", the Guest picker's
     * no-guest entry) gain a `(Profile N)` suffix. The suffix loop
     * runs until the label is unused, so a name that itself ends with
     * `(Profile N)` (e.g. profiles "Kids", "Kids", "Kids (Profile 1)")
     * can never collide with a generated suffix either.
     */
    fun pickerLabels(profiles: List<Int>, displayNames: List<String>): List<String> {
        val used = HashSet<String>()
        return profiles.mapIndexed { i, p ->
            val name = displayNames.getOrElse(i) { defaultLabel(p, false) }
            var label = if (name == "None" || displayNames.count { it == name } > 1) {
                "$name (Profile $p)"
            } else {
                name
            }
            while (!used.add(label)) label = "$label (Profile $p)"
            label
        }
    }
}
