/*
 * Guileless Bopomofo — clipboard history addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.ui.ime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ghostsinthelab.apps.guilelessbopomofo.clipboard.Clip
import org.ghostsinthelab.apps.guilelessbopomofo.clipboard.ClipStore
import org.ghostsinthelab.apps.guilelessbopomofo.events.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.io.File

private val PanelHeight = 260.dp
private val BarHeight = 44.dp
private val ThumbHeight = 96.dp
private const val THUMB_MAX_WIDTH_PX = 600
private const val TEXT_MAX_LINES = 3

/** The thin row above the keyboard with the button that opens the clipboard history. */
@Composable
fun ClipboardBar(uiState: ImeUiState) {
    val host = LocalImeHost.current
    var confirmingClear by remember(uiState.showClipboard, uiState.clipboardPinnedOnly) { mutableStateOf(false) }
    Row(
        // tall enough for the edit keys' labels inside their own insets
        modifier = Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (confirmingClear) {
            Text("清空沒釘選的紀錄？", modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1)
            // Cancel is where the button that asked was, so a double tap deletes nothing
            TextButton(onClick = { confirmingClear = false }) {
                Text("取消")
            }
            TextButton(onClick = {
                confirmingClear = false
                host.dispatch(ImeAction.ClearClips)
            }) {
                Text("清空", color = MaterialTheme.colorScheme.error)
            }
            return@Row
        }
        // over the keyboard the row's empty start holds the edit keys used most
        if (!uiState.showClipboard && !uiState.showEditPanel) {
            InlineEditKeys(uiState)
        }
        TextButton(onClick = { host.dispatch(ImeAction.SwitchToVoiceInput) }) {
            // beside the edit keys there is room for the picture only
            if (uiState.showClipboard || uiState.showEditPanel) Text("🎤 語音")
            else Text("🎤", modifier = Modifier.semantics { contentDescription = "語音" })
        }
        if (uiState.showClipboard) {
            TextButton(onClick = { host.dispatch(ImeAction.ToggleClipboardPinnedFilter) }) {
                Text(if (uiState.clipboardPinnedOnly) "只看釘選" else "全部紀錄")
            }
        }
        if (uiState.showClipboard && uiState.clips.any { !it.pinned }) {
            TextButton(onClick = { confirmingClear = true }) {
                Text("清空")
            }
        }
        // the edit keys are in this row already; the panel still opens on a tap in the text,
        // and this is the way back from it
        if (uiState.showEditPanel) {
            TextButton(onClick = { host.dispatch(ImeAction.ToggleEditPanel) }) {
                Text("返回鍵盤")
            }
        }
        if (!uiState.showEditPanel) {
            TextButton(onClick = { host.dispatch(ImeAction.ToggleClipboardPanel) }) {
                Text(if (uiState.showClipboard) "返回鍵盤" else "剪貼簿")
            }
        }
        TextButton(onClick = { host.dispatch(ImeAction.HideKeyboard) }) {
            Text("▼", modifier = Modifier.semantics { contentDescription = "收起鍵盤" })
        }
    }
}

/** The saved clipboard entries: tap to paste, long press to pin or delete. */
@Composable
fun ClipboardPanel(uiState: ImeUiState, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(PanelHeight)) {
        if (uiState.clips.isEmpty()) {
            Text(
                text = if (uiState.clipboardPinnedOnly) "還沒有釘選的紀錄，長按任一筆可以釘選。"
                else "還沒有紀錄。到任何地方複製文字或圖片，就會存在這裡。",
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Box
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(uiState.clips, key = { it.id }) { ClipRow(it) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipRow(clip: Clip) {
    val host = LocalImeHost.current
    var showActions by remember(clip.id) { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .combinedClickable(
                onClick = { host.dispatch(ImeAction.PasteClip(clip)) },
                onLongClick = { showActions = !showActions },
            ),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = if (clip.pinned) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (clip.isImage) ClipThumbnail(clip) else Text(
                text = clip.text.orEmpty(),
                maxLines = TEXT_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (showActions) {
                Row {
                    TextButton(onClick = { host.dispatch(ImeAction.TogglePinClip(clip)) }) {
                        Text(if (clip.pinned) "取消釘選" else "釘選")
                    }
                    TextButton(onClick = { host.dispatch(ImeAction.DeleteClip(clip)) }) {
                        Text("刪除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipThumbnail(clip: Clip) {
    val context = LocalImeHost.current.context
    val bitmap by produceState<Bitmap?>(null, clip.imageName) {
        value = withContext(Dispatchers.IO) {
            clip.imageName?.let { decodeThumbnail(File(ClipStore.imageDir(context), it)) }
        }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "圖片",
            modifier = Modifier.heightIn(max = ThumbHeight),
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
        )
    } ?: Text("圖片", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun decodeThumbnail(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= THUMB_MAX_WIDTH_PX) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}
