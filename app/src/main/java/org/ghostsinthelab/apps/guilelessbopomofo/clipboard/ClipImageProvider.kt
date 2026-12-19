/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.clipboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Hands saved images, read only, to the app they are pasted into. Not exported: access is granted per URI. */
class ClipImageProvider : ContentProvider() {

    private fun fileFor(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException()
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        // only plain file names inside the image directory
        if (!SAFE_NAME.matches(name)) throw FileNotFoundException()
        return File(ClipStore.imageDir(ctx), name).takeIf { it.exists() } ?: throw FileNotFoundException()
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = mimeForName(uri.lastPathSegment.orEmpty())

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            runCatching { fileFor(uri) }.getOrNull()?.let { addRow(arrayOf<Any>(it.name, it.length())) }
        }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = 0

    companion object {
        private val SAFE_NAME = Regex("""^[0-9]+\.(png|jpg|gif|webp)$""")

        fun authority(context: Context) = "${context.packageName}.clipimages"

        fun uriFor(context: Context, fileName: String): Uri =
            Uri.parse("content://${authority(context)}/img/$fileName")

        fun extensionFor(mime: String) = when {
            "png" in mime -> "png"
            "gif" in mime -> "gif"
            "webp" in mime -> "webp"
            else -> "jpg"
        }

        fun mimeForName(name: String) = when (name.substringAfterLast('.')) {
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
    }
}
