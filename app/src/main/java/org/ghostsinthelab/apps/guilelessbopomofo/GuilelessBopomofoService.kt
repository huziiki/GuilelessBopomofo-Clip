/*
 * Guileless Bopomofo
 * Copyright (C) 2025.  YOU, Hui-Hong <hiroshi@miyabi-hiroshi.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.ghostsinthelab.apps.guilelessbopomofo

import org.ghostsinthelab.apps.guilelessbopomofo.prediction.NextWords
import android.content.Intent
import org.ghostsinthelab.apps.guilelessbopomofo.ui.ime.EditKey
import android.os.SystemClock
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.io.IOException
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_ENABLE_ENGLISH_LEARNING
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_ENABLE_ENGLISH_NEXT_WORD_PREDICTION
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_ENABLE_ENGLISH_PREDICTION
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_FULLSCREEN_WHEN_IN_LANDSCAPE
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_FULLSCREEN_WHEN_IN_PORTRAIT
import org.ghostsinthelab.apps.guilelessbopomofo.GuilelessBopomofoEnv.USER_HAPTIC_FEEDBACK_STRENGTH
import org.ghostsinthelab.apps.guilelessbopomofo.buffers.PreEditBuffer
import org.ghostsinthelab.apps.guilelessbopomofo.enums.DirectionKey
import org.ghostsinthelab.apps.guilelessbopomofo.enums.Layout
import org.ghostsinthelab.apps.guilelessbopomofo.events.ActionQueue
import org.ghostsinthelab.apps.guilelessbopomofo.events.ImeAction
import org.ghostsinthelab.apps.guilelessbopomofo.clipboard.ClipRecorder
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.LiveCandidates
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.QuestionDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ghostsinthelab.apps.guilelessbopomofo.keys.ImeHost
import org.ghostsinthelab.apps.guilelessbopomofo.keys.physical.PhysicalKeyInput
import org.ghostsinthelab.apps.guilelessbopomofo.keys.physical.PhysicalKeyboard
import org.ghostsinthelab.apps.guilelessbopomofo.keys.virtual.ShiftKey
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.BigramPredictor
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.EnglishPrediction
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.EnglishSuggestions
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.EnglishWords
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.ScowlWordPredictor
import org.ghostsinthelab.apps.guilelessbopomofo.prediction.WordHistoryVault
import org.ghostsinthelab.apps.guilelessbopomofo.ui.ime.ImeRoot
import org.ghostsinthelab.apps.guilelessbopomofo.ui.ime.ImeUiState
import org.ghostsinthelab.apps.guilelessbopomofo.ui.ime.layouts.KeyboardVariant
import org.ghostsinthelab.apps.guilelessbopomofo.ui.theme.GuilelessTheme
import org.ghostsinthelab.apps.guilelessbopomofo.utils.EnterKeyAction
import org.ghostsinthelab.apps.guilelessbopomofo.utils.EnterKeyBehavior
import org.ghostsinthelab.apps.guilelessbopomofo.utils.EnterKeyBehaviorResolver
import org.ghostsinthelab.apps.guilelessbopomofo.utils.Vibratable
import org.ghostsinthelab.apps.guilelessbopomofo.utils.appSharedPreferences

/**
 * The input method itself. It owns the libchewing context for as long as it runs, hosts the
 * Compose input view, and carries out every [ImeAction] the keys and panels ask for, in
 * order, on the main thread. The heavier work is delegated: hardware keys to
 * [PhysicalKeyInput], the English suggestion strip to [EnglishSuggestions], libchewing's
 * settings to [ChewingSettings] and the layouts to [KeyboardController].
 */
