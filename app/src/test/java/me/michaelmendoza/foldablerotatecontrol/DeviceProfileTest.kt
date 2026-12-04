// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceProfileTest {

    private val phone = DeviceProfile(foldable = false, trifold = false, hasPartial = false)
    private val bookFold = DeviceProfile(foldable = true, trifold = false, hasPartial = false)
    private val trifoldNoMiddle = DeviceProfile(foldable = true, trifold = true, hasPartial = false)
    private val trifoldWithMiddle = DeviceProfile(foldable = true, trifold = true, hasPartial = true)

    @Test fun singleScreenDevice_showsOneSettingCalledScreen() {
        assertEquals(listOf(Screen.INNER), phone.screens)
        assertEquals("Screen", phone.label(Screen.INNER))
    }

    @Test fun bookFoldOrFlip_showsUnfoldedAndFolded() {
        assertEquals(listOf(Screen.INNER, Screen.COVER), bookFold.screens)
        assertEquals(listOf("Unfolded", "Folded"), bookFold.screens.map(bookFold::label))
    }

    @Test fun trifoldWithoutTwoPanelMode_looksLikeABookFold() {
        assertEquals(listOf(Screen.INNER, Screen.COVER), trifoldNoMiddle.screens)
        assertEquals(listOf("Unfolded", "Folded"), trifoldNoMiddle.screens.map(trifoldNoMiddle::label))
    }

    @Test fun trifoldWithTwoPanelMode_showsThreePositions() {
        assertEquals(listOf(Screen.INNER, Screen.PARTIAL, Screen.COVER), trifoldWithMiddle.screens)
        assertEquals(
            listOf("Fully unfolded", "Partly unfolded", "Folded"),
            trifoldWithMiddle.screens.map(trifoldWithMiddle::label),
        )
    }
}
