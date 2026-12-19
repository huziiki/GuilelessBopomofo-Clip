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
import android.os.Build
import android.util.Log
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Saves whatever is copied while this is the current keyboard, and pastes saved entries back.
 * Android lets only the current input method (or the app in front) read the clipboard, so
 * copies made under another keyboard are caught only when this one is switched back to.
 */
class ClipRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val store = ClipStore.get(context)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)

    // an image this keyboard put on the clipboard itself is not saved a second time
    private var ownUri: Uri? = null

    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture() }

    fun start() = clipboard?.addPrimaryClipChangedListener(listener)

    fun stop() = clipboard?.removePrimaryClipChangedListener(listener)

    fun list(pinnedOnly: Boolean) = store.list(pinnedOnly)

    /** Reads the clipboard now and saves what is on it. */
    fun capture() {
        val clip = runCatching { clipboard?.primaryClip }
            .onFailure { Log.w(TAG, "Clipboard not readable", it) }
            .getOrNull() ?: return
        if (clip.description.extras?.getBoolean(SENSITIVE_EXTRA) == true) return
        scope.launch {
            withContext(Dispatchers.IO) { save(clip) }
            onChanged()
        }
    }

    private fun save(clip: ClipData) {
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            if (uri != null && uri != ownUri) {
                val mime = context.contentResolver.getType(uri)
                    ?: clip.description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0)
                if (mime != null && mime.startsWith("image/")) {
                    saveImage(uri, mime)
                    continue
                }
            }
            if (uri != null && uri == ownUri) continue
            item.coerceToText(context)?.toString()?.let(store::addText)
        }
    }

    private fun saveImage(uri: Uri, mime: String) {
        val name = "${System.currentTimeMillis()}.${ClipImageProvider.extensionFor(mime)}"
        val file = File(ClipStore.imageDir(context), name)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { input.copyTo(it) }
            } ?: return
            store.addImage(name, ClipImageProvider.mimeForName(name))
        } catch (e: IOException) {
            Log.w(TAG, "Image not saved", e)
            file.delete()
        } catch (e: SecurityException) {
            Log.w(TAG, "Image not readable", e)
            file.delete()
        }
    }

    fun setPinned(clip: Clip, pinned: Boolean) = edit { store.setPinned(clip, pinned) }

    fun delete(clip: Clip) = edit { store.delete(clip) }

    private fun edit(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { block() }
            onChanged()
        }
    }

    /**
     * Puts [clip] into the text field. Returns false when the field takes no images: the image
     * is then put on the clipboard instead, for the user to paste by a long press.
     */
    fun paste(clip: Clip, ic: InputConnection?, info: EditorInfo?): Boolean {
        ic ?: return true
        val text = clip.text
        if (text != null) {
            ic.commitText(text, 1)
            return true
        }
        val name = clip.imageName ?: return true
        val uri = ClipImageProvider.uriFor(context, name)
        val mime = ClipImageProvider.mimeForName(name)
        val accepted = info?.contentMimeTypes.orEmpty().any { ClipDescription.compareMimeTypes(mime, it) }
        if (accepted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            val content = InputContentInfo(uri, ClipDescription("image", arrayOf(mime)), null)
            if (ic.commitContent(content, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) return true
        }
        ownUri = uri
        clipboard?.setPrimaryClip(ClipData.newUri(context.contentResolver, "image", uri))
        return false
    }

    private companion object {
        const val TAG = "ClipRecorder"
        // set by apps on passwords and other secrets they copy (Android 13+)
        const val SENSITIVE_EXTRA = "android.content.extra.IS_SENSITIVE"
    }
}
