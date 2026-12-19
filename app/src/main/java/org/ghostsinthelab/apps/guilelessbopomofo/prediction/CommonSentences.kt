/*
 * Guileless Bopomofo — common spoken sentences addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.util.Log
import org.ghostsinthelab.apps.guilelessbopomofo.ChewingBridge
import java.io.IOException

/**
 * Everyday spoken sentences, such as 我們幾點出發, put into libchewing's user dictionary so
 * typing only their initials finds them whole. Read from assets/common_sentences.tsv
 * (sentence, tab, Bopomofo, as common-sentences/make.py writes it); added again only when that
 * list changes, so a sentence the user removed stays removed until then.
 */
object CommonSentences {
    private const val TAG = "CommonSentences"
    private const val ASSET = "common_sentences.tsv"
    private const val PREFS = "common_sentences"
    private const val KEY_INSTALLED = "installed_list_hash"

    /** Adds the list to the connected context if it was not added yet. True if it added some. */
    fun installIfNeeded(context: Context): Boolean {
        val text = try {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            Log.w(TAG, "No common sentences", e)
            return false
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hash = text.hashCode()
        if (prefs.getInt(KEY_INSTALLED, 0) == hash) return false

        var added = 0
        text.lineSequence().mapNotNull { line ->
            line.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() }
        }.forEach { (sentence, bopomofo) ->
            if (ChewingBridge.chewing.userphraseAdd(sentence, bopomofo) > 0) added++
        }
        Log.i(TAG, "Added $added common sentences")
        prefs.edit().putInt(KEY_INSTALLED, hash).apply()
        return added > 0
    }
}
