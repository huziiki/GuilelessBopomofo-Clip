/*
 * Guileless Bopomofo
 * Copyright (C) 2025.  YOU, Hui-Hong <hiroshi@miyabi-hiroshi.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.ghostsinthelab.apps.guilelessbopomofo.keys.virtual

import android.content.Context
import org.ghostsinthelab.apps.guilelessbopomofo.events.ImeAction
import org.ghostsinthelab.apps.guilelessbopomofo.keys.ImeHost
import org.ghostsinthelab.apps.guilelessbopomofo.keys.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class SpaceKeySwipeTest {
    private class RecordingHost : ImeHost {
        val actions = mutableListOf<ImeAction>()
        override val context: Context get() = error("a swipe should not need a Context")
        override fun dispatch(action: ImeAction) {
            actions += action
        }
    }

    private val host = RecordingHost()

    @Test
    fun aSwipeEitherWay_asksForEnglish_andTypesNoSpace() {
        SpaceKey.onSwipe(host, SwipeDirection.LEFT)
        SpaceKey.onSwipe(host, SwipeDirection.RIGHT)
        assertEquals(listOf<ImeAction>(ImeAction.SpaceKeySwiped, ImeAction.SpaceKeySwiped), host.actions)
    }
}
