/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class ClipRecorderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val job = Job()
    private lateinit var recorder: ClipRecorder

    @Before
    fun setUp() {
        // each test has an application, and files, of its own
        ClipStore::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        recorder = newRecorder()
    }

    private fun newRecorder() = ClipRecorder(context, CoroutineScope(job + Dispatchers.Unconfined)) {}

    private fun settle() = runBlocking { job.children.toList().joinAll() }

    private fun later(duration: Duration = Duration.ofSeconds(1)) =
        org.robolectric.shadows.ShadowSystemClock.advanceBy(duration)

    /** The keyboard comes up, which reads the clipboard. */
    private fun keyboardShown() {
        later()
        recorder.capture()
        settle()
    }

    private fun copyText(text: String) {
        later()
        clipboard.setPrimaryClip(ClipData.newPlainText("text", text))
    }

    private fun copyImage(name: String, bytes: ByteArray) {
        later()
        val uri = Uri.parse("content://some.app/$name")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { bytes.inputStream() }
        clipboard.setPrimaryClip(ClipData(ClipDescription("image", arrayOf("image/png")), ClipData.Item(uri)))
    }

    private fun texts() = recorder.list(false).map { it.text }

    @Test
    fun deletedEntry_staysDeleted_whileStillOnTheClipboard() {
        copyText("secret")
        keyboardShown()
        recorder.delete(recorder.list(false).single())
        settle()
        keyboardShown()
        assertEquals(emptyList<String>(), texts())
    }

    @Test
    fun deletedEntry_staysDeleted_afterTheKeyboardWasRestarted() {
        copyText("secret")
        keyboardShown()
        recorder.delete(recorder.list(false).single())
        settle()
        recorder = newRecorder()
        keyboardShown()
        assertEquals(emptyList<String>(), texts())
    }

    @Test
    fun deletedEntry_isSavedAgain_onceCopiedAgain() {
        copyText("again")
        keyboardShown()
        recorder.delete(recorder.list(false).single())
        settle()
        copyText("again")
        keyboardShown()
        assertEquals(listOf("again"), texts())
    }

    @Test
    fun image_isSavedOnce_howeverOftenTheKeyboardComesUp() {
        copyImage("a", byteArrayOf(1, 2, 3))
        repeat(4) { keyboardShown() }
        assertEquals(1, recorder.list(false).size)
        assertEquals(1, ClipStore.imageDir(context).listFiles()!!.size)
    }

    @Test
    fun sameImage_copiedAgain_onlyMovesToTheTop() {
        copyImage("a", byteArrayOf(1, 2, 3))
        keyboardShown()
        copyImage("b", byteArrayOf(4, 5, 6))
        keyboardShown()
        val first = recorder.list(false).last()
        copyImage("c", byteArrayOf(1, 2, 3))
        keyboardShown()
        assertEquals(2, recorder.list(false).size)
        assertEquals(first.id, recorder.list(false).first().id)
        assertEquals(2, ClipStore.imageDir(context).listFiles()!!.size)
    }

    @Test
    fun clearUnpinned_keepsPinnedEntries_andTheirImages() {
        copyImage("kept", byteArrayOf(1, 2, 3))
        keyboardShown()
        recorder.setPinned(recorder.list(false).single(), true)
        settle()
        copyImage("gone", byteArrayOf(4, 5, 6))
        keyboardShown()
        copyText("gone")
        keyboardShown()
        recorder.clearUnpinned()
        settle()
        keyboardShown()
        assertEquals(listOf(true), recorder.list(false).map { it.pinned })
        assertEquals(listOf(recorder.list(false).single().imageName), ClipStore.imageDir(context).list()!!.toList())
    }

    @Test
    fun oldEntries_expire_unlessPinned() {
        listOf("pinned", "old", "recent").forEach {
            copyText(it)
            keyboardShown()
        }
        recorder.setPinned(recorder.list(false).single { it.text == "pinned" }, true)
        settle()
        madeOlder("pinned", ClipStore.KEEP_DAYS + 1)
        madeOlder("old", ClipStore.KEEP_DAYS + 1)
        madeOlder("recent", ClipStore.KEEP_DAYS - 1)
        keyboardShown()
        assertEquals(listOf("pinned", "recent"), texts())
    }

    private fun madeOlder(text: String, days: Long) = ClipStore.get(context).writableDatabase
        .execSQL("UPDATE clips SET time = time - ? WHERE text = ?", arrayOf<Any>(Duration.ofDays(days).toMillis(), text))

    @Test
    fun sensitiveClip_isNotSaved() {
        later()
        clipboard.setPrimaryClip(ClipData.newPlainText("text", "password").apply {
            description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        })
        keyboardShown()
        assertEquals(emptyList<String>(), texts())
    }
}
