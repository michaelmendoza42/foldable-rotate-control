// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import android.content.Context
import android.content.pm.PackageManager

/** Which settings this device needs. */
data class DeviceProfile(
    /** Has at least one hinge (book-style fold, flip or trifold). */
    val foldable: Boolean,
    /** Has two hinges (has reported two folding features at once). */
    val trifold: Boolean,
    /** Trifold that also has a usable two-panel mode (has reported exactly one hinge). */
    val hasPartial: Boolean,
) {
    val screens: List<Screen>
        get() = when {
            !foldable -> listOf(Screen.INNER)
            hasPartial -> listOf(Screen.INNER, Screen.PARTIAL, Screen.COVER)
            else -> listOf(Screen.INNER, Screen.COVER)
        }

    /** User-facing name for a screen. */
    fun label(screen: Screen): String = when {
        !foldable -> "Screen"
        screen == Screen.COVER -> "Folded"
        screen == Screen.PARTIAL -> "Partly unfolded"
        hasPartial -> "Fully unfolded"
        else -> "Unfolded"
    }
}

/** Pure mapping from what WindowManager reports to which screen setting applies. Unit-tested. */
object Posture {
    /**
     * @param hinges folding features crossing the current screen (0 = folded / cover screen).
     * @param trifold whether this device is known to have two hinges.
     */
    fun classify(hinges: Int, trifold: Boolean): Screen = when {
        hinges <= 0 -> Screen.COVER
        hinges == 1 && trifold -> Screen.PARTIAL
        else -> Screen.INNER
    }
}

/**
 * Learns what kind of device this is.
 *
 * Foldable = has a hinge sensor, or WindowManager has reported a hinge here before.
 * Trifold and its two-panel mode are learned from WindowManager readings and remembered.
 */
object Device {
    private const val KEY_MAX_HINGES = "device.maxHinges"
    private const val KEY_SEEN_ONE_HINGE = "device.seenOneHinge"

    fun profile(context: Context): DeviceProfile {
        val prefs = Rules(context).prefs
        val maxHinges = prefs.getInt(KEY_MAX_HINGES, 0)
        val trifold = maxHinges >= 2
        val foldable = trifold || maxHinges >= 1 ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
        return DeviceProfile(foldable, trifold, hasPartial = trifold && prefs.getBoolean(KEY_SEEN_ONE_HINGE, false))
    }

    /** Called by the service with each WindowManager reading. Returns true if the profile changed. */
    fun recordHinges(context: Context, hinges: Int): Boolean {
        val prefs = Rules(context).prefs
        val edit = prefs.edit()
        var changed = false
        if (hinges > prefs.getInt(KEY_MAX_HINGES, 0)) { edit.putInt(KEY_MAX_HINGES, hinges); changed = true }
        if (hinges == 1 && !prefs.getBoolean(KEY_SEEN_ONE_HINGE, false)) { edit.putBoolean(KEY_SEEN_ONE_HINGE, true); changed = true }
        if (changed) edit.apply()
        return changed
    }
}
