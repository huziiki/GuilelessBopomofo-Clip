/*
 * Guileless Bopomofo — text editing keys addition
 * Licensed under the GNU General Public License v3 or later, as the rest of this program.
 */
package org.ghostsinthelab.apps.guilelessbopomofo.ui.ime

import android.view.KeyEvent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ghostsinthelab.apps.guilelessbopomofo.keys.virtual.EditVirtualKey

/** The text editing keys: what each shows, and the key it sends or the menu action it performs. */
enum class EditKey(
    val label: String,
    val keyCode: Int? = null,
    val contextMenuAction: Int? = null,
    val extendsSelection: Boolean = false,
    val repeats: Boolean = false,
) {
    UP("▲", KeyEvent.KEYCODE_DPAD_UP, extendsSelection = true, repeats = true),
    DOWN("▼", KeyEvent.KEYCODE_DPAD_DOWN, extendsSelection = true, repeats = true),
    LEFT("◀", KeyEvent.KEYCODE_DPAD_LEFT, extendsSelection = true, repeats = true),
    RIGHT("▶", KeyEvent.KEYCODE_DPAD_RIGHT, extendsSelection = true, repeats = true),
    HOME("行首", KeyEvent.KEYCODE_MOVE_HOME, extendsSelection = true),
    END("行尾", KeyEvent.KEYCODE_MOVE_END, extendsSelection = true),
    SELECT("選取"),
    SELECT_ALL("全選", contextMenuAction = android.R.id.selectAll),
    DELETE_BACKWARD("⌫ 往前刪", KeyEvent.KEYCODE_DEL, repeats = true),
    DELETE_FORWARD("往後刪 ⌦", KeyEvent.KEYCODE_FORWARD_DEL, repeats = true),
    COPY("複製", contextMenuAction = android.R.id.copy),
    CUT("剪下", contextMenuAction = android.R.id.cut),
    PASTE("貼上", contextMenuAction = android.R.id.paste),
}

private val PanelHeight = 260.dp
private val KeyGap = 4.dp

private val EDIT_ROWS = listOf(
    listOf(EditKey.HOME, EditKey.UP, EditKey.END, EditKey.SELECT),
    listOf(EditKey.LEFT, EditKey.DOWN, EditKey.RIGHT, EditKey.SELECT_ALL),
    listOf(EditKey.DELETE_BACKWARD, EditKey.DELETE_FORWARD, EditKey.PASTE),
    listOf(EditKey.COPY, EditKey.CUT),
)

/** Cursor, selection, deletion and clipboard keys, shown in place of the keyboard. */
@Composable
fun EditPanel(uiState: ImeUiState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().height(PanelHeight).padding(KeyGap),
        verticalArrangement = Arrangement.spacedBy(KeyGap),
    ) {
        EDIT_ROWS.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KeyGap),
            ) {
                row.forEach { key -> EditKeyButton(key, highlighted = key == EditKey.SELECT && uiState.editSelecting) }
            }
        }
    }
}

// the edit keys used most, kept in the row above the keyboard so the panel need not be opened
private val INLINE_EDIT_KEYS = listOf(EditKey.LEFT, EditKey.RIGHT, EditKey.SELECT_ALL, EditKey.COPY, EditKey.CUT, EditKey.PASTE)
private const val EDIT_KEY_FONT_SIZE = 20
private const val INLINE_EDIT_KEY_FONT_SIZE = 15
private const val MIN_EDIT_KEY_FONT_SIZE = 9

/** A few edit keys sharing the row above the keyboard; they take whatever width is left. */
@Composable
fun RowScope.InlineEditKeys(uiState: ImeUiState) {
    Row(
        modifier = Modifier.weight(1f).fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(KeyGap),
    ) {
        INLINE_EDIT_KEYS.forEach { key ->
            EditKeyButton(
                key,
                highlighted = key == EditKey.SELECT_ALL && uiState.editSelecting,
                fontSize = INLINE_EDIT_KEY_FONT_SIZE,
            )
        }
    }
}

@Composable
private fun RowScope.EditKeyButton(key: EditKey, highlighted: Boolean, fontSize: Int = EDIT_KEY_FONT_SIZE) {
    val virtualKey = androidx.compose.runtime.remember(key) { EditVirtualKey(key) }
    KeySurface(
        key = virtualKey,
        minHeight = 0.dp,
        background = if (highlighted) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.weight(1f).fillMaxHeight(),
        label = key.label,
    ) {
        Text(
            text = key.label,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            // shrinks on a narrow screen rather than losing characters
            autoSize = TextAutoSize.StepBased(minFontSize = MIN_EDIT_KEY_FONT_SIZE.sp, maxFontSize = fontSize.sp),
        )
    }
}