class GuilelessBopomofoService : InputMethodService(), ImeHost, SharedPreferences.OnSharedPreferenceChangeListener,
    LifecycleOwner, SavedStateRegistryOwner {
    private val logTag = "GuilelessBopomofoSvc"

    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var chewingSettings: ChewingSettings

    // What the input view shows; it lives as long as the service, the view only reads it.
    private val uiState = ImeUiState()

    // The little the keys and the suggestion strip need of the service and of libchewing.
    private val serviceEditor = ServiceEditor()

    private inner class ServiceEditor : PhysicalKeyInput.Editor, EnglishSuggestions.Host {
        override val isInputViewShown: Boolean get() = this@GuilelessBopomofoService.isInputViewShown
        override val inputConnection: InputConnection? get() = currentInputConnection
        override val currentLayout: Layout get() = keyboardController.currentLayout

        override fun hideKeyboard() = requestHideSelf(0)
        override fun physicalKeyboardDetected() = chewingSettings.applyConversionEngine()
        override fun showInputMethodPicker() {
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
        }

        override fun keyTypedIntoChewing(key: Char) = liveCandidates.keyTyped(key)

        override fun sendKeyEventToField(event: KeyEvent) {
            // the cursor moves on past the chosen word, if there was one
            englishSuggestions.forgetAutoSpace()
            currentInputConnection?.sendKeyEvent(event)
        }

        override fun typingHalfWidthEnglish(): Boolean =
            isChewingConnected &&
                    ChewingBridge.chewing.getChiEngMode() == ChiEngMode.SYMBOL.mode &&
                    ChewingBridge.chewing.getShapeMode() == ShapeMode.HALF.mode

        override fun buffersAreEmpty(): Boolean = !isChewingConnected || !ChewingUtil.anyBufferIsNotEmpty()
    }
    private lateinit var keyboardController: KeyboardController
    private val preEditBuffer = PreEditBuffer(uiState, this)

    // whether a hardware keyboard is in use; onStartInputView() finds out, a key press tells
    private val physicalKeyboard = PhysicalKeyboard()

    // keyboardController is created in onCreate(), and the keys only arrive after that
    private val physicalKeyInput by lazy {
        PhysicalKeyInput(this, uiState, keyboardController, physicalKeyboard, serviceEditor)
    }

    // InputMethodService is no Activity: Compose wants a lifecycle and saved state to hang
    // on to, so the service provides both itself.
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    // one instance each, so that the very listener added is the one removed
    private val clearWordHistory: () -> Unit = { englishSuggestions.clearHistory() }
    private val chewingReconnected: () -> Unit = { onChewingReconnected() }

    // tells a field newly started from the one typed in so far, see onStartInput()
    private val textFieldTracker = TextFieldTracker()

    // Phone and number fields type in alphanumerical mode; the mode the user had goes back
    // on with the next field of another kind.
    private val numberFieldMode = NumberFieldMode(
        currentMode = { ChewingBridge.chewing.getChiEngMode() },
        setMode = { ChewingBridge.chewing.setChiEngMode(it) },
    )

    // The emulator pretends to have a hardware keyboard, which would hide the on-screen one.
    private val deviceIsEmulator: Boolean by lazy {
        Build.MANUFACTURER == "Google" && Build.BOARD.startsWith("goldfish_")
    }

    // How strongly the character keys vibrate; the keys read it through ImeHost.
    override var hapticFeedbackStrength: Int = defaultHapticFeedbackStrength
        private set

    private val englishSuggestions = EnglishSuggestions(
        EnglishPrediction(
            lifecycleScope,
            openWordList = { assets.open(ScowlWordPredictor.ASSET_PATH) },
            openBigramList = { assets.open(BigramPredictor.ASSET_PATH) },
            // private to the app, never backed up, encrypted with a Keystore key
            openHistoryStore = { WordHistoryVault.store(this) },
        ),
        uiState,
        serviceEditor,
    )

    // Only the action's kind is logged when a handler fails: some actions carry the user's text.
    private val actions = ActionQueue(::handle) { action, exception ->
        Log.e(logTag, "${action::class.simpleName} failed", exception)
    }

    // the clipboard history: saved while this keyboard is in use, shown in place of the keys
    private val clipRecorder by lazy { ClipRecorder(this, lifecycleScope) { refreshClips() } }

    private fun refreshClips() {
        if (!uiState.showClipboard) return
        val pinnedOnly = uiState.clipboardPinnedOnly
        lifecycleScope.launch {
            uiState.clips = withContext(Dispatchers.IO) { clipRecorder.list(pinnedOnly) }
        }
    }

    private fun onToggleClipboardPanel() {
        uiState.showClipboard = !uiState.showClipboard
        refreshClips()
    }

    private fun onToggleEditPanel() {
        uiState.showEditPanel = !uiState.showEditPanel
        uiState.editSelecting = false
    }

    private fun onEditKeyTapped(key: EditKey) {
        val ic = currentInputConnection ?: return
        // Whatever is still being typed goes into the field first, so the keys act on real text.
        val chewing = ChewingBridge.chewing
        if (chewing.bopomofoStringStatic().isNotEmpty()) chewing.handleSpace()
        if (chewing.bufferLen() > 0) {
            chewing.candClose()
            chewing.commitPreeditBuf()
            dispatch(ImeAction.UpdateBufferViews)
        }
        key.keyCode?.let { code ->
            val meta = if (uiState.editSelecting && key.extendsSelection) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            val now = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        }
        key.contextMenuAction?.let { ic.performContextMenuAction(it) }
        when (key) {
            EditKey.SELECT -> uiState.editSelecting = !uiState.editSelecting
            EditKey.SELECT_ALL -> uiState.editSelecting = true
            EditKey.COPY, EditKey.CUT, EditKey.PASTE -> uiState.editSelecting = false
            else -> Unit
        }
    }

    private fun onToggleClipboardPinnedFilter() {
        uiState.clipboardPinnedOnly = !uiState.clipboardPinnedOnly
        refreshClips()
    }

    // A punctuation mark ends what is being typed: it all goes into the text field at once,
    // without Enter, as it does in most Bopomofo keyboards. Not while candidates are picked.
    private fun commitIfEndedWithPunctuation() {
        val layout = keyboardController.currentLayout
        if (layout == Layout.CANDIDATES || layout == Layout.SYMBOLS) return
        if (ChewingBridge.chewing.bopomofoStringStatic().isNotEmpty()) return
        val last = ChewingBridge.chewing.bufferStringStatic().lastOrNull() ?: return
        if (last.isLetterOrDigit() || last.isWhitespace()) return
        ChewingBridge.chewing.commitPreeditBuf()
    }

    // With Bopomofo still unconverted, the comma takes the first word offered for it, as Space
    // then Enter would, and follows it into the text field; otherwise libchewing types it.
    // A question gets `？` rather than `，`.
    private fun onPunctuationKeyTapped() {
        endEnglishWord()
        val chewing = ChewingBridge.chewing
        if (chewing.getChiEngMode() != ChiEngMode.CHINESE.mode) {
            ChewingUtil.handleShiftComma()
            dispatch(ImeAction.UpdateBufferViews)
            return
        }
        // what is worked out now, or else what the strip shows: the word the user sees first
        val shown = uiState.liveCandidates.firstOrNull()
        val offered = (currentLiveCandidates().firstOrNull() ?: shown)
            ?.takeIf { chewing.bopomofoStringStatic().isNotEmpty() }
        // Bopomofo still unfinished, with no word offered for it (after Space or a word picked by
        // hand, say): finish it as Space would, or the comma key would be typed into it as a ㄝ.
        if (offered == null && chewing.bopomofoStringStatic().isNotEmpty()) {
            chewing.handleSpace()
            chewing.candClose()
            keyboardController.returnToMainLayout()
        }
        val pending = offered ?: chewing.bufferStringStatic()
        val before = currentInputConnection?.getTextBeforeCursor(TEXT_LOOKBACK, 0) ?: ""
        val question = QuestionDetector.isQuestion(QuestionDetector.currentSentence("$before$pending"))
        when {
            offered != null -> onLiveCandidateSelected(
                ImeAction.LiveCandidateSelected(offered + if (question) FULL_WIDTH_QUESTION else FULL_WIDTH_COMMA),
                remember = false,
            )
            question -> onLiveCandidateSelected(ImeAction.LiveCandidateSelected(pending + FULL_WIDTH_QUESTION), remember = false)
            // Bopomofo that Space could not finish is dropped rather than have the comma typed
            // into it as a ㄝ: what is converted goes in with the comma.
            chewing.bopomofoStringStatic().isNotEmpty() ->
                onLiveCandidateSelected(ImeAction.LiveCandidateSelected(pending + FULL_WIDTH_COMMA), remember = false)
            // Nothing being typed, after a word picked from the strip say: libchewing may still
            // read the key as a ㄝ, so the comma goes straight into the text field.
            pending.isEmpty() ->
                onLiveCandidateSelected(ImeAction.LiveCandidateSelected(FULL_WIDTH_COMMA), remember = false)
            else -> {
                ChewingUtil.handleShiftComma()
                dispatch(ImeAction.UpdateBufferViews)
            }
        }
    }

    // What the user fixed by picking candidates and then sent with Enter is remembered for the
    // keys typed, as a pick from the strip is, so the strip offers it whole next time.
    private fun rememberCommittedSentence() {
        if (!isChewingConnected || ChewingBridge.chewing.commitCheck() != 1) return
        if (!mayRememberTyping()) return
        val text = ChewingBridge.chewing.commitString()
        learn(text)
        // what came before it, now that it is in the field
        currentInputConnection?.getTextBeforeCursor(text.length + NextWords.MAX_WORD, 0)
            ?.takeIf { it.endsWith(text) }
            ?.let { nextWords.learn(it.dropLast(text.length), text) }
    }

    // Words the user chose go first for the same keys next time, and, with their reading, into
    // libchewing's user dictionary, which finds them however they are typed.
    // libchewing writes its user dictionary out only when its context is let go
    private var userPhrasesUnsaved = false

    private fun saveUserPhrases() {
        if (!userPhrasesUnsaved || !isChewingConnected) return
        userPhrasesUnsaved = false
        try {
            ChewingUtil.flushContext(this)
        } catch (e: Chewing.ChewingInitException) {
            Log.e(logTag, "User phrases not saved", e)
        }
    }

    private fun learn(text: String) {
        liveCandidates.readingOf(text)?.let { reading ->
            if (ChewingBridge.chewing.userphraseAdd(text, reading) > 0) userPhrasesUnsaved = true
        }
        liveCandidates.remember(text)
    }

    private fun onDeleteLine() {
        if (isChewingConnected) {
            ChewingBridge.chewing.candClose()
            ChewingBridge.chewing.cleanBopomofoBuf()
            ChewingBridge.chewing.cleanPreeditBuf()
        }
        liveCandidates.clear()
        keyboardController.returnToMainLayout()
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(LINE_LOOKBACK, 0)
        if (ic != null && before != null) {
            val count = before.length - (before.lastIndexOf('\n') + 1)
            if (count > 0) ic.deleteSurroundingText(count, 0)
        }
        if (isChewingConnected) dispatch(ImeAction.UpdateBufferViews)
    }

    // what the Bopomofo being typed would turn into, offered without pressing Space
    private val liveCandidates by lazy {
        LiveCandidates(applicationInfo.dataDir, this).also {
            it.following = ::followingWords
            it.wordsAfter = { before -> nextWords.after(before, NextWords.ALL) }
        }
    }

    // nothing typed in a password field, or one that asks not to be learned from, is remembered
    private fun mayRememberTyping(): Boolean {
        if (uiState.inPasswordField) return false
        val options = currentInputEditorInfo?.imeOptions ?: return true
        return options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }

    // Worked out on a thread of its own: the keys are never held up, and the strip follows.
    private fun refreshLiveCandidates() {
        if (!isChewingConnected || ChewingBridge.chewing.getChiEngMode() != ChiEngMode.CHINESE.mode) {
            liveCandidates.clear()
            uiState.liveCandidates = emptyList()
            return
        }
        val chewing = ChewingBridge.chewing
        if (chewing.bufferStringStatic().isEmpty() && chewing.bopomofoStringStatic().isEmpty()) {
            liveCandidates.clear()
            uiState.liveCandidates = when {
                symbolsShown -> FREQUENT_SYMBOLS.map { it.toString() }
                // after a word went in: the marks that most often end it, then what may follow
                nextWordsArmed -> AFTER_WORD_SYMBOLS.map { it.toString() } + offeredNextWords()
                else -> emptyList()
            }
            return
        }
        nextWordsArmed = true
        symbolsShown = false
        liveCandidates.computeAsync { uiState.liveCandidates = it }
    }

    // Offered after Chinese text this keyboard put in, until the user moves elsewhere.
    private var nextWordsArmed = false

    // the marks the comma's long-press offers stay until one is tapped or typing goes on
    private var symbolsShown = false
    private val nextWords by lazy { NextWords(this).also { it.load() } }

    // what may follow the text before the cursor, for the strip to put first when it is typed
    private fun followingWords(): List<String> {
        if (uiState.inPasswordField) return emptyList()
        val before = currentInputConnection?.getTextBeforeCursor(NextWords.MAX_WORD, 0) ?: return emptyList()
        return nextWords.after(before, NextWords.ALL)
    }

    private fun offeredNextWords(): List<String> {
        if (uiState.inPasswordField) return emptyList()
        val before = currentInputConnection?.getTextBeforeCursor(NextWords.MAX_WORD, 0) ?: return emptyList()
        return nextWords.after(before)
    }

    // What is typed goes in first, so a symbol picked next follows it rather than replaces it:
    // the first word offered for it, as the comma would take.
    private fun commitTypedBeforeSymbols() {
        val chewing = ChewingBridge.chewing
        val offered = currentLiveCandidates().firstOrNull()
            ?.takeIf { chewing.bopomofoStringStatic().isNotEmpty() || chewing.bufferLen() > 0 }
        if (offered != null) {
            onLiveCandidateSelected(ImeAction.LiveCandidateSelected(offered), remember = false)
        } else if (chewing.bufferLen() > 0) {
            chewing.candClose()
            chewing.commitPreeditBuf()
            dispatch(ImeAction.UpdateBufferViews)
        }
        liveCandidates.clear()
    }

    // Long-pressing the comma: the marks people use most, in the word strip, where a tap puts
    // one in the text field (after what is typed).
    private fun onShowFrequentSymbols() {
        commitTypedBeforeSymbols()
        keyboardController.returnToMainLayout()
        symbolsShown = true
        uiState.liveCandidates = FREQUENT_SYMBOLS.map { it.toString() }
    }

    // The candidates for what is typed now, the strip possibly not caught up yet.
    private fun currentLiveCandidates(): List<String> {
        if (!isChewingConnected || ChewingBridge.chewing.getChiEngMode() != ChiEngMode.CHINESE.mode) return emptyList()
        return liveCandidates.computeNow().also { uiState.liveCandidates = it }
    }


    // The chosen words replace everything being typed: the buffers are emptied unlearned.
    private fun onLiveCandidateSelected(action: ImeAction.LiveCandidateSelected, remember: Boolean = true) {
        // a punctuation mark from the comma's long-press is not a word to offer next time
        val isSymbol = symbolsShown
        symbolsShown = false
        // a word offered to follow what is already in the text field, with nothing typed for it
        val nothingTyped = ChewingBridge.chewing.bufferStringStatic().isEmpty() && ChewingBridge.chewing.bopomofoStringStatic().isEmpty()
        nextWordsArmed = true
        // Learned while the keys and buffers are still there: the reading and the memory need them.
        if (remember && !nothingTyped && mayRememberTyping()) learn(action.text)
        if (!isSymbol && mayRememberTyping()) {
            currentInputConnection?.getTextBeforeCursor(NextWords.MAX_WORD, 0)?.let { nextWords.learn(it, action.text) }
        }
        ChewingBridge.chewing.candClose()
        ChewingBridge.chewing.cleanBopomofoBuf()
        ChewingBridge.chewing.cleanPreeditBuf()
        liveCandidates.clear()
        keyboardController.returnToMainLayout()
        currentInputConnection?.commitText(action.text, 1)
        dispatch(ImeAction.UpdateBufferViews)
    }

    // The first enabled input method offering a voice subtype, e.g. Google voice typing.
    private fun onSwitchToVoiceInput() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val voice = imm.enabledInputMethodList
            .filter { it.packageName != packageName }
            .firstNotNullOfOrNull { info ->
                imm.getEnabledInputMethodSubtypeList(info, true)
                    .firstOrNull { it.mode == VOICE_SUBTYPE_MODE }
                    ?.let { info to it }
            }
        if (voice == null) {
            Toast.makeText(this, "找不到已啟用的語音輸入法，請到系統設定啟用 Google 語音輸入", Toast.LENGTH_LONG).show()
            return
        }
        val (info, subtype) = voice
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchInputMethod(info.id, subtype)
        } else {
            val token = window.window?.attributes?.token ?: return
            @Suppress("DEPRECATION") imm.setInputMethodAndSubtype(token, info.id, subtype)
        }
    }

    private fun onPasteClip(action: ImeAction.PasteClip) {
        if (!clipRecorder.paste(action.clip, currentInputConnection, currentInputEditorInfo)) {
            Toast.makeText(this, "這個輸入框不能直接插入圖片，已放進剪貼簿，請長按貼上", Toast.LENGTH_LONG).show()
        }
    }

    override fun dispatch(action: ImeAction) {
        // libchewing, and everything the handlers touch, is main-thread only
        check(Looper.getMainLooper().isCurrentThread) { "ImeAction dispatched off the main thread" }
        actions.dispatch(action)
    }

    private fun handle(action: ImeAction) {
        lastOwnActionAt = SystemClock.uptimeMillis()
        // Without libchewing the keyboard still draws itself, and the keys that can type
        // straight into the text field do; whatever needs libchewing is let go.
        if (action.needsLibchewing && !isChewingConnected) {
            Log.w(logTag, "${action::class.simpleName} dropped: libchewing is not connected")
            return
        }
        carryOut(action)
    }

    private fun carryOut(action: ImeAction) = when (action) {
        is ImeAction.UpdateBufferViews -> onUpdateBufferViews()
        is ImeAction.KeyboardLayoutSwitched -> onKeyboardLayoutSwitched()
        is ImeAction.SuggestionSelected -> onSuggestionSelected(action)
        is ImeAction.UpdateCursorPosition -> onUpdateCursorPosition()
        is ImeAction.UpdateCursorPositionToBegin -> onUpdateCursorPositionToBegin()
        is ImeAction.UpdateCursorPositionToEnd -> onUpdateCursorPositionToEnd()
        is ImeAction.SwitchToLayout -> onSwitchToLayout(action)
        is ImeAction.StepBack -> onStepBack()
        is ImeAction.HideKeyboard -> requestHideSelf(0)
        is ImeAction.ExitKeyboardSubLayouts -> onExitKeyboardSubLayouts()
        is ImeAction.CommitTextInChewingCommitBuffer -> onCommitTextInChewingCommitBuffer(action)
        is ImeAction.SwitchToNextInputMethod -> onSwitchToNextInputMethod()
        is ImeAction.ShowInputMethodPicker -> serviceEditor.showInputMethodPicker()
        is ImeAction.SendDownUpKeyEvents -> onSendDownUpKeyEvents(action)
        is ImeAction.CandidateButtonSelected -> onCandidateButtonSelected(action)
        is ImeAction.PrintingKeyDown -> onPrintingKeyDown(action)
        is ImeAction.PreEditBufferTouched -> onPreEditBufferTouched(action)
        is ImeAction.SpaceKeySwiped -> onSpaceKeySwiped()
        is ImeAction.ToggleKeyboardMainLayoutMode -> onToggleKeyboardMainLayoutMode()
        is ImeAction.ToggleFullOrHalfWidthMode -> onToggleFullOrHalfWidthMode()
        is ImeAction.EnterKeyDownWhenBufferIsEmpty -> onEnterKeyDownWhenBufferIsEmpty(action)
        is ImeAction.DirectionKeyDown -> onDirectionKeyDown(action)
        is ImeAction.LiveCandidateSelected -> onLiveCandidateSelected(action)
        is ImeAction.LiveCandidateKeyErased -> liveCandidates.keyErased()
        is ImeAction.PunctuationKeyTapped -> onPunctuationKeyTapped()
        is ImeAction.DeleteLine -> onDeleteLine()
        is ImeAction.SwitchToVoiceInput -> onSwitchToVoiceInput()
        is ImeAction.ToggleClipboardPanel -> onToggleClipboardPanel()
        is ImeAction.ToggleEditPanel -> onToggleEditPanel()
        is ImeAction.ShowFrequentSymbols -> onShowFrequentSymbols()
        is ImeAction.OpenSettings -> startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
        is ImeAction.EditKeyTapped -> onEditKeyTapped(action.key)
        is ImeAction.ToggleClipboardPinnedFilter -> onToggleClipboardPinnedFilter()
        is ImeAction.PasteClip -> onPasteClip(action)
        is ImeAction.TogglePinClip -> clipRecorder.setPinned(action.clip, !action.clip.pinned)
        is ImeAction.DeleteClip -> clipRecorder.delete(action.clip)
        is ImeAction.ClearClips -> clipRecorder.clearUnpinned()
    }

    override val context: Context get() = this

    private val VOICE_SUBTYPE_MODE = "voice"
    private val OWN_CHANGE_WINDOW_MS = 600L
    private val FULL_WIDTH_COMMA = "，"
    private val FULL_WIDTH_QUESTION = "？"
    private val AFTER_WORD_SYMBOLS = "，。？！"
    private val FREQUENT_SYMBOLS = "？！，。、；：「」『』（）…—～．‧＠＃＄％＆＊"
    private val TEXT_LOOKBACK = 100
    private val LINE_LOOKBACK = 10000

    companion object {
        val defaultHapticFeedbackStrength: Int = Vibratable.VibrationStrength.NORMAL.strength
    }

    override fun onCreate() {
        Log.d(logTag, "onCreate()")
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        // Back shows as the arrow that puts the keyboard away, while the keyboard is up
        backDisposition = BACK_DISPOSITION_DEFAULT

        sharedPreferences = appSharedPreferences
        sharedPreferences.registerOnSharedPreferenceChangeListener(this)
        keyboardController = KeyboardController(uiState, sharedPreferences, physicalKeyboard, this)
        chewingSettings = ChewingSettings(sharedPreferences, physicalKeyboard)

        try {
            chewingSettings.initialize(this)
        } catch (exception: Chewing.ChewingInitException) {
            reportChewingInitFailure("Failed to initialize Chewing", exception)
        } catch (exception: IOException) {
            reportChewingInitFailure("Failed to setup Chewing data", exception)
        }

        // Listen only once initialized, so that a reconnection never finds a half-built service.
        ChewingBridge.addReconnectListener(chewingReconnected)
        // the settings can clear the learned English words while we hold them
        WordHistoryVault.addClearListener(clearWordHistory)

        hapticFeedbackStrength =
            sharedPreferences.getInt(USER_HAPTIC_FEEDBACK_STRENGTH, defaultHapticFeedbackStrength)

        englishSuggestions.isEnabled = sharedPreferences.getBoolean(USER_ENABLE_ENGLISH_PREDICTION, false)
        englishSuggestions.isNextWordEnabled =
            sharedPreferences.getBoolean(USER_ENABLE_ENGLISH_NEXT_WORD_PREDICTION, false)
        // off erases whatever is left of the history, even if it went off while we were not running
        englishSuggestions.isLearningEnabled = sharedPreferences.getBoolean(USER_ENABLE_ENGLISH_LEARNING, false)

        clipRecorder.start()
    }


    override fun onCreateCandidatesView(): View? {
        // I want to implement my own candidate selection UI
        Log.d(logTag, "onCreateCandidatesView()")
        return null
    }

    // The full-screen editor hides the app being typed into.
    override fun onEvaluateFullscreenMode(): Boolean {
        Log.d(logTag, "onEvaluateFullscreenMode()")

        return when (resources.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE ->
                sharedPreferences.getBoolean(
                    USER_FULLSCREEN_WHEN_IN_LANDSCAPE,
                    KeyboardVariant.fullscreenInLandscapeByDefault(resources.configuration.smallestScreenWidthDp),
                )

            Configuration.ORIENTATION_PORTRAIT ->
                sharedPreferences.getBoolean(USER_FULLSCREEN_WHEN_IN_PORTRAIT, false)

            else -> false
        }
    }

    override fun onCreateInputView(): View {
        Log.d(logTag, "onCreateInputView()")
        // ComposeView looks the owners up from the window it is attached to.
        window.window?.decorView?.let { decorView ->
            decorView.setViewTreeLifecycleOwner(this)
            decorView.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                GuilelessTheme {
                    ImeRoot(uiState, this@GuilelessBopomofoService)
                }
            }
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        Log.d(logTag, "onEvaluateInputViewShown()")
        super.onEvaluateInputViewShown()
        // always show the input view whether physical keyboard is connected or not
        return true
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastOwnActionAt = SystemClock.uptimeMillis()
        uiState.showEditPanel = false
        if (!restarting) uiState.editSelecting = false
        nextWordsArmed = false
        symbolsShown = false
        nextWords // starts reading the table, if not yet
        Log.d(logTag, "onStartInputView()")

        // detect if physical keyboard is presented
        physicalKeyboard.isPresent =
            (resources.configuration.keyboard == Configuration.KEYBOARD_QWERTY) && (resources.configuration.hardKeyboardHidden ==
                    Configuration.HARDKEYBOARDHIDDEN_NO) && (!deviceIsEmulator)

        englishSuggestions.onStartInput(info?.inputType, info?.imeOptions)
        uiState.inPasswordField = info?.inputType?.let(EnglishWords::isPasswordField) ?: false

        // the on-screen Enter shows what it will do in this text field
        uiState.enterKeyBehavior = enterKeyBehavior(info, lineBreakInMultiLineFields = true)

        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        // what was copied under another keyboard is saved now that this one is back
        clipRecorder.capture()
        refreshClips()

        // without libchewing the keyboard shows as it is, and tells nothing it cannot know
        if (!isChewingConnected) return

        // re-apply the conversion engine to match the just-detected keyboard state
        chewingSettings.applyConversionEngine()
        // a word of English left unfinished in another field: back to Bopomofo first
        if (!restarting) endEnglishWord()
        // phone and number fields type in symbol (alphanumeric) mode, the others in the user's
        numberFieldMode.onStartInput(info?.inputType)
        chewingSettings.applyLearningFor(info)

        // closes whatever candidates were left open, as well as showing the main keyboard
        keyboardController.returnToMainLayout()
        dispatch(ImeAction.UpdateBufferViews)
    }

    // The text field is left for good: whatever was being typed for it goes, unseen and
    // unlearned, rather than end up in the next text field, or another app.
    override fun onFinishInput() {
        super.onFinishInput()
        Log.d(logTag, "onFinishInput()")
        discardTyping()
    }

    // Moving to another field of the same screen only restarts input, without onFinishInput():
    // what was being typed goes all the same, rather than end up in the field moved to.
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val field = attribute?.let(::describeField) ?: return
        if (textFieldTracker.onStartInput(field, attribute.initialSelStart, attribute.initialSelEnd, restarting)) {
            discardTyping()
        }
    }

    private fun describeField(info: EditorInfo) = TextFieldTracker.Field(
        packageName = info.packageName,
        fieldId = info.fieldId,
        fieldName = info.fieldName,
        inputType = info.inputType,
        imeOptions = info.imeOptions,
        privateImeOptions = info.privateImeOptions,
        hintText = info.hintText?.toString(),
    )

    // What was typed for a field that is no longer typed in goes, unseen and unlearned.
    private fun discardTyping() {
        if (!isChewingConnected) return
        ChewingBridge.chewing.candClose()
        ChewingBridge.chewing.cleanPreeditBuf()
        ChewingBridge.chewing.cleanBopomofoBuf()
        dispatch(ImeAction.UpdateBufferViews)
    }

    // The text field tells us here about every change of its own, what we have just committed
    // included, so it is where the word being typed is looked at again.
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        textFieldTracker.onSelectionUpdated(newSelStart, newSelEnd)
        // what "select all" selected is gone, typed over or tapped away: the arrows move again
        if (!uiState.showEditPanel && oldSelStart != oldSelEnd && newSelStart == newSelEnd) uiState.editSelecting = false
        mayShowEditPanelForTap(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart)
        // the selection moving while Shift is held, e.g. a Shift-click with a mouse, is no tap
        physicalKeyInput.onSelectionMoved()
        englishSuggestions.onSelectionUpdated(newSelStart, newSelEnd)
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(logTag, "onDestroy()")
        // Cancels lifecycleScope first, so that nothing launched there runs on into a
        // libchewing that is gone. The word history is still saved on the way out: those
        // saves are launched NonCancellable, and run even in a cancelled scope.
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        englishSuggestions.shutDown()
        clipRecorder.stop()
        liveCandidates.shutDown()
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this)
        ChewingBridge.removeReconnectListener(chewingReconnected)
        WordHistoryVault.removeClearListener(clearWordHistory)
        // Also forgets the pointer, so the settings screens, sharing this object, never use
        // the freed context.
        if (!isChewingConnected) return
        try {
            ChewingBridge.chewing.delete()
        } catch (e: Exception) {
            Log.e(logTag, "Failed to cleanup Chewing context", e)
        }
    }

    // When this keyboard last did anything: a selection change long after it was the user's own,
    // tapping or long pressing in the text.
    private var lastOwnActionAt = 0L

    // The user tapped into the text or selected some of it: the editing keys come up.
    private fun mayShowEditPanelForTap(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, composingStart: Int) {
        if (uiState.showEditPanel || uiState.showClipboard) return
        if (composingStart != -1) return
        if (oldStart == newStart && oldEnd == newEnd) return
        if (SystemClock.uptimeMillis() - lastOwnActionAt < OWN_CHANGE_WINDOW_MS) return
        uiState.showEditPanel = true
        uiState.editSelecting = newStart != newEnd
        nextWordsArmed = false
        symbolsShown = false
        uiState.liveCandidates = emptyList()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        run { lastOwnActionAt = SystemClock.uptimeMillis(); physicalKeyInput.onKeyDown(keyCode, event) } || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
        physicalKeyInput.onKeyUp(keyCode, event) || super.onKeyUp(keyCode, event)

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean =
        physicalKeyInput.onKeyLongPress(keyCode, event) || super.onKeyLongPress(keyCode, event)

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        physicalKeyboard.isPresent = false
        physicalKeyInput.onInputViewFinished()
        saveUserPhrases()
        // restore the soft-keyboard conversion engine for the next session
        if (isChewingConnected) {
            chewingSettings.applyConversionEngine()
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        Log.d(logTag, "onFinishInputView()")
    }

    // The user phrase manager flushes libchewing by swapping in a fresh context, which knows
    // none of the settings above; neither does it know the keyboard type the layout set.
    private fun onChewingReconnected() {
        Log.d(logTag, "onChewingReconnected()")
        // the old context may be gone with no fresh one to take its place
        if (!isChewingConnected) return
        chewingSettings.applyAll()
        keyboardController.returnToMainLayout()
    }

    /**
     * Leaves the IME running without libchewing behind it: there is nothing to type with,
     * but the keyboard still draws itself and the user is told why.
     */
    private fun reportChewingInitFailure(logMessage: String, exception: Exception) {
        // whatever was half set up goes back to libchewing; a no-op without a context
        ChewingBridge.chewing.delete()
        Log.e(logTag, logMessage, exception)
        Toast.makeText(
            applicationContext, getString(R.string.libchewing_init_fail, exception.message), Toast.LENGTH_LONG
        ).show()
    }

    private fun onUpdateBufferViews() {
        Log.d(logTag, "onUpdateBufferViews()")
        commitIfEndedWithPunctuation()
        rememberCommittedSentence()
        preEditBuffer.update()
        uiState.bopomofoText = ChewingBridge.chewing.bopomofoStringStatic()
        englishSuggestions.refresh()
        refreshLiveCandidates()
    }

    private fun onKeyboardLayoutSwitched() {
        englishSuggestions.refresh()
    }

    private fun onSuggestionSelected(action: ImeAction.SuggestionSelected) {
        englishSuggestions.choose(action.word)
        endEnglishWord()
    }

    private fun onUpdateCursorPosition() {
        Log.d(logTag, "onUpdateCursorPosition()")
        preEditBuffer.updateCursorPosition()
    }

    private fun onUpdateCursorPositionToBegin() {
        Log.d(logTag, "onUpdateCursorPositionToBegin()")
        preEditBuffer.updateCursorPositionToBegin()
    }

    private fun onUpdateCursorPositionToEnd() {
        Log.d(logTag, "onUpdateCursorPositionToEnd()")
        preEditBuffer.updateCursorPositionToEnd()
    }

    // The candidates on screen are the symbol key's, not those of something typed.
    private var pickingSymbol = false

    private fun onSwitchToLayout(action: ImeAction.SwitchToLayout) {
        pickingSymbol = action.layout == Layout.SYMBOLS
        if (pickingSymbol) commitTypedBeforeSymbols()
        keyboardController.switchToLayout(action.layout)
    }

    // While anything is being typed, Esc is libchewing's, which by default clears the Bopomofo
    // being spelled and leaves the pre-edit buffer as it is; only with nothing typed does it
    // put the keyboard away, so one Esc too many never hides typing still in progress.
    private fun onStepBack() {
        when {
            !keyboardController.isDismissible -> keyboardController.exitSubLayout()
            ChewingUtil.anyBufferIsNotEmpty() -> {
                ChewingBridge.chewing.handleEsc()
                dispatch(ImeAction.UpdateBufferViews)
            }
            else -> requestHideSelf(0)
        }
    }

    private fun onExitKeyboardSubLayouts() {
        keyboardController.exitSubLayout()
    }

    private fun onCommitTextInChewingCommitBuffer(action: ImeAction.CommitTextInChewingCommitBuffer) {
        Log.d(logTag, "onCommitTextInChewingCommitBuffer()")
        englishSuggestions.commit(action.text)
    }

    private fun onSwitchToNextInputMethod() {
        Log.d(logTag, "onSwitchToNextInputMethod()")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false)
        } else {
            // backward compatibility, support IME switch on legacy devices
            val imm = applicationContext.getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                ?: return
            val imeToken = window.window?.attributes?.token
            @Suppress("DEPRECATION") imm.switchToNextInputMethod(imeToken, false)
        }
    }

    private fun onSendDownUpKeyEvents(action: ImeAction.SendDownUpKeyEvents) {
        // backspace, arrows and the like: the space is no longer right behind the cursor
        englishSuggestions.forgetAutoSpace()
        sendDownUpKeyEvents(action.keycode)
        if (action.keycode == KeyEvent.KEYCODE_SPACE) endEnglishWord()
    }

    private fun onCandidateButtonSelected(action: ImeAction.CandidateButtonSelected) {
        keyboardController.candidateButtonSelected(action.candidate)
        // a symbol goes straight into the text field; until then a tap may only open its category
        if (pickingSymbol && ChewingUtil.candidateWindowClosed()) {
            pickingSymbol = false
            ChewingBridge.chewing.commitPreeditBuf()
            dispatch(ImeAction.UpdateBufferViews)
        }
    }

    private fun onPrintingKeyDown(action: ImeAction.PrintingKeyDown) {
        val keyEvent = KeyEvent(ACTION_DOWN, KeyEvent.keyCodeFromString(action.keyCodeString))
        // a comma after the one word of English is the Chinese sentence going on
        if (uiState.englishForOneWord && keyEvent.keyCode == KeyEvent.KEYCODE_COMMA &&
            uiState.shiftKeyState == ShiftKey.ShiftKeyState.RELEASED
        ) {
            onPunctuationKeyTapped()
            return
        }
        physicalKeyInput.onPrintingKeyDown(keyEvent)
    }

    private fun onPreEditBufferTouched(action: ImeAction.PreEditBufferTouched) {
        preEditBuffer.touchedAt(action.offset)
        pickingSymbol = false
        keyboardController.switchToLayout(Layout.CANDIDATES)
    }

    // The second swipe in a row keeps English on, the third goes back; what was being typed in
    // Bopomofo goes into the text field first, as it would before a symbol.
    private fun onSpaceKeySwiped() {
        if (uiState.englishForOneWord) {
            uiState.englishForOneWord = false
            return
        }
        val fromBopomofo = ChewingBridge.chewing.getChiEngMode() == ChiEngMode.CHINESE.mode
        if (fromBopomofo) commitAllTyped()
        onToggleKeyboardMainLayoutMode()
        uiState.englishForOneWord = fromBopomofo
        dispatch(ImeAction.UpdateBufferViews)
    }

    private fun commitAllTyped() {
        commitTypedBeforeSymbols()
        symbolsShown = false
        if (!ChewingUtil.anyBufferIsNotEmpty()) return
        // Bopomofo no word was offered for: finished as Space would, or dropped
        val chewing = ChewingBridge.chewing
        chewing.handleSpace()
        chewing.candClose()
        chewing.cleanBopomofoBuf()
        chewing.commitPreeditBuf()
    }

    // The one word of English is over: the Bopomofo keyboard comes back.
    private fun endEnglishWord() {
        if (!uiState.englishForOneWord) return
        onToggleKeyboardMainLayoutMode()
        dispatch(ImeAction.UpdateBufferViews)
    }

    private fun onToggleKeyboardMainLayoutMode() {
        uiState.englishForOneWord = false
        Log.d(logTag, "onToggleKeyboardMainLayoutMode()")
        // Always reset Shift state when switching main layouts.
        keyboardController.releaseShiftKey()
        keyboardController.toggleMainLayoutMode()
        // the compact layout stays the same layout whichever mode it is in
        englishSuggestions.refresh()
    }

    private fun onToggleFullOrHalfWidthMode() {
        val shapeMode: String = when (ChewingBridge.chewing.getShapeMode()) {
            ShapeMode.HALF.mode -> {
                ChewingBridge.chewing.setShapeMode(ShapeMode.FULL.mode)
                getString(R.string.full_width_mode)
            }

            else -> {
                ChewingBridge.chewing.setShapeMode(ShapeMode.HALF.mode)
                getString(R.string.half_width_mode)
            }
        }

        englishSuggestions.refresh()

        if (keyboardController.currentLayout == Layout.COMPACT) {
            keyboardController.refreshCompactIndicators()
        } else {
            Toast.makeText(
                applicationContext, getString(R.string.shape_mode_changed, shapeMode), Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun onEnterKeyDownWhenBufferIsEmpty(action: ImeAction.EnterKeyDownWhenBufferIsEmpty) {
        Log.d(logTag, "onEnterKeyDownWhenBufferIsEmpty()")
        englishSuggestions.forgetAutoSpace()

        val behavior = enterKeyBehavior(currentInputEditorInfo, action.lineBreakInMultiLineFields)
        if (!EnterKeyAction.perform(behavior, currentInputConnection)) {
            sendDownUpKeyEvents(KEYCODE_ENTER)
        }
        endEnglishWord()
    }

    private fun enterKeyBehavior(editorInfo: EditorInfo?, lineBreakInMultiLineFields: Boolean): EnterKeyBehavior =
        editorInfo?.let { EnterKeyBehaviorResolver.resolve(it, lineBreakInMultiLineFields) }
            ?: EnterKeyBehavior.NewLine

    private fun onDirectionKeyDown(action: ImeAction.DirectionKeyDown) {
        if (ChewingBridge.chewing.bufferLen() > 0) {
            preEditBuffer.cursorMovedBy(PreEditBuffer.CursorMovedFrom.PHYSICAL_KEYBOARD)
        } else if (ChewingUtil.candidateWindowClosed()) {
            // Nothing of ours to move through, so let the text field move its own cursor.
            englishSuggestions.forgetAutoSpace()
            when (action.direction) {
                DirectionKey.LEFT -> sendDownUpKeyEvents(KEYCODE_DPAD_LEFT)
                DirectionKey.RIGHT -> sendDownUpKeyEvents(KEYCODE_DPAD_RIGHT)
            }
        }

        // toggle to next page of candidates
        keyboardController.apply {
            if (currentLayout == Layout.CANDIDATES && ChewingUtil.candidateWindowOpened()) {
                renderCandidatesLayout()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        Log.d(logTag, "onConfigurationChanged()")
        super.onConfigurationChanged(newConfig)
        if (isInputViewShown && isChewingConnected) {
            Log.d(logTag, "onConfigurationChanged(): refresh the input view.")
            // toggle main layout automatically between physical keyboard being connected and disconnected
            keyboardController.returnToMainLayout()
            // there will be a short (time) window that InputMethod.hideSoftInput() will be called when user turn own physical keyboard on/off,
            // so have to call showWindow() here to make the soft input visible:
            showWindow(true)
        }
    }

    // Each part of the input method answers for its own preferences; the haptic strength is
    // read by every key, so it stays here, and the fullscreen ones are read when evaluated.
    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (isChewingConnected) {
            if (chewingSettings.onPreferenceChanged(key)) return
            if (keyboardController.onPreferenceChanged(key)) return
        }
        // the rest read the value, and the owners above read their own copy
        if (sharedPreferences == null) return
        if (englishSuggestions.onPreferenceChanged(key) { sharedPreferences.getBoolean(it, false) }) return
        if (key == USER_HAPTIC_FEEDBACK_STRENGTH) {
            hapticFeedbackStrength = sharedPreferences.getInt(key, defaultHapticFeedbackStrength)
        }
    }
}

/**
 * Puts libchewing in alphanumerical mode for phone and number fields, and puts back the mode
 * the user had once a field of another kind comes along. [currentMode] and [setMode] read and
 * write libchewing's Chinese / English mode.
 */
internal class NumberFieldMode(
    private val currentMode: () -> Int,
    private val setMode: (Int) -> Unit,
) {
    // the mode from before the first of a run of phone and number fields, while in one
    private var modeBefore: Int? = null

    /** A text field of [inputType] (null if unknown) was just started. */
    fun onStartInput(inputType: Int?) {
        if (isNumberField(inputType)) {
            if (modeBefore == null) modeBefore = currentMode()
            setMode(ChiEngMode.SYMBOL.mode)
        } else {
            modeBefore?.let(setMode)
            modeBefore = null
        }
    }

    private fun isNumberField(inputType: Int?): Boolean =
        when (inputType?.and(InputType.TYPE_MASK_CLASS)) {
            InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_NUMBER -> true
            else -> false
        }
}
