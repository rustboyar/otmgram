package dev.otmgram.ui.chat

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.otmgram.R
import dev.otmgram.core.media.FilmLook
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import dev.otmgram.ui.theme.DialogTags
import dev.otmgram.ui.theme.FullScreenDialog
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmDialog
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.OtmgramTheme
import dev.otmgram.ui.theme.PillField
import dev.otmgram.ui.theme.PrimaryButton
import dev.otmgram.ui.theme.ProseKeyboard
import dev.otmgram.ui.theme.TextAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun MediaPreviewScreen(
    draft: MediaDraft<Uri>,
    chatTitle: String,
    defaultQuality: SendQuality,
    sizes: SizeEstimate?,
    initialCaption: String,
    onSend: (String, SendQuality, Boolean) -> Unit,
    onDismiss: () -> Unit,
    films: FilmPreviews,
    lastFilm: FilmLook.Stock? = null,
    onAdd: () -> Unit = {},
    onReplace: () -> Unit = {},
    onFile: () -> Unit = {},
    onLocation: () -> Unit = {},
    onVoice: () -> Unit = {},
) {
    val context = LocalContext.current
    val items = draft.items
    val peek = draft.peek
    val visible = if (peek == null) items else listOf(peek)
    var types by remember(draft) { mutableStateOf(emptyMap<Uri, String>()) }
    LaunchedEffect(visible.toSet()) {
        // A cloud provider may block even when querying the type. Keep resolved entries across taps.
        types = types.filterKeys { it in items || it == peek }
        for (item in visible) {
            if (item in types) continue
            val type = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.getType(item) }.getOrNull().orEmpty()
            }
            types = types + (item to type)
            if (!type.startsWith("image/") && !type.startsWith("video/")) draft.markUnavailable(item, true)
        }
    }
    val photos = remember(types, visible) { visible.filter { types[it].orEmpty().startsWith("image/") && types[it] != "image/gif" } }
    val videos = remember(types) { types.filterValues { it.startsWith("video/") }.keys }
    val animated = visible.size > 1 && visible.any { types[it] == "image/gif" }
    val ready = visible.all { it in types && it !in draft.unavailable }
    val quality = draft.quality ?: defaultQuality
    val caption = draft.caption ?: initialCaption
    var showQuality by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var confirmFiles by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val send: (Boolean) -> Unit = { asFiles ->
        if (draft.preparingItem == null && (draft.peek == null || draft.items.isEmpty())) {
            keyboard?.hide()
            draft.selectPreview()
            onSend(caption, quality, asFiles)
        }
    }
    fun add() {
        if (draft.returnToGallery) {
            draft.returnToAlbum = false
            draft.page = MediaPage.Gallery
        } else onAdd()
    }
    val confirmClose = draft.hasEdits || caption != initialCaption || (draft.page == MediaPage.Gallery && items.isNotEmpty())
    fun replace() {
        if (draft.returnToGallery) draft.page = MediaPage.Gallery else onReplace()
    }
    fun close() {
        if (draft.replace != null && draft.page == MediaPage.Gallery) {
            draft.replace = null
            draft.page = MediaPage.Preview
        } else if (confirmClose) {
            discard = true
        } else onDismiss()
    }
    fun back() {
        when {
            draft.session != null -> if (draft.hasToolChanges(photos)) discard = true else draft.finish(false, photos)
            draft.page == MediaPage.Album -> draft.page = MediaPage.Preview
            draft.returnToAlbum -> {
                draft.returnToAlbum = false
                draft.page = MediaPage.Album
            }
            draft.returnToGallery -> draft.returnToGrid()
            else -> close()
        }
    }

    val captionBar: @Composable () -> Unit = {
        if (peek == null && draft.unavailable.isNotEmpty() && (draft.page != MediaPage.Preview || draft.active !in draft.unavailable)) {
            MediaNote(stringResource(R.string.media_bad_item))
        }
        if (peek != null && items.isNotEmpty()) {
            if (draft.limitReached) {
                MediaNote(stringResource(R.string.media_limit))
            } else {
                PrimaryButton(
                    stringResource(R.string.media_add_selection), draft::selectPreview,
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("selectPreview"), enabled = ready,
                )
            }
        } else {
            CaptionBar(
                caption, { draft.selectPreview(); draft.caption = it }, visible.size, ready, { send(false) },
                compact = draft.page == MediaPage.Preview && !WindowInsets.isImeVisible,
            )
        }
    }

    val galleryState = rememberSaveableStateHolder()
    if (draft.page == MediaPage.Gallery) {
        galleryState.SaveableStateProvider("gallery") {
            GallerySheet(
                draft, chatTitle, quality, ::close, confirmClose, { showQuality = true }, if (draft.replace == null) onAdd else onReplace,
                onFile = { onDismiss(); onFile() },
                onLocation = { onDismiss(); onLocation() },
                onVoice = { onDismiss(); onVoice() },
                caption = captionBar,
            )
        }
    } else {
        val album = draft.page == MediaPage.Album
        val dark = !album || Otm.evening
        FullScreenDialog(::back, dark = dark) {
            OtmgramTheme(dark) {
                val background = if (album) Otm.Paper else Otm.Night
                val keyboardVisible = WindowInsets.isImeVisible
                val captioning = keyboardVisible && draft.session == null
                val window = LocalWindowInfo.current.containerSize
                val tight = with(LocalDensity.current) { window.height.toDp() < 580.dp }
                val landscape = window.width > window.height && with(LocalDensity.current) { window.width.toDp() >= 560.dp }
                val session = draft.session
                Column(Modifier.fillMaxSize().background(background).safeDrawingPadding().then(DialogTags)) {
                    if (!keyboardVisible || !tight) {
                        if (session != null) {
                            EditorHeader(onCancel = ::back, onDone = { draft.finish(true, photos) })
                        } else {
                            MediaHeader(draft, chatTitle, quality, ::back, { showQuality = true }, ::add, ::replace, { confirmFiles = true })
                        }
                    }
                    if (!captioning && peek == null && draft.limitReached) MediaNote(stringResource(R.string.media_limit))
                    if (animated && !captioning) MediaNote(stringResource(R.string.media_gif_separate))
                    val item = draft.previewItem
                    val panelCaption = !album && item != null && item in types
                    if (album && !captioning) {
                        AlbumPanel(draft, videos, ::add, landscape, Modifier.weight(1f))
                    } else if (item != null && item !in types) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else if (item != null) {
                        key(item) {
                            PhotoPanel(
                                item, draft, item in photos, videos, films, lastFilm, photos.size, keyboardVisible, tight, landscape, ::add,
                                caption = if (panelCaption) captionBar else null,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextAction(stringResource(R.string.media_add), ::add)
                        }
                    }
                    if (session == null) {
                        if (!panelCaption && !captioning && draft.removed != null) RemovalNotice(draft, Modifier.fillMaxWidth())
                        if (!panelCaption && items.isNotEmpty() && peek == null) captionBar()
                    }
                }
            }
        }
    }
    if (showQuality) QualitySheet(quality, sizes, draft.hasEdits, { draft.quality = it; showQuality = false }, { showQuality = false })
    val progress = draft.preparingItem
    val failure = draft.failure
    if (progress != null) {
        OtmDialog(
            title = if (progress == 0) stringResource(R.string.sending) else stringResource(R.string.preparing_media) + " $progress/${items.size}",
            onDismiss = onDismiss, dismissLabel = stringResource(R.string.media_background),
            confirm = { CircularProgressIndicator(Modifier.size(24.dp)) },
        )
    } else if (failure != null) {
        val failed = failure.item
        val review = { draft.failure = null }
        OtmDialog(
            title = when {
                failed == null -> stringResource(R.string.media_send_failed)
                items.size == 1 -> stringResource(R.string.media_prepare_single)
                else -> stringResource(R.string.media_prepare_failed, failed, items.size)
            },
            text = stringResource(if (failed == null) R.string.media_send_help else R.string.media_prepare_help),
            onDismiss = review,
            dismissLabel = stringResource(R.string.media_review),
            confirm = {
                if (failed != null) {
                    TextAction(stringResource(R.string.media_replace), {
                        review()
                        draft.replace = draft.active
                        replace()
                    }, Modifier.testTag("replaceFailed"))
                } else {
                    TextAction(stringResource(R.string.retry), {
                        review()
                        send(failure.asFiles)
                    }, Modifier.testTag("retrySend"), enabled = ready)
                }
            },
        )
    } else if (discard || confirmFiles) {
        val files = confirmFiles
        val tool = draft.session != null
        val dismiss = {
            discard = false
            confirmFiles = false
        }
        OtmDialog(
            title = stringResource(
                when {
                    tool -> R.string.media_discard_tool
                    !files -> R.string.media_discard
                    draft.hasEdits -> R.string.media_files_prompt
                    else -> R.string.media_files_action
                },
            ),
            text = when {
                tool -> stringResource(R.string.media_discard_tool_detail)
                files -> stringResource(R.string.media_files_hint)
                else -> null
            },
            onDismiss = dismiss,
            confirm = {
                if (files) {
                    TextAction(stringResource(R.string.send), {
                        confirmFiles = false
                        send(true)
                    }, Modifier.testTag("confirmMediaAction"))
                } else {
                    Row(
                        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Otm.ErrorSoft)
                            .clickable(role = Role.Button) {
                                dismiss()
                                if (tool) draft.finish(false, photos) else onDismiss()
                            }.testTag("confirmMediaAction")
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(OtmIcons.Trash, null, Modifier.size(18.dp), tint = Otm.Error)
                        Text(stringResource(R.string.media_discard_action), style = OtmType.Button.copy(fontSize = 15.sp), color = Otm.Error)
                    }
                }
            },
        )
    }
}

