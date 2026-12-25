package dev.otmgram.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import dev.otmgram.R
import dev.otmgram.core.media.AudioState
import dev.otmgram.core.td.TdException
import dev.otmgram.ui.embed.MediaLink
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.format.formatTime
import dev.otmgram.ui.highlight
import dev.otmgram.ui.media.TdImage
import dev.otmgram.ui.media.openLink
import dev.otmgram.ui.theme.ChatAvatar
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmDialog
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import kotlinx.coroutines.withTimeoutOrNull

/** What search wants marked in a bubble: matches of [query], strongly if [current]. */
data class Highlight(val query: String, val current: Boolean)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun MessageBubble(
    message: MessageItem,
    /** The voice message playing, read only by a voice message's own controls, which change 10 times a second. */
    audio: () -> AudioState?,
    /** The center of the visible bubble, for the menu's opening animation. */
    onClick: (Offset?) -> Unit,
    /** A long press: starts selecting, with this message. */
    onLongClick: () -> Unit,
    onReactionClick: (ReactionChip) -> Unit,
    onOpenMedia: () -> Unit,
    onPlayVoice: VoiceActions,
    onVideoNoteSound: () -> Unit,
    modifier: Modifier = Modifier,
    onSubmit: (Set<Int>) -> Unit = {},
    onOpenReply: (messageId: Long) -> Unit = {},
    onOpenLink: (MediaLink) -> Unit = {},
    highlight: Highlight? = null,
    selecting: Boolean = false,
    selected: Boolean = false,
    /** Just jumped to: marked for a moment, so the eye finds it. */
    flashed: Boolean = false,
    onToggleSelected: () -> Unit = {},
    onRetry: () -> Unit = {},
    onDiscard: () -> Unit = {},
    /** The messages of [message]'s album, shown together in it; empty for a message alone. */
    album: List<MessageItem> = emptyList(),
    onOpenAlbumItem: (messageId: Long) -> Unit = {},
    onCancelAlbumItem: (messageId: Long) -> Unit = {},
    /** A tap on a group sender's picture, with their user id. */
    onOpenSender: (userId: Long) -> Unit = {},
    /** Kept in this chat's bookmarks: marked beside the time. */
    bookmarked: Boolean = false,
) {
    // Resolve the position only on tap, without observing the list as it scrolls.
    var bubbleLayout by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val showMenu = { onClick(bubbleLayout?.takeIf { it.isAttached }?.boundsInWindow()?.center) }
    val outgoing = message.isOutgoing
    val failed = message.status == MessageStatus.Failed
    // Jumped to: a band across the row and a ring round the bubble come on at once, the bubble
    // gives a little bounce, then both fade slowly. To their own colours, as fading to
    // transparent black greys them.
    val flash by animateColorAsState(
        Otm.Mark.copy(alpha = if (flashed) 0.85f else 0f),
        tween(if (flashed) FLASH_IN_MS else FLASH_OUT_MS),
        label = "flash",
    )
    val ring by animateColorAsState(
        Otm.Slate.copy(alpha = if (flashed) 1f else 0f),
        tween(if (flashed) FLASH_IN_MS else FLASH_OUT_MS),
        label = "ring",
    )
    val selectedBand by animateColorAsState(Otm.Haze.copy(alpha = if (selected) 0.7f else 0f), tween(SELECT_MS), label = "selected")
    val bounce = remember { Animatable(1f) }
    LaunchedEffect(flashed) {
        if (!flashed) return@LaunchedEffect
        bounce.animateTo(BOUNCE_SCALE, tween(FLASH_IN_MS, easing = FastOutSlowInEasing))
        bounce.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected || selectedBand.alpha > 0f) selectedBand else flash)
                // The whole row, beside the bubble too, is the message: easier to hit than a small
                // bubble. What's inside (the bubble, a sender's picture) handles its own taps first.
                .then(
                    if (selecting) {
                        Modifier.toggleable(value = selected, onValueChange = { onToggleSelected() }, role = Role.Checkbox)
                            .testTag("message-${message.id}")
                    } else {
                        Modifier.combinedClickable(interactionSource = null, indication = null, onLongClick = onLongClick, onClick = showMenu)
                    },
                )
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Slides in, moving the bubbles aside, rather than appearing at once.
            AnimatedVisibility(
                selecting,
                enter = expandHorizontally(tween(SELECT_MS), expandFrom = Alignment.Start) + fadeIn(tween(SELECT_MS)),
                exit = shrinkHorizontally(tween(SELECT_MS), shrinkTowards = Alignment.Start) + fadeOut(tween(SELECT_MS)),
            ) {
                SelectionMark(selected, Modifier.padding(end = 10.dp))
            }
            // In groups, the sender's picture by the last of their messages in a row; room for it by the others.
            message.sender?.let { sender ->
                if (message.showAvatar) {
                    ChatAvatar(
                        sender.id,
                        sender.name,
                        sender.photoFileId,
                        sender.minithumbnail,
                        Modifier
                            .align(Alignment.Bottom)
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            // People only: a chat posting as itself has no profile here.
                            .clickable(enabled = sender.id > 0 && !selecting, role = Role.Button, onClickLabel = sender.name) { onOpenSender(sender.id) }
                            .testTag("senderAvatar"),
                        size = SENDER_AVATAR,
                    )
                } else {
                    Spacer(Modifier.width(SENDER_AVATAR + 8.dp))
                }
            }
            // The row is the only accessibility and keyboard target in selection mode.
            val selectionContent = if (selecting) {
                val preview = message.previewText.ifEmpty { message.media?.label().orEmpty() }
                Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { text = AnnotatedString(preview) }
            } else {
                Modifier
            }
            Box(Modifier.weight(1f).then(selectionContent), contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
                Bubble(
                    message,
                    ring = ring,
                    scale = { bounce.value },
                    audio,
                    highlight,
                    onClick = if (selecting) onToggleSelected else showMenu,
                    modifier = Modifier.onPlaced { bubbleLayout = it },
                    selecting = selecting,
                    onLongClick = if (selecting) onToggleSelected else onLongClick,
                    onReactionClick = onReactionClick,
                    onOpenMedia = if (selecting) onToggleSelected else onOpenMedia,
                    onPlayVoice = onPlayVoice,
                    onVideoNoteSound = onVideoNoteSound,
                    onSubmit = onSubmit,
                    onOpenReply = onOpenReply,
                    onOpenLink = if (selecting) ({ onToggleSelected() }) else onOpenLink,
                    onCancelUpload = if (message.status == MessageStatus.Sending && !selecting) onDiscard else null,
                    album = album,
                    onOpenAlbumItem = if (selecting) ({ onToggleSelected() }) else onOpenAlbumItem,
                    onCancelAlbumItem = onCancelAlbumItem.takeIf { !selecting },
                    bookmarked = bookmarked,
                )
                // Intercept hits above all media controls, links and chips. Dragging still scrolls the list.
                if (selecting) {
                    Spacer(Modifier.matchParentSize().combinedClickable(onClick = onToggleSelected, onLongClick = onToggleSelected))
                }
            }
        }
        if (failed && !selecting) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp).testTag("failed-${message.id}"),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.not_sent), style = OtmType.Secondary, color = Otm.Error)
                TextAction(stringResource(R.string.retry), onRetry, Modifier.testTag("retry"))
                TextAction(stringResource(R.string.action_delete), onDiscard, Modifier.testTag("discard"), color = Otm.InkSoft)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun Bubble(
    message: MessageItem,
    /** Round the bubble while it's marked, else transparent. */
    ring: Color,
    /** Read while drawing, so the bounce doesn't recompose. */
    scale: () -> Float,
    /** The voice message playing, read only by a voice message's own controls, which change 10 times a second. */
    audio: () -> AudioState?,
    highlight: Highlight?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onReactionClick: (ReactionChip) -> Unit,
    onOpenMedia: () -> Unit,
    onPlayVoice: VoiceActions,
    onVideoNoteSound: () -> Unit,
    onSubmit: (Set<Int>) -> Unit,
    onOpenReply: (Long) -> Unit,
    onOpenLink: (MediaLink) -> Unit,
    onCancelUpload: (() -> Unit)?,
    selecting: Boolean,
    album: List<MessageItem>,
    onOpenAlbumItem: (Long) -> Unit,
    onCancelAlbumItem: ((Long) -> Unit)?,
    bookmarked: Boolean,
    modifier: Modifier = Modifier,
) {
    val outgoing = message.isOutgoing
    val media = message.media
    val bare = message.replyTo == null && (message.animatedEmoji != null || (media?.isBare == true && message.text.isEmpty()))
    // Pictures sit close to the bubble's edge; text gets the usual padding.
    val framed = media?.isFramed == true
    val failed = message.status == MessageStatus.Failed
    val shape = when {
        outgoing -> RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
        else -> RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)
    }
    val background = when {
        bare -> Color.Transparent
        failed -> Otm.ErrorSoft
        outgoing -> Otm.Apricot
        else -> Otm.Card
    }
    val textPadding = if (framed) Modifier.padding(horizontal = 7.dp) else Modifier
    val actionsLabel = stringResource(R.string.message_actions)
    val selectLabel = stringResource(R.string.action_select)
    Column(
        modifier = modifier
            .graphicsLayer {
                val value = scale()
                scaleX = value
                scaleY = value
                // From its side of the screen, as it hangs there.
                transformOrigin = TransformOrigin(if (outgoing) 1f else 0f, 0.5f)
            }
            .widthIn(max = 290.dp)
            // A reaction added, a caption edited: the bubble grows to it rather than jumping.
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .then(if (bare) Modifier else Modifier.shadow(1.dp, shape, ambientColor = Otm.Shade.copy(alpha = 0.3f), spotColor = Otm.Shade.copy(alpha = 0.3f)))
            .then(if (bare) Modifier else Modifier.clip(shape))
            .background(background)
            .then(if (failed) Modifier.border(1.dp, Otm.ErrorLine, shape) else Modifier)
            .then(if (ring.alpha > 0f) Modifier.border(2.dp, ring, shape) else Modifier)
            // A tap opens the menu, a long press selects; while selecting, either toggles.
            .combinedClickable(
                onClick = onClick,
                onClickLabel = if (selecting) null else actionsLabel,
                onLongClick = onLongClick,
                onLongClickLabel = if (selecting) null else selectLabel,
            )
            .then(if (selecting) Modifier else Modifier.testTag("message-${message.id}"))
            .padding(
                horizontal = when {
                    bare -> 6.dp
                    framed -> 5.dp
                    else -> 12.dp
                },
                vertical = when {
                    bare -> 4.dp
                    framed -> 5.dp
                    else -> 8.dp
                },
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        message.senderName?.let {
            Text(it, style = OtmType.Secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = Otm.Slate, modifier = textPadding)
        }
        message.forwardedFrom?.let {
            Text(stringResource(R.string.forwarded_from, it), style = OtmType.Time, fontStyle = FontStyle.Italic, color = Otm.Slate, modifier = textPadding)
        }
        message.replyTo?.let { reply ->
            val onClickReply = reply.messageId?.takeIf { !selecting }?.let { id -> { onOpenReply(id) } }
            ReplyQuote(reply, textPadding.padding(vertical = 4.dp).testTag("replyQuote"), onClickReply, onLongClick)
        }
        if (album.isNotEmpty()) {
            AlbumGrid(album, onOpenAlbumItem, onLongClick, onCancelAlbumItem)
        } else if (media != null) {
            MediaContent(
                media,
                audio,
                outgoing = outgoing,
                onOpen = onOpenMedia,
                onLongClick = onLongClick,
                onPlayVoice = onPlayVoice,
                onVideoNoteSound = onVideoNoteSound,
                onCancelUpload = onCancelUpload,
            )
        }
        if (message.animatedEmoji != null) {
            StickerView(
                message.animatedEmoji,
                Modifier.size(96.dp).semantics { contentDescription = message.text }.testTag("animatedEmoji"),
                fallbackEmoji = message.text,
            )
        } else if (message.text.isNotEmpty()) {
            val context = LocalContext.current
            var revealed by remember(message.id, message.text, message.spans) { mutableStateOf(emptySet<Int>()) }
            var confirmLink by rememberSaveable { mutableStateOf<String?>(null) }
            // Built again only when what it shows changes, not on every redraw of the bubble.
            val palette = Otm
            val text = remember(palette, message.text, message.spans, selecting, highlight, revealed) {
                messageText(
                    palette, message.text,
                    message.spans,
                    selecting,
                    highlight,
                    revealed,
                    onReveal = { revealed = revealed + it },
                    onLink = { link -> if (link.hidden) confirmLink = link.url else openLink(context, link.url) },
                )
            }
            Text(
                text,
                inlineContent = remember(message.spans) { emojiContent(message.spans) },
                style = OtmType.Body,
                color = Otm.Ink,
                fontStyle = if (message.isMediaPlaceholder && message.choices == null) FontStyle.Italic else FontStyle.Normal,
                modifier = textPadding
                    .then(if (media != null) Modifier.padding(top = 4.dp) else Modifier)
                    // Text with links handles touches itself, so the bubble wouldn't get a long
                    // press (the menu) on it.
                    .then(if (!selecting && message.spans.any { it.kind is SpanKind.Link || it.kind == SpanKind.Spoiler }) Modifier.onLongPressFirst(onLongClick) else Modifier),
            )
            message.choices?.let { ChoicePanel(it, selecting, onSubmit) }
            // The text shown isn't the address: say where it really goes.
            confirmLink?.let { url ->
                OtmDialog(
                    title = stringResource(R.string.link_confirm_title),
                    text = url,
                    onDismiss = { confirmLink = null },
                    confirm = {
                        TextAction(stringResource(R.string.link_open), {
                            confirmLink = null
                            openLink(context, url)
                        }, Modifier.testTag("openLink"))
                    },
                )
            }
        }
        message.link?.let { card ->
            LinkCardView(card, onOpen = { onOpenLink(card.link) }, onLongClick = onLongClick, modifier = textPadding.padding(top = 6.dp, bottom = 2.dp))
        }
        // The first composition, including a recycled row, starts with no animation.
        val pulse = remember(message.id) { ReactionPulse(message.reactions) }
        LaunchedEffect(message.reactions) { pulse.update(message.reactions) }
        if (message.reactions.isNotEmpty()) {
            FlowRow(
                modifier = textPadding.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.reactions.forEach { chip -> Reaction(chip, outgoing, pulse, onClick = { onReactionClick(chip) }) }
            }
        }
        TimeLine(message, bare, textPadding.align(Alignment.End), bookmarked)
    }
}

