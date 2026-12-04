// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class PostureTest {

    @Test fun bookFoldAndFlip_noHingeIsFolded_oneHingeIsUnfolded() {
        assertEquals(Screen.COVER, Posture.classify(hinges = 0, trifold = false))
        assertEquals(Screen.INNER, Posture.classify(hinges = 1, trifold = false))
    }

    @Test fun trifold_zeroOneTwoHinges_mapToFoldedPartialFull() {
        assertEquals(Screen.COVER, Posture.classify(hinges = 0, trifold = true))
        assertEquals(Screen.PARTIAL, Posture.classify(hinges = 1, trifold = true))
        assertEquals(Screen.INNER, Posture.classify(hinges = 2, trifold = true))
    }

    @Test fun unknownTrifold_firstTwoHingeReadingCountsAsFullyUnfolded() {
        // Before the device is known to be a trifold, two hinges still means fully open.
        assertEquals(Screen.INNER, Posture.classify(hinges = 2, trifold = false))
    }

    @Test fun nonsenseCounts_areSafe() {
        assertEquals(Screen.COVER, Posture.classify(hinges = -1, trifold = true))
        assertEquals(Screen.INNER, Posture.classify(hinges = 3, trifold = true))
    }
}
