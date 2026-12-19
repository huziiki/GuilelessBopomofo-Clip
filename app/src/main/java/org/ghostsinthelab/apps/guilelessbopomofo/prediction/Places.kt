/*
 * Guileless Bopomofo — place names addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.util.Log
import java.io.IOException

/**
 * Taiwan's counties, cities, townships and districts, found by one key per character: the
 * first Bopomofo mark of each (ㄐㄧㄕ is 嘉義市). From assets/places.tsv (places/make.py).
 */
class Places(private val context: Context) {
    private val table: Map<String, List<String>> by lazy { load() }

    /** The places whose characters begin with [marks], one mark each; tones are passed over. */
    fun forMarks(marks: String): List<String> {
        val key = marks.filterNot { it in TONES }
        if (key.length < MIN_LENGTH) return emptyList()
        return table[key].orEmpty()
    }

    private fun load(): Map<String, List<String>> = try {
        context.assets.open(ASSET).bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split(' ')
            }.toMap()
        }
    } catch (e: IOException) {
        Log.w(TAG, "No place names", e)
        emptyMap()
    }

    private companion object {
        const val ASSET = "places.tsv"
        const val TAG = "Places"
        const val MIN_LENGTH = 2
        const val TONES = "ˊˇˋ˙ˉ "
    }
}