/** "edited 20:31" and the delivery mark; on stickers and circles, on a small paper chip. */
@Composable
private fun TimeLine(message: MessageItem, onChip: Boolean, modifier: Modifier = Modifier, bookmarked: Boolean = false) {
    Row(
        modifier = modifier
            .padding(top = if (onChip) 4.dp else 0.dp)
            .then(if (onChip) Modifier.clip(RoundedCornerShape(10.dp)).background(Otm.TimeChip).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (bookmarked) Icon(OtmIcons.BookmarkFilled, stringResource(R.string.bookmarked), Modifier.size(11.dp).testTag("bookmarked"), tint = Otm.Slate)
        Text(
            listOfNotNull(stringResource(R.string.edited).takeIf { message.isEdited }, formatTime(message.date, clock = LocalClockFormat.current)).joinToString(" "),
            style = OtmType.Time,
            color = if (message.status == MessageStatus.Failed) Otm.Error else Otm.Meta,
        )
        message.status?.let { StatusMark(it) }
    }
}

/**
 * Delivery of your messages: a clock while sending, a plain circle with a check once sent,
 * a postmark (circle, check and cancellation waves) once read, a mark when it failed.
 */
@Composable
fun StatusMark(status: MessageStatus, modifier: Modifier = Modifier) {
    // Read here: semantics blocks can't read resources.
    val sent = stringResource(R.string.status_sent)
    val read = stringResource(R.string.status_read)
    when (status) {
        MessageStatus.Sending -> Icon(OtmIcons.Clock, stringResource(R.string.status_sending), tint = Otm.InkFaint, modifier = modifier.size(15.dp))
        MessageStatus.Failed -> Icon(OtmIcons.Alert, stringResource(R.string.status_not_sent), tint = Otm.Error, modifier = modifier.size(15.dp))
        MessageStatus.Sent -> Postmark(Otm.InkFaint, waves = false, modifier.semantics { contentDescription = sent })
        MessageStatus.Read -> Postmark(Otm.Slate, waves = true, modifier.semantics { contentDescription = read })
    }
}

@Composable
private fun Postmark(color: Color, waves: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.width(if (waves) 22.dp else 16.dp).height(16.dp)) {
        val u = size.height / 16f
        drawCircle(color, 6.5f * u, Offset(8 * u, 8 * u), style = Stroke(1.4f * u))
        val check = Path().apply {
            moveTo(5.2f * u, 8.2f * u)
            lineTo(7.1f * u, 10.1f * u)
            lineTo(10.8f * u, 6.2f * u)
        }
        drawPath(check, color, style = Stroke(1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (waves) {
            listOf(5.5f, 8f, 10.5f).forEach { y ->
                val wave = Path().apply {
                    moveTo(15 * u, y * u)
                    cubicTo(16.2f * u, (y - 0.8f) * u, 17.4f * u, (y + 0.8f) * u, 18.6f * u, y * u)
                    cubicTo(19.8f * u, (y - 0.8f) * u, 21f * u, (y + 0.8f) * u, 22f * u, y * u)
                }
                drawPath(wave, color, style = Stroke(1f * u))
            }
        }
    }
}

@Composable
fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .then(if (selected) Modifier.background(Otm.Slate) else Modifier.border(1.5.dp, Otm.InkFaint, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(OtmIcons.Check, stringResource(R.string.message_selected), tint = Otm.OnSlate, modifier = Modifier.size(15.dp))
    }
}

/** Only a newly chosen reaction pulses. Counts and reactor avatars can change independently. */
internal class ReactionPulse(private var previous: List<ReactionChip>) {
    private var emoji by mutableStateOf<String?>(null)
    private val scale = Animatable(1f)

    fun scaleFor(chip: ReactionChip) = if (chip.emoji != null && chip.emoji == emoji && chip.isChosen) scale.value else 1f

    suspend fun update(chips: List<ReactionChip>) {
        val added = chips.firstOrNull { chip ->
            chip.emoji != null && chip.isChosen && previous.none { it.emoji == chip.emoji && it.isChosen }
        }
        previous = chips
        emoji = added?.emoji
        if (emoji == null) return
        scale.snapTo(1f)
        scale.animateTo(1.14f, tween(90))
        scale.animateTo(1f, tween(150))
    }
}

@Composable
private fun Reaction(chip: ReactionChip, outgoing: Boolean, pulse: ReactionPulse, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .graphicsLayer {
                scaleX = pulse.scaleFor(chip)
                scaleY = scaleX
            }
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    chip.isChosen -> Otm.Haze
                    outgoing -> Otm.ApricotQuote
                    else -> Otm.Paper
                },
            )
            .then(if (chip.isChosen) Modifier.border(1.dp, Otm.RidgeLight, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(enabled = chip.emoji != null, onClick = onClick, role = Role.Button)
            .testTag("reaction-${chip.label}")
            .padding(start = 8.dp, end = if (chip.reactors.isEmpty()) 8.dp else 3.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Text(chip.label, style = OtmType.Secondary)
        if (chip.reactors.isEmpty()) {
            Text(
                " ${chip.count}",
                style = OtmType.Secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                color = if (chip.isChosen) Otm.SlateDeep else Otm.Ink,
            )
        } else {
            // The faces of who reacted, overlapping a little, the first on top.
            Row(Modifier.padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(-REACTOR_OVERLAP)) {
                chip.reactors.forEachIndexed { index, sender ->
                    ChatAvatar(
                        sender.id,
                        sender.name,
                        sender.photoFileId,
                        sender.minithumbnail,
                        Modifier
                            .zIndex((chip.reactors.size - index).toFloat())
                            .border(1.5.dp, if (chip.isChosen) Otm.Haze else if (outgoing) Otm.ApricotQuote else Otm.Paper, CircleShape)
                            .testTag("reactor-${sender.id}"),
                        size = REACTOR_FACE,
                    )
                }
            }
        }
    }
}

/** Quoted message with a bar on the left, in bubbles and above the input. */
@Composable
fun ReplyQuote(reply: ReplyPreview, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null) {
    val label = stringResource(R.string.show_replied_message)
    val clicks = if (onClick != null) Modifier.combinedClickable(onClickLabel = label, role = Role.Button, onLongClick = onLongClick, onClick = onClick) else Modifier
    Row(modifier.height(IntrinsicSize.Min).then(clicks)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(Otm.Ridge))
        reply.thumbnail?.let { thumbnail ->
            TdImage(
                thumbnail.fileId,
                thumbnail.minithumbnail,
                Modifier
                    .padding(start = 8.dp)
                    .size(QUOTE_THUMBNAIL)
                    .clip(if (thumbnail.round) CircleShape else RoundedCornerShape(6.dp))
                    .align(Alignment.CenterVertically)
                    .testTag("quoteThumbnail"),
            )
        }
        Column(Modifier.padding(start = if (reply.thumbnail != null) 8.dp else 10.dp)) {
            reply.senderName?.let {
                Text(it, style = OtmType.Secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = Otm.Slate, maxLines = 1)
            }
            Text(reply.text, style = OtmType.Preview, color = Otm.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Calls [onLongPress] on a long press here, seeing touches before what's inside (a text's
 * links) does; after it fires, the rest of the touch is consumed, so the link doesn't open.
 */
private fun Modifier.onLongPressFirst(onLongPress: () -> Unit) = pointerInput(onLongPress) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (ended == null) {
            onLongPress()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** [text] with its links and formatting, spoilers hidden until tapped, and search matches. */
private fun messageText(
    palette: dev.otmgram.ui.theme.Palette,
    original: String,
    spans: List<TextSpan>,
    selecting: Boolean,
    highlight: Highlight?,
    revealed: Set<Int>,
    onReveal: (Int) -> Unit,
    onLink: (SpanKind.Link) -> Unit,
): AnnotatedString = buildAnnotatedString {
    // Mask the annotated string itself, including its accessibility text.
    val hidden = spans.concealed(revealed)
    val text = original.maskedBy(hidden)
    var cursor = 0
    for (span in spans.sortedBy { it.start }) {
        val emoji = span.kind as? SpanKind.Emoji ?: continue
        if (span.start < cursor || hidden.any(span::overlaps)) continue
        append(text, cursor, span.start)
        appendInlineContent(emoji.id.toString(), text.substring(span.start, span.end))
        cursor = span.end
    }
    append(text, cursor, text.length)
    spans.forEachIndexed { i, span ->
        when (val kind = span.kind) {
            is SpanKind.Emoji -> Unit
            is SpanKind.Link -> if (!selecting && hidden.none(span::overlaps)) addLink(
                LinkAnnotation.Clickable("link", TextLinkStyles(SpanStyle(color = palette.SlateDeep, textDecoration = TextDecoration.Underline))) { onLink(kind) },
                span.start,
                span.end,
            )
            SpanKind.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), span.start, span.end)
            SpanKind.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), span.start, span.end)
            SpanKind.Strikethrough -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), span.start, span.end)
            SpanKind.Code -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = palette.Haze), span.start, span.end)
            SpanKind.Spoiler -> if (i !in revealed) {
                // A solid bar until tapped.
                addStyle(SpanStyle(color = palette.InkSoft, background = palette.InkSoft), span.start, span.end)
                if (!selecting) addLink(LinkAnnotation.Clickable("spoiler") { onReveal(i) }, span.start, span.end)
            }
        }
    }
    if (highlight != null) highlight(text, highlight.query, if (highlight.current) palette.MarkNow else palette.Mark)
}

private val SENDER_AVATAR = 34.dp
private val QUOTE_THUMBNAIL = 36.dp
private val REACTOR_FACE = 20.dp
private val REACTOR_OVERLAP = 5.dp
private const val FLASH_IN_MS = 150
private const val FLASH_OUT_MS = 1_100
private const val BOUNCE_SCALE = 1.05f
private const val SELECT_MS = 180

private fun emojiContent(spans: List<TextSpan>): Map<String, InlineTextContent> =
    spans.mapNotNull { (it.kind as? SpanKind.Emoji)?.id }.distinct().associate { id ->
        id.toString() to InlineTextContent(Placeholder(1.25.em, 1.25.em, PlaceholderVerticalAlign.Center)) { fallback ->
            val stickers = LocalStickers.current
            val media by produceState<MessageMedia.Sticker?>(null, id, stickers) {
                try {
                    value = stickers?.customEmoji(id)?.toMedia()
                } catch (_: TdException) {
                    // The Unicode alternative stays visible offline.
                }
            }
            media?.let { StickerView(it, Modifier.fillMaxSize(), fallbackEmoji = fallback, inline = true) }
                ?: Text(fallback, style = OtmType.Body)
        }
    }
