package dev.otmgram.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.core.location.LiveShare
import dev.otmgram.core.media.RecorderState
import dev.otmgram.ui.format.formatDuration
import dev.otmgram.ui.theme.Banner
import dev.otmgram.ui.theme.Hairline
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmDialog
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.PillField
import dev.otmgram.ui.theme.PillHeight
import dev.otmgram.ui.theme.PillShape
import dev.otmgram.ui.theme.ProseKeyboard
import dev.otmgram.ui.theme.ScreenBarFrame
import dev.otmgram.ui.theme.SoftButton
import dev.otmgram.ui.theme.TextAction

/** The panel below the bar reserves space for the keyboard and navigation bar. */
@Composable
private fun BottomBar(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Otm.OnSlate.copy(alpha = 0.6f))) {
        Hairline()
        content()
    }
}

@Composable
internal fun SelectionBar(selection: ChatSelection, rows: List<ListRow>, onReply: (MessageItem) -> Unit, onCopy: () -> Unit) {
    val selected = selection.selected
    val count = selected.size
    val target = remember(rows, selected) { rows.replyTarget(selected) }
    var canReply by remember(selection, target?.id) { mutableStateOf(false) }
    LaunchedEffect(selection, target?.id) {
        if (target != null) canReply = selection.canReply(target.id)
    }
    ScreenBarFrame {
        IconBtn(OtmIcons.Close, stringResource(R.string.selection_cancel), selection::clear, tag = "cancelSelection")
        Text(pluralStringResource(R.plurals.selected_count, count, count), style = OtmType.BarTitle, color = Otm.Ink, modifier = Modifier.weight(1f).padding(start = 4.dp).testTag("selectedCount"))
        if (target != null && canReply) {
            IconBtn(OtmIcons.Reply, stringResource(R.string.action_reply), { onReply(target) }, tint = Otm.SlateDeep, tag = "replySelected")
        }
        if (selection.canCopy()) {
            IconBtn(OtmIcons.Copy, stringResource(R.string.action_copy), onCopy, tint = Otm.Meta, tag = "copySelected")
        }
    }
}

@Composable
internal fun SelectionActions(onForward: () -> Unit, onDelete: () -> Unit) {
    BottomBar {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton(stringResource(R.string.action_forward), onForward, Modifier.weight(1f).testTag("forwardSelected"), icon = OtmIcons.Forward, height = 52.dp)
            SoftButton(stringResource(R.string.action_delete), onDelete, Modifier.weight(1f).testTag("deleteSelected"), icon = OtmIcons.Trash, background = Otm.ErrorSoft, color = Otm.Error, height = 52.dp)
        }
    }
}

@Composable
internal fun FindBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    ScreenBarFrame {
        IconBtn(OtmIcons.Back, stringResource(R.string.search_close), onClose, tag = "closeSearch")
        PillField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.search_chat),
            textStyle = OtmType.Body.copy(fontSize = OtmType.Name.fontSize),
            trailing = if (query.isEmpty()) null else {
                { IconBtn(OtmIcons.Close, stringResource(R.string.search_clear), { onQueryChange("") }, tint = Otm.InkSoft, size = 40.dp, iconSize = 20.dp) }
            },
            modifier = Modifier.weight(1f).focusRequester(focusRequester).testTag("query"),
        )
    }
}

