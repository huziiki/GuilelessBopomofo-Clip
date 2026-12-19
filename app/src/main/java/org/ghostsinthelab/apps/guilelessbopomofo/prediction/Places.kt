/*
 * Guileless Bopomofo — place names addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.util.Log
import java.io.IOException

/**
 * Words found by one key per character, the first Bopomofo mark of each: Taiwan's place names
 * (ㄐㄧㄕ is 嘉義市, assets/places.tsv from places/make.py) and common words (ㄒㄨ is 希望,
 * assets/abbreviations.tsv from abbreviations/make.py).
 */
class Places(private val context: Context, private val asset: String = PLACES) {
    private val table: Map<String, List<String>> by lazy { load() }

    /** The places whose characters begin with [marks], one mark each; tones are passed over. */
    fun forMarks(marks: String): List<String> {
        val key = marks.filterNot { it in TONES }
        if (key.length < MIN_LENGTH) return emptyList()
        return table[key].orEmpty()
    }

    private fun load(): Map<String, List<String>> = try {
        context.assets.open(asset).bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split(' ')
            }.toMap()
        }
    } catch (e: IOException) {
        Log.w(TAG, "No $asset", e)
        emptyMap()
    }

    companion object {
        const val PLACES = "places.tsv"
        const val WORDS = "abbreviations.tsv"
        private const val TAG = "Places"
        private const val MIN_LENGTH = 2
        private const val TONES = "ˊˇˋ˙ˉ "
    }
}
