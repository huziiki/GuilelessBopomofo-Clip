/*
 * Guileless Bopomofo — text editing keys addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.keys.virtual

import org.ghostsinthelab.apps.guilelessbopomofo.events.ImeAction
import org.ghostsinthelab.apps.guilelessbopomofo.keys.ImeHost
import org.ghostsinthelab.apps.guilelessbopomofo.keys.VirtualKey
import org.ghostsinthelab.apps.guilelessbopomofo.ui.ime.EditKey
import org.ghostsinthelab.apps.guilelessbopomofo.utils.Vibratable

/** A key of the text editing panel; the arrows and deletes repeat while held. */
class EditVirtualKey(private val key: EditKey) : VirtualKey {
    override val repeatsWhileHeld: Boolean = key.repeats

    override fun onDown(host: ImeHost) {
        performVibration(host.context, Vibratable.VibrationStrength.LIGHT)
    }

    override fun onTap(host: ImeHost) {
        host.dispatch(ImeAction.EditKeyTapped(key))
    }

    override fun onRepeat(host: ImeHost) {
        host.dispatch(ImeAction.EditKeyTapped(key))
    }
}