/** "3 of 4" and arrows to step through matches, in the input bar's place. */
@Composable
internal fun FindStepper(search: ChatSearch) {
    val results = search.results
    val index = search.index
    val emptyQuery = search.query.isNullOrBlank() && search.filter == SearchFilter()
    BottomBar {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).testTag("matches")) {
                Text(
                    when {
                        emptyQuery -> stringResource(R.string.search_type)
                        results == null || search.loadingMore -> stringResource(R.string.search_searching)
                        results.isEmpty() && search.filter.kind == SearchKind.Bookmarks && search.query.isNullOrBlank() && search.filter.sender == null -> stringResource(R.string.bookmarks_empty)
                        results.isEmpty() -> stringResource(R.string.search_none)
                        else -> search.count?.let { stringResource(R.string.search_position, index + 1, it) } ?: stringResource(R.string.search_position_more, index + 1, results.size)
                    },
                    style = OtmType.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = Otm.Ink,
                )
            }
            val any = !results.isNullOrEmpty() && !search.loadingMore
            if (any && search.day != null) {
                TextAction(stringResource(R.string.search_return), search::returnToMatch, Modifier.testTag("returnToMatch"))
            }
            IconBtn(OtmIcons.ChevronUp, stringResource(R.string.search_earlier), { search.step(1) }, tint = Otm.SlateDeep, background = Otm.Haze, enabled = any && (search.hasMore || index < results.orEmpty().lastIndex), tag = "olderMatch")
            Box(Modifier.size(8.dp))
            IconBtn(OtmIcons.ChevronDown, stringResource(R.string.search_later), { search.step(-1) }, tint = Otm.SlateDeep, background = Otm.Haze, enabled = any && index > 0, tag = "newerMatch")
        }
    }
}

/**
 * A pinned message under the chat's bar, the newest at first: a tap shows it and moves on
 * to the next older one. With several, a button lists them all.
 */
@Composable
internal fun PinnedBar(pinned: List<SearchResult>, shown: Int, onClick: () -> Unit, onList: () -> Unit) {
    val message = pinned.getOrNull(shown) ?: return
    Column(Modifier.fillMaxWidth().background(Otm.Card.copy(alpha = 0.7f))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ReplyQuote(
                ReplyPreview(
                    if (pinned.size > 1) stringResource(R.string.pinned_position, pinned.size - shown, pinned.size) else stringResource(R.string.pinned_message),
                    message.text,
                ),
                Modifier.weight(1f).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).testTag("pinned"),
                onClick = onClick,
            )
            if (pinned.size > 1) IconBtn(OtmIcons.List, stringResource(R.string.pinned_list), onList, tag = "pinnedList", tint = Otm.InkSoft)
        }
        Hairline()
    }
}

private enum class InputAction { Camera, Send, Save }

