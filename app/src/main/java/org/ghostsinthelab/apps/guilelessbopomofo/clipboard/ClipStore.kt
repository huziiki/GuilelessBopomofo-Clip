/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.clipboard

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/** One saved clipboard entry: text, or an image file under [ClipStore.imageDir]. */
data class Clip(
    val id: Long,
    val text: String?,
    val imageName: String?,
    val mime: String?,
    val pinned: Boolean,
    val time: Long,
) {
    val isImage: Boolean get() = imageName != null
}

/** The clipboard history, kept in a private SQLite database on the phone only. */
class ClipStore private constructor(private val context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE clips(id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT, img TEXT, " +
                "mime TEXT, pinned INTEGER NOT NULL DEFAULT 0, time INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Saves [text]; the same text saved before only moves to the top. */
    fun addText(text: String) {
        if (text.isBlank()) return
        val values = ContentValues().apply { put("time", System.currentTimeMillis()) }
        val db = writableDatabase
        if (db.update(TABLE, values, "text = ?", arrayOf(text)) == 0) {
            values.put("text", text)
            db.insert(TABLE, null, values)
        }
        trim()
    }

    fun addImage(fileName: String, mime: String) {
        writableDatabase.insert(TABLE, null, ContentValues().apply {
            put("img", fileName)
            put("mime", mime)
            put("time", System.currentTimeMillis())
        })
        trim()
    }

    fun list(pinnedOnly: Boolean = false): List<Clip> = buildList {
        readableDatabase.query(
            TABLE, COLUMNS, if (pinnedOnly) "pinned = 1" else null, null, null, null,
            "pinned DESC, time DESC", LIST_LIMIT.toString(),
        ).use { c ->
            while (c.moveToNext()) {
                add(
                    Clip(
                        id = c.getLong(0),
                        text = c.getString(1),
                        imageName = c.getString(2),
                        mime = c.getString(3),
                        pinned = c.getInt(4) == 1,
                        time = c.getLong(5),
                    )
                )
            }
        }
    }

    fun setPinned(clip: Clip, pinned: Boolean) {
        writableDatabase.update(
            TABLE, ContentValues().apply { put("pinned", if (pinned) 1 else 0) },
            "id = ?", arrayOf(clip.id.toString()),
        )
    }

    fun delete(clip: Clip) {
        clip.imageName?.let { File(imageDir(context), it).delete() }
        writableDatabase.delete(TABLE, "id = ?", arrayOf(clip.id.toString()))
    }

    /** Unpinned entries beyond [MAX_UNPINNED] go, oldest first. */
    private fun trim() {
        val old = readableDatabase.query(
            TABLE, arrayOf("id", "img"), "pinned = 0", null, null, null,
            "time DESC", "$MAX_UNPINNED,$TRIM_BATCH",
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }
        old.forEach { (id, img) ->
            img?.let { File(imageDir(context), it).delete() }
            writableDatabase.delete(TABLE, "id = ?", arrayOf(id.toString()))
        }
    }

    companion object {
        private const val DB_NAME = "clipboard_history.db"
        private const val DB_VERSION = 1
        private const val TABLE = "clips"
        private val COLUMNS = arrayOf("id", "text", "img", "mime", "pinned", "time")
        private const val MAX_UNPINNED = 500
        private const val TRIM_BATCH = 1000
        private const val LIST_LIMIT = 300

        @Volatile
        private var instance: ClipStore? = null

        fun get(context: Context): ClipStore =
            instance ?: synchronized(this) {
                instance ?: ClipStore(context.applicationContext).also { instance = it }
            }

        fun imageDir(context: Context): File =
            File(context.filesDir, "clip_images").apply { mkdirs() }
    }
}