@Composable
internal fun MediaNote(message: String) {
    Text(message, style = OtmType.Secondary, color = Otm.InkSoft, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
}

@Composable
internal fun RemovalNotice(draft: MediaDraft<Uri>, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.media_removed), style = OtmType.Body, color = Otm.Ink, modifier = Modifier.weight(1f, fill = false))
        TextAction(stringResource(R.string.media_undo), draft::undoRemoval, Modifier.testTag("undoRemoval"))
    }
}

@Composable
internal fun PreviewTopBar(onBack: () -> Unit, backTag: String, backLabel: String, content: @Composable RowScope.() -> Unit) {
    val titleHeight = with(LocalDensity.current) { OtmType.Name.lineHeight.toDp() + OtmType.Secondary.lineHeight.toDp() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = maxOf(52.dp, titleHeight)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn(OtmIcons.Back, backLabel, onBack, tag = backTag, size = 48.dp)
        content()
    }
}

@Composable
private fun MediaHeader(
    draft: MediaDraft<Uri>,
    title: String,
    quality: SendQuality,
    back: () -> Unit,
    qualityMenu: () -> Unit,
    add: () -> Unit,
    replace: () -> Unit,
    files: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val n = draft.items.size
    val album = draft.page == MediaPage.Album
    PreviewTopBar(back, "cancelSend", stringResource(R.string.back)) {
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, style = OtmType.Name, color = Otm.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n > 0 || draft.peek != null) Text(
                when {
                    draft.peek != null -> stringResource(R.string.media_preview)
                    album -> pluralStringResource(R.plurals.media_items, n, n)
                    else -> stringResource(R.string.media_position, draft.index + 1, n)
                },
                style = OtmType.Secondary, color = Otm.InkSoft, maxLines = 1,
            )
        }
        if (draft.peek != null) {
            if (n == 0) {
                QualityButton(quality, qualityMenu)
                TextAction(stringResource(R.string.media_select), draft::selectPreview, Modifier.testTag("selectPreview"), enabled = draft.peek !in draft.unavailable)
            }
        } else if (album) {
            TextAction(stringResource(R.string.media_apply), back, Modifier.testTag("albumDone"))
        } else {
            if (n > 1) {
                Row(
                    Modifier.clip(CircleShape).clickable(role = Role.Button) {
                        draft.returnToAlbum = false
                        draft.page = MediaPage.Album
                    }.heightIn(min = 48.dp).padding(horizontal = 8.dp).testTag("album"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(OtmIcons.Album, null, Modifier.size(16.dp), tint = Otm.Slate)
                    Text(stringResource(R.string.media_album), style = OtmType.Secondary, color = Otm.Slate)
                }
            }
            QualityButton(quality, qualityMenu)
            Box {
                IconBtn(OtmIcons.More, stringResource(R.string.media_more), { menu = true }, size = 48.dp, tag = "mediaMore")
                DropdownMenu(menu, { menu = false }) {
                    if (n < MAX_PICKED_MEDIA) DropdownMenuItem({ Text(stringResource(R.string.media_add)) }, { menu = false; add() })
                    draft.active?.let { active ->
                        DropdownMenuItem({ Text(stringResource(R.string.media_replace)) }, { menu = false; draft.replace = active; replace() })
                        DropdownMenuItem({ Text(stringResource(R.string.media_remove)) }, { menu = false; draft.remove(active) })
                        DropdownMenuItem({ Text(stringResource(R.string.media_files_action)) }, { menu = false; files() })
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptionBar(value: String, onChange: (String) -> Unit, count: Int, ready: Boolean, send: () -> Unit, compact: Boolean) {
    // Change the visible lines without switching keyboards or flattening the caption.
    val lines = when {
        compact -> 1
        LocalWindowInfo.current.containerSize.run { width > height } -> 2
        else -> 3
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillField(
            value, onChange, Modifier.weight(1f).testTag("caption"), stringResource(R.string.caption),
            maxLines = lines, singleLine = false, keyboardOptions = ProseKeyboard, bordered = true,
        )
        Box {
            IconBtn(
                OtmIcons.Send, if (count > 1) pluralStringResource(R.plurals.media_send_count, count, count) else stringResource(R.string.send),
                send, tint = Otm.OnSlate, background = Otm.Slate, size = 48.dp, iconSize = 25.dp, tag = "sendMedia", enabled = count > 0 && ready,
            )
            if (count > 1) Box(Modifier.align(Alignment.TopEnd).size(20.dp).background(Otm.SlateDeep, CircleShape).border(1.dp, Otm.Paper, CircleShape), contentAlignment = Alignment.Center) {
                Text(count.toString(), style = OtmType.Time, color = Otm.OnSlate)
            }
        }
    }
}

@Composable
internal fun MediaTool(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, active: Boolean = false) {
    val tint = when {
        !enabled -> Otm.InkFaint
        active -> Otm.Slate
        else -> Otm.Ink
    }
    Column(
        modifier.widthIn(min = 48.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(23.dp), tint = tint)
        Text(label, style = OtmType.Secondary, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
