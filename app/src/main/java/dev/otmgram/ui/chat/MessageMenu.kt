package dev.otmgram.ui.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.otmgram.R
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.format.formatTime
import dev.otmgram.ui.theme.ChatAvatar
import dev.otmgram.ui.theme.DialogTags
import dev.otmgram.ui.theme.FullScreenDialog
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmDialog
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction

/**
 * A message's menu, opened by a tap, floating over the dimmed chat: reactions on top, the message, and the
 * actions below it, on the message's side.
 */
@Composable
fun MessageMenuOverlay(
    menu: MessageMenu,
    origin: Offset?,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onSave: () -> Unit,
    onSelect: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bookmarked: Boolean = false,
    onBookmark: (() -> Unit)? = null,
) {
    val message = menu.message
    FullScreenDialog(onDismiss) {
        val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
        val transition = rememberTransition(shown, label = "menu")
        val progress by transition.animateFloat({ tween(MENU_IN_MS) }, label = "opening") { if (it) 1f else 0f }
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(Otm.Paper.copy(alpha = progress * 0.78f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .systemBarsPadding()
                .padding(12.dp)
                .then(DialogTags),
        ) {
            val compact = maxHeight < 740.dp || LocalDensity.current.fontScale > 1.15f
            var pivot by remember { mutableStateOf(TransformOrigin(if (message.isOutgoing) 1f else 0f, 0.5f)) }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .onGloballyPositioned { layout ->
                        if (origin != null && layout.size.width > 0 && layout.size.height > 0) {
                            val local = origin - layout.positionInWindow()
                            pivot = TransformOrigin(
                                (local.x / layout.size.width).coerceIn(0f, 1f),
                                (local.y / layout.size.height).coerceIn(0f, 1f),
                            )
                        }
                    }
                    .graphicsLayer {
                        transformOrigin = pivot
                        alpha = progress
                        scaleX = 0.78f + 0.22f * progress
                        scaleY = scaleX
                    }
                    .animateContentSize(tween(160))
                    .verticalScroll(rememberScrollState())
                    .testTag("messageMenu"),
                horizontalAlignment = if (message.isOutgoing) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            ) {
                if (menu.reactions.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .widthIn(max = 330.dp)
                            .shadow(6.dp, RoundedCornerShape(26.dp), ambientColor = Otm.Shade.copy(alpha = 0.3f), spotColor = Otm.Shade.copy(alpha = 0.3f))
                            .background(Otm.Card, RoundedCornerShape(26.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(menu.reactions) { emoji ->
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).clickable(role = Role.Button) { onReact(emoji) }.testTag("react-$emoji"),
                                contentAlignment = Alignment.Center,
                            ) { Text(emoji, fontSize = 22.sp) }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .widthIn(max = 290.dp)
                        .shadow(6.dp, BUBBLE_SHAPE, ambientColor = Otm.Shade.copy(alpha = 0.3f), spotColor = Otm.Shade.copy(alpha = 0.3f))
                        .background(if (message.isOutgoing) Otm.Apricot else Otm.Card, BUBBLE_SHAPE)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    message.senderName?.let { Text(it, style = OtmType.Secondary.copy(fontWeight = FontWeight.SemiBold), color = Otm.Slate) }
                    Text(
                        message.previewText.takeIf { it.isNotEmpty() } ?: message.media?.label() ?: "",
                        style = OtmType.Body,
                        color = Otm.Ink,
                        maxLines = if (compact) 1 else 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(message.date, clock = LocalClockFormat.current), style = OtmType.Time, color = Otm.Meta)
                        message.status?.let { StatusMark(it) }
                    }
                }
                if (menu.reactedBy.isNotEmpty()) {
                    var expanded by rememberSaveable { mutableStateOf(false) }
                    if (compact) {
                        Row(
                            Modifier.width(230.dp).clip(RoundedCornerShape(18.dp)).background(Otm.Card)
                                .clickable(role = Role.Button) { expanded = !expanded }
                                .heightIn(min = 48.dp).padding(horizontal = 14.dp).testTag("toggleReactors"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.reacted_by), style = OtmType.Body, color = Otm.Ink, modifier = Modifier.weight(1f))
                            Icon(if (expanded) OtmIcons.ChevronUp else OtmIcons.ChevronDown, null, tint = Otm.Meta)
                        }
                    }
                    if (!compact || expanded) ReactedBy(menu.reactedBy)
                }
                Column(
                    modifier = Modifier
                        .width(230.dp)
                        .shadow(6.dp, RoundedCornerShape(18.dp), ambientColor = Otm.Shade.copy(alpha = 0.3f), spotColor = Otm.Shade.copy(alpha = 0.3f))
                        .background(Otm.Card, RoundedCornerShape(18.dp))
                        .padding(vertical = 6.dp),
                ) {
                    if (menu.canReply) MenuAction(OtmIcons.Reply, stringResource(R.string.action_reply), "reply", onReply)
                    if (menu.canEdit) MenuAction(OtmIcons.Edit, stringResource(R.string.action_edit), "edit", onEdit)
                    if (menu.canCopy) MenuAction(OtmIcons.Copy, stringResource(R.string.action_copy), "copy", onCopy)
                    if (menu.canForward) MenuAction(OtmIcons.Forward, stringResource(R.string.action_forward), "forward", onForward)
                    if (menu.canSave) MenuAction(OtmIcons.Save, stringResource(R.string.action_save), "save", onSave)
                    if (onBookmark != null) MenuAction(if (bookmarked) OtmIcons.BookmarkFilled else OtmIcons.Bookmark, stringResource(if (bookmarked) R.string.unbookmark else R.string.bookmark), "bookmark", onBookmark)
                    if (menu.canPin) {
                        if (menu.isPinned) {
                            MenuAction(OtmIcons.Unpin, stringResource(R.string.action_unpin), "unpin", onPin)
                        } else {
                            MenuAction(OtmIcons.Pushpin, stringResource(R.string.action_pin), "pin", onPin)
                        }
                    }
                    MenuAction(OtmIcons.Select, stringResource(R.string.action_select), "select", onSelect)
                    if (menu.canDeleteForSelf || menu.canDeleteForEveryone) {
                        MenuAction(OtmIcons.Trash, stringResource(R.string.action_delete), "delete", onDelete, danger = true)
                    }
                }
            }
        }
    }
}

