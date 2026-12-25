/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.ui.ime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PinnedClipSwipeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aSwipe_isNotATap() {
        var taps = 0
        compose.setContent {
            IgnoreSwipes { Text("clip", Modifier.fillMaxWidth().clickable { taps++ }) }
        }

        compose.onNodeWithText("clip").performTouchInput { swipeLeft(startX = right - 5f, endX = left + 5f) }
        compose.runOnIdle { assertEquals(0, taps) }

        compose.onNodeWithText("clip").performClick()
        compose.runOnIdle { assertEquals(1, taps) }
    }
}
