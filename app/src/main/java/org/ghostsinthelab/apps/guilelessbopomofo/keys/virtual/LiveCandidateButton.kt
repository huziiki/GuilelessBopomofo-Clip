/*
 * Guileless Bopomofo — live candidates addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.keys.virtual

import org.ghostsinthelab.apps.guilelessbopomofo.events.ImeAction
import org.ghostsinthelab.apps.guilelessbopomofo.keys.ImeHost
import org.ghostsinthelab.apps.guilelessbopomofo.keys.VirtualKey
import org.ghostsinthelab.apps.guilelessbopomofo.utils.Vibratable

/** One of the words offered while Bopomofo is being typed. */
class LiveCandidateButton(private val text: String) : VirtualKey {
    override fun onDown(host: ImeHost) {
        performVibration(host.context, Vibratable.VibrationStrength.LIGHT)
    }

    override fun onTap(host: ImeHost) {
        if (text.isNotEmpty()) host.dispatch(ImeAction.LiveCandidateSelected(text))
    }
}
