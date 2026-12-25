/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.ui.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipSwipeTest {
    private fun deletes(offset: Float, velocity: Float = 0f, width: Int = 700) =
        swipeDeletes(offset, width, velocity, flick = 900f)

    @Test
    fun aSwipeRight_farEnoughOrFlicked_deletes() {
        assertTrue(deletes(offset = 200f))
        assertTrue(deletes(offset = 40f, velocity = 1500f))
    }

    @Test
    fun aShortSlowSwipe_orOneTakenBack_doesNot() {
        assertFalse(deletes(offset = 100f))
        assertFalse(deletes(offset = 300f, velocity = -1500f))
    }

    @Test
    fun aSwipeLeft_orARowNotYetMeasured_doesNot() {
        assertFalse(deletes(offset = 0f, velocity = -1500f))
        assertFalse(deletes(offset = 0f, velocity = 1500f))
        assertFalse(deletes(offset = 200f, width = 0))
    }
}