private val BUBBLE_SHAPE = RoundedCornerShape(18.dp)
private const val MENU_IN_MS = 190

/** Who reacted, with what: a few rows, then scrolling. */
@Composable
private fun ReactedBy(reactors: List<Reactor>) {
    LazyColumn(
        modifier = Modifier
            .width(230.dp)
            .heightIn(max = 188.dp)
            .shadow(6.dp, RoundedCornerShape(18.dp), ambientColor = Otm.Shade.copy(alpha = 0.3f), spotColor = Otm.Shade.copy(alpha = 0.3f))
            .background(Otm.Card, RoundedCornerShape(18.dp))
            .testTag("reactedBy"),
        contentPadding = PaddingValues(vertical = 6.dp),
    ) {
        items(reactors) { reactor ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val sender = reactor.sender
                ChatAvatar(sender.id, sender.name, sender.photoFileId, sender.minithumbnail, size = 28.dp)
                Text(sender.name, style = OtmType.Body, color = Otm.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(reactor.emoji, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun MenuAction(icon: ImageVector, label: String, tag: String, onClick: () -> Unit, danger: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick, role = Role.Button).testTag(tag).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = if (danger) Otm.Error else Otm.Meta, modifier = Modifier.size(22.dp))
        Text(label, style = OtmType.Body.copy(fontSize = 16.sp), color = if (danger) Otm.Error else Otm.Ink)
    }
}

@Composable
fun DeleteDialog(request: DeleteRequest, onDelete: (forEveryone: Boolean) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    // Only offered when both ways are possible; otherwise it's whichever one is.
    var forEveryone by rememberSaveable { mutableStateOf(request.canDeleteForEveryone) }
    val count = request.messageIds.size
    OtmDialog(
        modifier = modifier,
        title = pluralStringResource(R.plurals.delete_title, count, count),
        text = request.quote?.let { stringResource(R.string.quote, it.take(140)) },
        onDismiss = onDismiss,
        confirm = {
            TextAction(
                stringResource(R.string.action_delete),
                { onDelete(if (request.canDeleteForSelf) forEveryone else true) },
                Modifier.testTag(if (forEveryone) "deleteForEveryone" else "deleteForMe"),
                color = Otm.Error,
            )
        },
        content = if (request.canDeleteForEveryone && request.canDeleteForSelf) {
            {
                Row(
                    modifier = Modifier
                        .toggleable(forEveryone, role = Role.Checkbox) { forEveryone = it }
                        .testTag("forEveryone")
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SelectionMark(forEveryone)
                    Text(stringResource(R.string.delete_for_everyone), style = OtmType.Body, color = Otm.Ink)
                }
            }
        } else {
            null
        },
    )
}
