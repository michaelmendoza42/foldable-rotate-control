// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the precedence invariants over every combination of inputs, plus a few named cases
 * that document intent.
 */
class PrecedenceTest {

    private data class Case(
        val enabled: Boolean,
        val autoRotate: Boolean,
        val lockOverridesGlobal: Boolean,
        val appLockOverrides: Boolean?,
        val appMode: Mode?,
        val screenMode: Mode,
    ) {
        fun run() = Precedence.resolve(enabled, autoRotate, lockOverridesGlobal, appLockOverrides, appMode, screenMode)
    }

    private val bools = listOf(true, false)
    private val allCases: List<Case> = buildList {
        for (enabled in bools) for (auto in bools) for (global in bools)
            for (appLock in listOf(null, true, false))
                for (appMode in listOf<Mode?>(null) + Mode.entries)
                    for (screenMode in Mode.entries)
                        add(Case(enabled, auto, global, appLock, appMode, screenMode))
    }

    @Test fun matrixIsComplete() {
        assertEquals(2 * 2 * 2 * 3 * 5 * 4, allCases.size)
    }

    @Test fun turnedOff_neverOverridesAnything() {
        allCases.filter { !it.enabled }.forEach { c ->
            assertEquals(c.toString(), Resolution(Mode.APP_DEFAULT, fromAppRule = false), c.run())
        }
    }

    @Test fun autoRotateOn_lockSettingsNeverMatter() {
        allCases.filter { it.enabled && it.autoRotate }.forEach { c ->
            val baseline = c.copy(lockOverridesGlobal = true, appLockOverrides = null).run()
            assertEquals(c.toString(), baseline, c.run())
            assertFalse(c.toString(), c.run().phoneLocked)
        }
    }

    @Test fun locked_appChoiceBeatsGlobalChoice() {
        allCases.filter { it.enabled && !it.autoRotate }.forEach { c ->
            val lockOverrides = c.appLockOverrides ?: c.lockOverridesGlobal
            val r = c.run()
            if (lockOverrides) {
                assertEquals(c.toString(), Resolution(Mode.APP_DEFAULT, fromAppRule = false, phoneLocked = true), r)
            } else {
                assertFalse(c.toString(), r.phoneLocked)
            }
        }
    }

    @Test fun whenOurSettingsApply_appRuleBeatsScreenDefault() {
        allCases.filter { it.enabled && !it.run().phoneLocked }.forEach { c ->
            val r = c.run()
            if (c.appMode != null) {
                assertEquals(c.toString(), Resolution(c.appMode, fromAppRule = true), r)
            } else {
                assertEquals(c.toString(), Resolution(c.screenMode, fromAppRule = false), r)
            }
        }
    }

    // Named cases: the decisions made on 2026-12-03.

    @Test fun sidewaysVerticalVideo_lockingRotationHoldsTheScreen() {
        val r = Precedence.resolve(enabled = true, phoneAutoRotate = false, lockOverridesGlobal = true,
            appLockOverrides = null, appMode = null, screenMode = Mode.AUTO)
        assertTrue(r.phoneLocked)
        assertEquals(Mode.APP_DEFAULT, r.mode)
    }

    @Test fun gameForcedLandscape_canOverrideTheLockForThatAppOnly() {
        val game = Precedence.resolve(enabled = true, phoneAutoRotate = false, lockOverridesGlobal = true,
            appLockOverrides = false, appMode = Mode.LANDSCAPE, screenMode = Mode.AUTO)
        assertEquals(Resolution(Mode.LANDSCAPE, fromAppRule = true), game)

        val otherApp = Precedence.resolve(enabled = true, phoneAutoRotate = false, lockOverridesGlobal = true,
            appLockOverrides = null, appMode = null, screenMode = Mode.AUTO)
        assertTrue(otherApp.phoneLocked)
    }
}
