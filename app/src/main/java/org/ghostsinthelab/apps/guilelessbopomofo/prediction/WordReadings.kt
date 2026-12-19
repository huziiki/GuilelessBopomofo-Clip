/*
 * Guileless Bopomofo — word readings addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.util.Log
import java.io.IOException

/**
 * The full Bopomofo of text typed with initials alone, which libchewing does not keep: from
 * assets/word_readings.tsv (common-sentences/make_readings.py), the likeliest reading of each
 * word that agrees with what was typed for it.
 */
class WordReadings(private val context: Context) {
    private val table: Map<String, List<String>> by lazy { load() }

    /**
     * The reading of [text], one syllable per character; [typed] holds what was typed for each
     * character, as libchewing keeps it ("ㄨ", "ㄇ", "ㄐㄧˇ"...). Null if a character has no
     * reading that agrees.
     */
    fun of(text: String, typed: List<String>): String? {
        if (text.length != typed.size || table.isEmpty()) return null
        val syllables = ArrayList<String>(text.length)
        var start = 0
        while (start < text.length) {
            // the longest word known here with a reading that agrees with the keys
            val found = (minOf(MAX_WORD, text.length - start) downTo 1).firstNotNullOfOrNull { length ->
                val wanted = typed.subList(start, start + length)
                table[text.substring(start, start + length)]
                    ?.firstOrNull { agrees(it.split(' '), wanted) }
                    ?.split(' ')
            } ?: return null
            syllables += found
            start += found.size
        }
        return syllables.joinToString(" ")
    }

    /**
     * Whether [word] could be what [typed] holds so far: one syllable typed per character at
     * most, each the start of a reading of its character (ㄓ for 支, ㄐㄧ for 幾).
     */
    fun begins(word: String, typed: List<String>): Boolean {
        if (typed.isEmpty() || typed.size > word.length || table.isEmpty()) return false
        return typed.indices.all { i ->
            val marks = typed[i].filterNot { it in TONES || it == FIRST_TONE }
            table[word[i].toString()].orEmpty().any { it.startsWith(marks) }
        }
    }

    // Every mark typed for a syllable is in it, the tone too when one was typed.
    private fun agrees(reading: List<String>, typed: List<String>): Boolean =
        reading.size == typed.size && reading.indices.all { i ->
            typed[i].all { mark -> mark in reading[i] || (mark == FIRST_TONE && reading[i].none { it in TONES }) }
        }

    private fun load(): Map<String, List<String>> = try {
        context.assets.open(ASSET).bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split('|')
            }.toMap()
        }
    } catch (e: IOException) {
        Log.w(TAG, "No word readings", e)
        emptyMap()
    }

    private companion object {
        const val TAG = "WordReadings"
        const val ASSET = "word_readings.tsv"
        const val MAX_WORD = 4
        const val FIRST_TONE = 'ˉ'
        const val TONES = "ˊˇˋ˙"
    }
}
