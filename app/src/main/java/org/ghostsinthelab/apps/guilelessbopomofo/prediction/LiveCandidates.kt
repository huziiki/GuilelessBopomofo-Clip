/*
 * Guileless Bopomofo — live candidates addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONException
import org.json.JSONObject
import org.ghostsinthelab.apps.guilelessbopomofo.Chewing
import org.ghostsinthelab.apps.guilelessbopomofo.ChewingBridge

/**
 * Offers what the Bopomofo typed so far would turn into, while it is still being typed, so a
 * word can be picked without pressing Space first.
 *
 * It works on a second libchewing context of its own, never on the one the keyboard types
 * with: the keys typed since the buffers were last empty are played into it again, Space is
 * pressed there, and its text and the candidates for its last phrase are read back. The
 * second context learns nothing, so it never writes to the user's dictionary.
 *
 * Called on the main thread. The second context is worked only on a thread of its own, so a
 * long sentence never holds up the keys; what it needs from the main context is read on the
 * main thread first.
 */
class LiveCandidates(private val dataPath: String, context: Context) {
    // which words the user picked for which keys: app-private, never backed up (allowBackup is off)
    private val memory = context.getSharedPreferences(MEMORY_PREFS, Context.MODE_PRIVATE)

    // the second context, touched only on this thread
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, TAG) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var shadow: Chewing? = null
    private var failed = false

    // bumped for every new request: an answer for older keys is dropped
    private var generation = 0

    // What the second context needs to know of the main one, read on the main thread.
    private data class Request(
        val keys: String,
        val preEditLength: Int,
        val bopomofo: String,
        val kbType: Int,
        val chiEngMode: Int,
        val shapeMode: Int,
        val engine: Int,
        val remembered: List<String>,
        val following: List<String>,
    )

    /** The words that may follow what is already in the text field; asked on the main thread. */
    var following: () -> List<String> = { emptyList() }

    /** The words that often follow the given text; asked on the worker. */
    var wordsAfter: (CharSequence) -> List<String> = { emptyList() }

    // the keys libchewing was given since its buffers were last empty
    private val keys = StringBuilder()

    /** A key went to libchewing's handleDefault(). */
    fun keyTyped(key: Char) {
        keys.append(key)
    }

    /** Backspace took the last key back out of the Bopomofo buffer. */
    fun keyErased() {
        if (keys.isNotEmpty()) keys.setLength(keys.length - 1)
    }

    fun clear() = keys.setLength(0)

    /** The user picked [text] for the keys typed so far: offer it first for them next time. */
    fun remember(text: String) {
        val key = keys.toString()
        if (key.isEmpty() || text.isEmpty() || key.length > MAX_REMEMBERED_KEYS) return
        if (!memory.contains(key) && memory.all.size >= MAX_REMEMBERED_ENTRIES) return
        val counts = readCounts(key)
        counts[text] = (counts[text] ?: 0) + 1
        // keep the most picked few
        val kept = counts.entries.sortedByDescending { it.value }.take(MAX_REMEMBERED_PER_KEYS)
        val json = JSONObject().apply { kept.forEach { put(it.key, it.value) } }
        memory.edit().putString(key, json.toString()).apply()
    }

    private val readings = WordReadings(context)
    private val places = Places(context)
    private val abbreviations = Places(context, Places.WORDS)

    /**
     * The full Bopomofo of [text], picked for the keys typed so far; null when it cannot be
     * told. libchewing keeps only what was typed for each character, initials alone say, so
     * each word's own reading is looked up and checked against that.
     */
    fun readingOf(text: String): String? {
        if (keys.isEmpty() || text.length < 2) return null
        val request = request() ?: return null
        return try {
            worker.submit<String?> {
                val ctx = shadowContext() ?: return@submit null
                try {
                    replay(ctx, request)
                    if (ctx.bopomofoStringStatic().isNotEmpty()) ctx.handleSpace()
                    readings.of(text, ctx.phoneSeqBopomofo().split(' ').filter { it.isNotEmpty() })
                } finally {
                    reset(ctx)
                }
            }.get(WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "No reading", e)
            null
        }
    }

    private fun recall(key: String): List<String> =
        readCounts(key).entries.sortedByDescending { it.value }.map { it.key }

    private fun readCounts(key: String): MutableMap<String, Int> {
        val raw = memory.getString(key, null) ?: return mutableMapOf()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWithTo(mutableMapOf()) { json.getInt(it) }
        } catch (e: JSONException) {
            Log.w(TAG, "Remembered words unreadable, dropped", e)
            memory.edit().remove(key).apply()
            mutableMapOf()
        }
    }

    private fun request(): Request? {
        val main = ChewingBridge.chewing
        val preEdit = main.bufferStringStatic()
        val bopomofo = main.bopomofoStringStatic()
        if (preEdit.isEmpty() && bopomofo.isEmpty()) {
            clear()
            return null
        }
        if (keys.isEmpty()) return null
        val typed = keys.toString()
        return Request(
            typed, preEdit.codePointCount(), bopomofo, main.getKBType(), main.getChiEngMode(),
            main.getShapeMode(), main.configGetInt(OPTION_ENGINE), recall(typed), following(),
        )
    }

    /**
     * Works out the words to offer for the main context's buffers as they are now, and hands
     * them to [onResult] on the main thread: the sentence and its last phrase's words as soon
     * as they are known, then the rest. Nothing is handed over for keys typed since; an empty
     * list when there is nothing to offer, or when the keys recorded no longer explain what
     * the buffers hold (after Space, a candidate picked by hand, a cursor moved and so on).
     */
    fun computeAsync(onResult: (List<String>) -> Unit) {
        val asked = ++generation
        val request = request() ?: return onResult(emptyList())
        worker.execute {
            val deliver = { words: List<String> ->
                mainHandler.post { if (asked == generation) onResult(words) }
                Unit
            }
            if (asked != generation) return@execute
            compute(request, deliver)
        }
    }

    /** As [computeAsync], waiting for the whole answer: for a key that needs it at once. */
    fun computeNow(): List<String> {
        ++generation
        val request = request() ?: return emptyList()
        var words = emptyList<String>()
        return try {
            worker.submit { compute(request) { words = it } }.get(WAIT_MS, TimeUnit.MILLISECONDS)
            words
        } catch (e: Exception) {
            Log.w(TAG, "Live candidates late", e)
            words
        }
    }

    // On the worker thread.
    private fun compute(request: Request, deliver: (List<String>) -> Unit) {
        val ctx = shadowContext() ?: return deliver(emptyList())
        try {
            replay(ctx, request)
            // The keys must explain the buffers: as many characters, the same Bopomofo. The
            // characters themselves may differ, as the main context learns while this one does not.
            if (ctx.bufferStringStatic().codePointCount() != request.preEditLength ||
                ctx.bopomofoStringStatic() != request.bopomofo
            ) {
                return deliver(emptyList())
            }
            // every mark typed, one per character when typed by initials: for place names
            val marks = ctx.phoneSeqBopomofo() + request.bopomofo
            // what is typed, syllable by syllable, for the words that follow the text field's
            val syllables = ctx.phoneSeqBopomofo().split(' ').filter { it.isNotEmpty() } +
                listOf(request.bopomofo).filter { it.isNotEmpty() }
            val followingTyped = request.following.filter { readings.begins(it, syllables) }
            if (request.bopomofo.isNotEmpty()) ctx.handleSpace()
            val sentence = ctx.bufferStringStatic()
            // one key per character, which libchewing may have read as fewer syllables
            val abbreviated = abbreviations.forMarks(marks)
            if (sentence.isEmpty()) return deliver((request.remembered + followingTyped + places.forMarks(marks) + abbreviated).distinct())
            // the head of the sentence, then a word that often follows it, typed by the last
            // syllables: ㄐㄧˇ then ㄓ is 幾支 though libchewing reads 幾知
            val headThenFollowing = if (sentence.length == syllables.size) buildList {
                for (n in 1..minOf(2, syllables.size - 1)) {
                    val head = sentence.dropLast(n)
                    val tail = syllables.takeLast(n)
                    wordsAfter(head).filter { it.length >= n && readings.begins(it, tail) && it.length == n }
                        .forEach { add(head + it) }
                }
            } else emptyList()
            val quick = buildList {
                // what the user picked before for these very keys comes first
                addAll(request.remembered)
                addAll(headThenFollowing.take(3))
                // a word that often follows the text before, typed so far: 幾 then ㄓ is 支
                addAll(followingTyped)
                addAll(places.forMarks(marks))
                add(sentence)
                addAll(abbreviated.take(ABBREVIATED_UP_FRONT))
                lastPhraseCandidates(ctx).forEach { candidate ->
                    if (candidate.length <= sentence.length) add(sentence.dropLast(candidate.length) + candidate)
                }
            }
            // then other words for the phrases further in, the rest of the sentence kept: one
            // answer for it all, as every answer redraws the strip
            deliver((quick + innerPhraseVariants(ctx, sentence) + abbreviated).distinct().take(MAX_OFFERED))
        } catch (e: Exception) {
            Log.w(TAG, "Live candidates unavailable", e)
            deliver(emptyList())
        } finally {
            reset(ctx)
        }
    }

    private fun shadowContext(): Chewing? {
        if (failed) return null
        shadow?.let { return it }
        return try {
            Chewing().also {
                it.connect(dataPath)
                // learns nothing: the user's dictionary is the main context's alone
                it.configSetInt(OPTION_DISABLE_AUTO_LEARN, 1)
                it.configSetInt(OPTION_LEARN_FROM_TYPING, 0)
                it.configSetInt(OPTION_LEARN_NEW_WORDS, 0)
                it.setPhraseChoiceRearward(1)
                // most used words first, as the main context lists them
                it.configSetInt("chewing.sort_candidates_by_frequency", 1)
                it.setCandPerPage(CANDIDATES_PER_PAGE)
                shadow = it
            }
        } catch (e: Chewing.ChewingInitException) {
            Log.w(TAG, "No second libchewing context", e)
            failed = true
            null
        }
    }

    private fun replay(ctx: Chewing, request: Request) {
        ctx.setKBType(request.kbType)
        ctx.setChiEngMode(request.chiEngMode)
        ctx.setShapeMode(request.shapeMode)
        ctx.configSetInt(OPTION_ENGINE, request.engine)
        ctx.setSpaceAsSelection(0)
        reset(ctx)
        request.keys.forEach { ctx.handleDefault(it) }
    }

    private fun reset(ctx: Chewing) {
        ctx.candClose()
        ctx.cleanBopomofoBuf()
        ctx.cleanPreeditBuf()
    }

    // what libchewing offers for the phrase ending at the cursor, at the end of the text
    private fun lastPhraseCandidates(ctx: Chewing): List<String> {
        ctx.handleEnd()
        ctx.candOpen()
        if (ctx.candTotalChoice() <= 0) return emptyList()
        return buildList {
            ctx.candEnumerate()
            while (size < MAX_OFFERED && ctx.candHasNext() == 1) add(ctx.candString())
        }.also { ctx.candClose() }
    }

    // The sentence with one of its phrases, short of the last, swapped for another word of the
    // same length that libchewing has for those keys. Only whole phrases, as libchewing split
    // the sentence, are swapped: a word across two of them leaves halves that read as nonsense.
    private fun innerPhraseVariants(ctx: Chewing, sentence: String): List<String> {
        val n = sentence.length
        val bounds = ctx.phraseIntervals()
        val perPhrase = (0 until bounds.size / 2).map { bounds[2 * it] to bounds[2 * it + 1] }
            .filter { (start, end) -> end < n && end - start >= 2 }
            .map { (start, end) ->
                val original = sentence.substring(start, end)
                // the cursor on the phrase's last character offers the words ending with it
                ctx.handleEnd()
                repeat(n - end + 1) { ctx.handleLeft() }
                ctx.candOpen()
                wordsOfLength(ctx, end - start)
                    .also { ctx.candClose() }
                    .filter { it != original }
                    .take(PER_INNER_PHRASE)
                    .map { sentence.substring(0, start) + it + sentence.substring(end) }
            }
        // the likeliest for every phrase first, then the next of each, so none is crowded out
        return buildList {
            val longest = perPhrase.maxOfOrNull { it.size } ?: 0
            for (rank in 0 until longest) perPhrase.forEach { it.getOrNull(rank)?.let(::add) }
        }
    }

    // libchewing keeps one list per word length, the longest open first: the list of [length]
    private fun wordsOfLength(ctx: Chewing, length: Int): List<String> {
        if (ctx.candTotalChoice() <= 0) return emptyList()
        ctx.candListFirst()
        while (ctx.candStringByIndexStatic(0).length != length) {
            if (!ctx.candListHasNext()) return emptyList()
            ctx.candListNext()
        }
        return buildList {
            ctx.candEnumerate()
            while (size <= PER_INNER_PHRASE && ctx.candHasNext() == 1) add(ctx.candString())
        }
    }

    fun shutDown() {
        ++generation
        worker.execute {
            shadow?.delete()
            shadow = null
        }
        worker.shutdown()
    }

    private fun String.codePointCount(): Int = codePointCount(0, length)

    private companion object {
        const val TAG = "LiveCandidates"
        const val MEMORY_PREFS = "live_candidate_memory"
        const val MAX_REMEMBERED_PER_KEYS = 8
        const val PER_INNER_PHRASE = 10
        const val WAIT_MS = 1500L
        const val MAX_REMEMBERED_KEYS = 40
        const val MAX_REMEMBERED_ENTRIES = 5000
        // as many as the strip's three rows show: drawing more holds up every key
        private const val ABBREVIATED_UP_FRONT = 3
        const val MAX_OFFERED = 24
        const val CANDIDATES_PER_PAGE = 10
        const val OPTION_ENGINE = "chewing.conversion_engine"
        const val OPTION_DISABLE_AUTO_LEARN = "chewing.disable_auto_learn_phrase"
        const val OPTION_LEARN_FROM_TYPING = "chewing.auto_learn_user_history"
        const val OPTION_LEARN_NEW_WORDS = "chewing.auto_learn_new_words"
    }
}
