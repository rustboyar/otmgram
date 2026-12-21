package dev.otmgram.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.otmgram.data.Sticker
import dev.otmgram.ui.theme.Otm
import kotlinx.coroutines.delay

private enum class ComposerPanel { Stickers, Attachments }

/**
 * The keyboard and both panels occupy one slot. Only its height moves the conversation.
 * When switching back to the keyboard, aim directly for its final height. For ordinary
 * typing follow Android's animated inset frame by frame.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComposerPanels(
    stickers: StickerPanel,
    hasDraft: () -> Boolean,
    onSendSticker: (Sticker) -> Unit,
    onGallery: () -> Unit,
    onFile: () -> Unit,
    onLocation: () -> Unit,
    onVoice: () -> Unit,
    openGallerySheet: (() -> Unit)? = null,
    input: @Composable (focus: FocusRequester, onStickers: () -> Unit, onAttach: () -> Unit) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime
    val imeVisible = WindowInsets.isImeVisible
    val density = LocalDensity.current
    val screenHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    var pickerHeight by remember(screenHeight) { mutableStateOf(330.dp) }
    var attaching by rememberSaveable { mutableStateOf(false) }
    var requestingKeyboard by remember { mutableStateOf(false) }
    val panel = when {
        attaching -> ComposerPanel.Attachments
        stickers.isOpen -> ComposerPanel.Stickers
        else -> null
    }

    fun close() {
        requestingKeyboard = false
        attaching = false
        stickers.close()
    }

    fun toggleAttachments() {
        requestingKeyboard = false
        keyboard?.hide()
        stickers.close()
        if (openGallerySheet != null) openGallerySheet() else attaching = !attaching
    }

    // AnimatedContent keeps the outgoing panel around as it fades out.
    fun pick(action: () -> Unit) {
        if (!attaching) return
        close()
        action()
    }

    fun toggleStickers() {
        if (stickers.isOpen) {
            requestingKeyboard = true
            focus.requestFocus()
            keyboard?.show()
        } else {
            val height = with(density) { ime.getBottom(this).toDp() }
            if (imeVisible && height > 0.dp) pickerHeight = height
            keyboard?.hide()
            attaching = false
            stickers.toggle()
        }
    }

    // Leave the picker in place until the keyboard is on its way. A hardware keyboard
    // may suppress the IME entirely, in which case the toggle should still close it.
    LaunchedEffect(imeVisible, requestingKeyboard) {
        if (requestingKeyboard && !imeVisible) delay(400)
        if (imeVisible || requestingKeyboard) close()
    }
    BackHandler(enabled = panel != null, onBack = ::close)
    input(focus, ::toggleStickers, ::toggleAttachments)
    AnimatedContent(
        targetState = panel,
        modifier = Modifier.fillMaxWidth().background(Otm.Sheet).testTag("composerPanels"),
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            (fadeIn(tween(140, delayMillis = 55)) togetherWith fadeOut(tween(90)))
                .using(SizeTransform { _, _ -> tween(220) })
        },
        label = "composerPanels",
    ) { shown ->
        when (shown) {
            ComposerPanel.Stickers -> {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val normal = pickerHeight.coerceIn(180.dp, maxOf(180.dp, screenHeight * 0.55f))
                val height by animateDpAsState(
                    if (expanded) maxOf(normal, screenHeight * 0.78f) else normal,
                    animationSpec = tween(220),
                    label = "stickerHeight",
                )
                StickerPicker(
                    tabs = stickers.tabs,
                    selected = stickers.selected,
                    stickers = stickers.stickers,
                    onSelectTab = stickers::select,
                    onSend = { if (stickers.isOpen) onSendSticker(it) },
                    onAttach = if (hasDraft()) ::toggleAttachments else null,
                    expanded = expanded,
                    onExpand = { expanded = !expanded },
                    modifier = Modifier.height(height),
                )
            }
            ComposerPanel.Attachments -> AttachmentPanel(
                onGallery = { pick(onGallery) },
                onFile = { pick(onFile) },
                onLocation = { pick(onLocation) },
                onVoice = { pick(onVoice) },
            )
            null -> {
                val inset = if (transition.currentState == EnterExitState.PreEnter) WindowInsets.imeAnimationTarget else WindowInsets.ime
                Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(inset.union(WindowInsets.navigationBars)))
            }
        }
    }
}
