/*
 * Guileless Bopomofo — update check addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ghostsinthelab.apps.guilelessbopomofo.BuildConfig
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A newer release on GitHub: its version, what changed, and where its APK is. */
data class Release(val version: String, val notes: String, val apkUrl: String)

/**
 * Asks GitHub for the latest release, only when the settings app is opened: the keyboard
 * itself never goes on the network, and nothing typed is ever sent anywhere.
 */
object UpdateCheck {
    private const val LATEST = "https://api.github.com/repos/huziiki/GuilelessBopomofo-Clip/releases/latest"
    private const val TIMEOUT_MS = 8000
    private const val PREFS = "update_check"
    private const val SKIPPED = "skipped_version"
    private const val TAG = "UpdateCheck"

    suspend fun newerRelease(context: Context): Release? = withContext(Dispatchers.IO) {
        try {
            val connection = (URL(LATEST).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val body = try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val json = JSONObject(body)
            val version = json.getString("tag_name").removePrefix("v")
            if (!isNewer(version, BuildConfig.VERSION_NAME)) return@withContext null
            if (version == skipped(context)) return@withContext null
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return@withContext null
            Release(version, json.optString("body"), apk.getString("browser_download_url"))
        } catch (e: IOException) {
            Log.i(TAG, "No update check: ${e.javaClass.simpleName}")
            null
        } catch (e: JSONException) {
            Log.w(TAG, "Unexpected release data", e)
            null
        }
    }

    fun skip(context: Context, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(SKIPPED, version).apply()
    }

    private fun skipped(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SKIPPED, null)

    // "5.3.6-clip4" against "5.3.6-clip3": every number in turn.
    internal fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        Regex("\\d+").findAll(version).map { it.value.toInt() }.toList()
}

/** Shows, once the check comes back, that a newer version is out, with a button to get it. */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    var release by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(Unit) { release = UpdateCheck.newerRelease(context) }
    val found = release ?: return
    AlertDialog(
        onDismissRequest = { release = null },
        title = { Text("有新版本 v${found.version}") },
        text = {
            Text(
                found.notes.lineSequence().filterNot { it.contains("Generated with") }.joinToString("\n").trim(),
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                release = null
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(found.apkUrl)))
            }) { Text("下載更新") }
        },
        dismissButton = {
            TextButton(onClick = {
                UpdateCheck.skip(context, found.version)
                release = null
            }) { Text("略過這版") }
        },
    )
}