@Composable
internal fun InputBar(
    /** Read here, so typing recomposes only this bar, not the whole chat. */
    readText: () -> String,
    onTextChange: (String) -> Unit,
    /** Members matching an "@…" being typed, read here too. */
    mentions: () -> List<MentionCandidate>,
    onMention: (MentionCandidate) -> Unit,
    composer: Composer,
    chatTitle: String,
    stickersOpen: Boolean,
    onCancel: () -> Unit,
    onSend: () -> Unit,
    /** A long press on send: pick when. */
    onSendLater: () -> Unit,
    onStickers: () -> Unit,
    onAttach: () -> Unit,
    onRecordVoice: () -> Unit,
    onRecordVideoNote: () -> Unit,
    focus: FocusRequester,
) {
    val text = readText()
    val candidates = mentions()
    if (candidates.isNotEmpty()) MentionList(candidates, onMention)
    BottomBar {
        AnimatedContent(
            targetState = composer,
            modifier = Modifier.fillMaxWidth().testTag("composerBanner"),
            contentAlignment = Alignment.BottomStart,
            transitionSpec = {
                (fadeIn(tween(130, delayMillis = 35)) togetherWith fadeOut(tween(90)))
                    .using(SizeTransform { _, _ -> tween(180) })
            },
            label = "composerBanner",
        ) { mode ->
            val banner = when (mode) {
                Composer.New -> null
                is Composer.Reply -> mode.message?.let { message ->
                    val name = message.sender?.name?.takeIf { it.isNotEmpty() } ?: if (message.isOutgoing) stringResource(R.string.reply_to_yourself) else chatTitle
                    Triple(OtmIcons.Reply, stringResource(R.string.reply_to, name), message.previewText.ifEmpty { message.media?.label().orEmpty() })
                } ?: Triple(OtmIcons.Reply, stringResource(R.string.action_reply), chatTitle)
                is Composer.Edit -> Triple(OtmIcons.Edit, stringResource(R.string.edit_message), mode.message.previewText)
            }
            banner?.let { (icon, label, quote) ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(icon, null, tint = Otm.Slate, modifier = Modifier.size(22.dp))
                    val thumbnail = (mode as? Composer.Reply)?.message?.media?.quoteThumbnail()
                    ReplyQuote(ReplyPreview(label, quote, thumbnail = thumbnail), Modifier.weight(1f).padding(start = 10.dp))
                    IconBtn(
                        OtmIcons.Close, stringResource(R.string.cancel),
                        onCancel,
                        tint = Otm.InkSoft,
                        tag = "cancelComposer",
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconBtn(
                if (stickersOpen) OtmIcons.Keyboard else OtmIcons.Smile,
                if (stickersOpen) stringResource(R.string.keyboard) else stringResource(R.string.stickers),
                onStickers,
                tint = if (stickersOpen) Otm.SlateDeep else Otm.Meta,
                tag = "stickers",
                onLongClick = onAttach,
                longClickLabel = stringResource(R.string.attach),
            )
            PillField(
                value = text,
                onValueChange = onTextChange,
                placeholder = if (chatTitle.isEmpty()) stringResource(R.string.composer_message) else stringResource(R.string.composer_write_to, chatTitle),
                shortPlaceholder = stringResource(R.string.composer_message),
                maxLines = 5,
                bordered = true,
                keyboardOptions = ProseKeyboard,
                trailing = {
                    // Keep the field height and cursor steady as the paperclip gives way to text.
                    Box(Modifier.height(48.dp)) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = text.isEmpty(),
                            enter = fadeIn(tween(130)) + expandHorizontally(tween(130), expandFrom = Alignment.End),
                            exit = fadeOut(tween(100)) + shrinkHorizontally(tween(130), shrinkTowards = Alignment.End),
                        ) {
                            IconBtn(OtmIcons.Attach, stringResource(R.string.attach), onAttach, tint = Otm.Meta, enabled = text.isEmpty(), size = 40.dp, tag = "attach")
                        }
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("input"),
            )
            if (composer !is Composer.Edit) {
                IconBtn(
                    OtmIcons.Mic, stringResource(R.string.record_voice), onRecordVoice,
                    tint = Otm.SlateDeep, tag = "recordVoice",
                )
            } else {
                Box(Modifier.size(6.dp))
            }
            val action = when {
                composer is Composer.Edit -> InputAction.Save
                text.isBlank() -> InputAction.Camera
                else -> InputAction.Send
            }
            AnimatedContent(
                targetState = action,
                transitionSpec = {
                    (fadeIn(tween(125)) + scaleIn(tween(150), initialScale = 0.72f))
                        .togetherWith(fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.72f))
                },
                label = "composerAction",
            ) { shown ->
                if (shown == InputAction.Camera) {
                    IconBtn(
                        OtmIcons.CircleCamera, stringResource(R.string.record_video_note), onRecordVideoNote,
                        enabled = shown == action, tint = Otm.SlateDeep, background = Otm.Tile, tag = "recordVideoNote",
                    )
                } else {
                    // Editing a caption may leave it empty. Only the incoming button can be tapped.
                    val canSend = text.isNotBlank() || (composer is Composer.Edit && composer.message.media != null)
                    IconBtn(
                        if (shown == InputAction.Save) OtmIcons.Check else OtmIcons.Send,
                        if (shown == InputAction.Save) stringResource(R.string.save) else stringResource(R.string.send),
                        onSend,
                        tint = Otm.OnSlate,
                        background = if (canSend) Otm.Slate else Otm.RidgeLight,
                        enabled = shown == action && canSend,
                        tag = "send",
                        onLongClick = onSendLater.takeIf { shown == InputAction.Send },
                        longClickLabel = stringResource(R.string.send_later),
                    )
                }
            }
        }
    }
}

@Composable
internal fun LiveShareBanner(share: LiveShare, onStop: () -> Unit) {
    val left = ((share.endsAt - rememberNow()) / 60).coerceAtLeast(0)
    Banner(
        OtmIcons.Pin,
        stringResource(R.string.live_sharing),
        Modifier.testTag("liveShareBanner"),
        subtitle = when {
            left >= 120 -> pluralStringResource(R.plurals.live_hours_left, left / 60, left / 60)
            left >= 1 -> stringResource(R.string.live_minutes_left, left)
            else -> stringResource(R.string.live_ending)
        },
        action = { SoftButton(stringResource(R.string.live_stop_short), onStop, Modifier.testTag("stopLiveLocation"), height = 36.dp) },
    )
}

/** Discard, a running timer with a live waveform, send. */
@Composable
internal fun RecordingBar(state: RecorderState, onCancel: () -> Unit, onSend: () -> Unit, onReview: () -> Unit = {}) {
    val levels = remember { mutableStateListOf<Int>() }
    LaunchedEffect(state.elapsedMs) {
        levels.add((state.level * 31).toInt().coerceIn(0, 31))
        if (levels.size > LIVE_BARS) levels.removeAt(0)
    }
    BottomBar {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp).testTag("recording"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconBtn(OtmIcons.Trash, stringResource(R.string.voice_discard), onCancel, tint = Otm.Error, tag = "cancelRecording")
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(PillHeight)
                    .clip(PillShape)
                    .background(Otm.Card)
                    .border(1.dp, Otm.Line, PillShape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val palette = Otm
                Canvas(Modifier.size(10.dp)) {
                    drawCircle(palette.Rose.copy(alpha = 0.25f), radius = size.minDimension)
                    drawCircle(palette.Rose)
                }
                Text(formatDuration((state.elapsedMs / 1000).toInt()), style = OtmType.Body, color = Otm.Ink)
                Waveform(levels.toList(), progress = 1f, played = Otm.Ridge, rest = Otm.Ridge, modifier = Modifier.weight(1f).height(24.dp), bars = LIVE_BARS)
            }
            IconBtn(OtmIcons.Stop, stringResource(R.string.voice_review), onReview, tint = Otm.Slate)
            IconBtn(OtmIcons.Send, stringResource(R.string.voice_send), onSend, tint = Otm.OnSlate, background = Otm.Slate, tag = "sendRecording")
        }
    }
}

/** Bars of the live waveform while recording. */
private const val LIVE_BARS = 24

@Composable
internal fun RecordingPreview(seconds: Int, playing: Boolean, onListen: () -> Unit, onCancel: () -> Unit, onSend: () -> Unit) {
    BottomBar {
        // The same frame as the recording bar, so its buttons don't move when recording stops.
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp).testTag("recordingPreview"), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(OtmIcons.Trash, stringResource(R.string.voice_discard), onCancel, tint = Otm.Error)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(if (playing) OtmIcons.Pause else OtmIcons.Play, stringResource(if (playing) R.string.pause else R.string.voice_listen), onListen)
                Text(formatDuration(seconds), color = Otm.Ink, modifier = Modifier.padding(horizontal = 8.dp))
            }
            IconBtn(OtmIcons.Send, stringResource(R.string.voice_send), onSend, tint = Otm.OnSlate, background = Otm.Slate)
        }
    }
}

@Composable
internal fun DiscardRecording(onKeep: () -> Unit, onDiscard: () -> Unit) {
    OtmDialog(
        title = stringResource(R.string.voice_discard_confirm),
        onDismiss = onKeep,
        confirm = { TextAction(stringResource(R.string.media_discard_action), onDiscard, color = Otm.Error) },
    )
}
