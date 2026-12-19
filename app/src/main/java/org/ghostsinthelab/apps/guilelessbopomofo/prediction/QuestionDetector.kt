/*
 * Guileless Bopomofo — smart punctuation addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.prediction

/** Tells a Chinese question from other sentences, by the words questions are made of. */
object QuestionDetector {
    // sentence-final particles that make a question
    private val FINAL_PARTICLES = listOf("嗎", "麼", "呢")

    // question words, anywhere in the sentence
    private val QUESTION_WORDS = listOf(
        "為什麼", "為何", "什麼", "甚麼", "怎麼", "怎樣", "如何", "哪", "誰", "幾", "多少", "多久",
        "是否", "難道", "是不是", "有沒有", "要不要", "會不會", "能不能", "可不可以", "對不對", "好不好",
    )
    // 吧 asks for agreement (不多吧, 是你吧) but also urges (走吧, 好吧, 我們走吧): a short clause
    // ending in it, or one that urges, is no question
    private const val GUESSING_PARTICLE = "吧"
    private const val MIN_GUESS_LENGTH = 3
    private val URGING_BEFORE_BA = listOf("走", "來", "去", "好", "算了", "吃", "睡", "開始", "試試", "看看", "說", "做", "等等")
    private val SENTENCE_ENDS = charArrayOf('。', '？', '！', '?', '!', '\n')

    /** The sentence still being written: what follows the last sentence end in [text]. */
    fun currentSentence(text: CharSequence): String {
        val start = text.lastIndexOfAny(SENTENCE_ENDS) + 1
        return text.substring(start)
    }

    fun isQuestion(sentence: String): Boolean {
        val s = sentence.trimEnd()
        if (s.isEmpty()) return false
        return FINAL_PARTICLES.any { s.endsWith(it) } || QUESTION_WORDS.any { it in s } || guesses(s)
    }

    // A clause ending in 吧 that guesses rather than urges.
    private fun guesses(s: String): Boolean {
        if (!s.endsWith(GUESSING_PARTICLE)) return false
        val clause = s.substring(s.lastIndexOfAny(charArrayOf('，', ',', '、', ' ')) + 1).dropLast(1)
        if (clause.length < MIN_GUESS_LENGTH - 1) return false
        return URGING_BEFORE_BA.none { clause.endsWith(it) }
    }
}
