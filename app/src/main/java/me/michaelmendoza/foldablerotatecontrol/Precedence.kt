// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

/**
 * The precedence rules, as a pure function so they can be unit-tested without a device.
 *
 * Order, highest first:
 * 1. Rotation control turned off: override nothing.
 * 2. Phone rotation locked: the app's own lock choice, else the global choice, decides whether the
 *    lock overrides our settings. If it does, override nothing.
 * 3. The foreground app's rule for this screen.
 * 4. The screen's default.
 */
object Precedence {
    fun resolve(
        enabled: Boolean,
        phoneAutoRotate: Boolean,
        lockOverridesGlobal: Boolean,
        appLockOverrides: Boolean?,
        appMode: Mode?,
        screenMode: Mode,
    ): Resolution {
        if (!enabled) return Resolution(Mode.APP_DEFAULT, fromAppRule = false)
        if (!phoneAutoRotate && (appLockOverrides ?: lockOverridesGlobal)) {
            return Resolution(Mode.APP_DEFAULT, fromAppRule = false, phoneLocked = true)
        }
        return if (appMode != null) Resolution(appMode, fromAppRule = true)
        else Resolution(screenMode, fromAppRule = false)
    }
}
