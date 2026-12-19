/*
 * Guileless Bopomofo — next words addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.util.Log
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The words that often follow a word, offered once it is in the text field: from
 * assets/next_words.tsv (next-words/make.py), built from libchewing's own bigram language
 * model. All of it is on the phone; nothing typed goes anywhere.
 */
class NextWords(private val context: Context) {
    @Volatile
    private var table: Map<String, List<String>> = emptyMap()

    /** Reads the table on a thread of its own: until it is in, nothing is offered. */
    fun load() {
        Executors.newSingleThreadExecutor().apply {
            execute { table = read() }
            shutdown()
        }
    }

    // what the user put after a word, most often first: word -> {next: times}
    private val memory = context.getSharedPreferences(MEMORY, Context.MODE_PRIVATE)

    /**
     * What may follow the end of [before]: what the user put after it before first, then what
     * the language model has, for the longest word it ends with that is known.
     */
    fun after(before: CharSequence, limit: Int = MAX_OFFERED): List<String> {
        val words = hanTail(before.toString())
        val learned = words.flatMap { recall(it) }
        val known = words.firstNotNullOfOrNull { table[it] }.orEmpty()
        return (learned + known).distinct().take(limit)
    }

    /** [text] was put in right after [before]: offer it first after the same word next time. */
    fun learn(before: CharSequence, text: String) {
        if (text.isEmpty() || text.length > MAX_LEARNED_LENGTH || !text.all(::isHan)) return
        val edit = memory.edit()
        // under each word [before] may end with, the shorter ones too, as it may be typed again after any
        hanTail(before.toString()).filter { it.length >= MIN_WORD }.forEach { word ->
            if (!memory.contains(word) && memory.all.size >= MAX_LEARNED_WORDS) return@forEach
            val counts = readCounts(word)
            counts[text] = (counts[text] ?: 0) + 1
            val kept = counts.entries.sortedByDescending { it.value }.take(MAX_LEARNED_PER_WORD)
            edit.putString(word, JSONObject().apply { kept.forEach { put(it.key, it.value) } }.toString())
        }
        edit.apply()
    }

    private fun recall(word: String): List<String> =
        readCounts(word).entries.sortedByDescending { it.value }.map { it.key }

    private fun readCounts(word: String): MutableMap<String, Int> {
        val raw = memory.getString(word, null) ?: return mutableMapOf()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWithTo(mutableMapOf()) { json.getInt(it) }
        } catch (e: JSONException) {
            Log.w(TAG, "Learned next words unreadable, dropped", e)
            memory.edit().remove(word).apply()
            mutableMapOf()
        }
    }

    // The Han words [text] ends with, longest first.
    private fun hanTail(text: String): List<String> {
        val han = text.takeLastWhile(::isHan)
        return (minOf(MAX_WORD, han.length) downTo 1).map { han.substring(han.length - it) }
    }

    private fun isHan(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

    private fun read(): Map<String, List<String>> = try {
        context.assets.open(ASSET).bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split(' ')
            }.toMap()
        }
    } catch (e: IOException) {
        Log.w(TAG, "No next words", e)
        emptyMap()
    }

    companion object {
        const val MAX_WORD = 5
        const val ALL = Int.MAX_VALUE
        private const val MIN_WORD = 2
        private const val MAX_OFFERED = 24
        private const val MAX_LEARNED_LENGTH = 8
        private const val MAX_LEARNED_PER_WORD = 8
        private const val MAX_LEARNED_WORDS = 5000
        private const val MEMORY = "next_word_memory"
        private const val ASSET = "next_words.tsv"
        private const val TAG = "NextWords"
    }
}
