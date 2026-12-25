package dev.otmgram.ui.chat

import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.core.Strings
import dev.otmgram.core.media.FilmLook
import dev.otmgram.data.FilmPreview
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import dev.otmgram.ui.format.formatSize
import dev.otmgram.ui.theme.DialogTags
import dev.otmgram.ui.theme.FullScreenDialog
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmDialog
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.PillField
import dev.otmgram.ui.theme.ProseKeyboard
import dev.otmgram.ui.theme.TextAction
import dev.otmgram.ui.theme.paper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The photo in each film, to pick one by seeing it: None first, then the one used last, then
 * the others in tungsten's order. With the credit, as the looks are tungsten's.
 */
@Composable
internal fun FilmStrip(preview: FilmPreview, film: FilmLook.Stock?, lastFilm: FilmLook.Stock?, onPick: (FilmLook.Stock?) -> Unit) {
    val order = remember(lastFilm) { listOf<FilmLook.Stock?>(null) + listOfNotNull(lastFilm) + FilmLook.Stock.entries.filter { it != lastFilm } }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun page(direction: Int) {
        scope.launch { scroll.animateScrollBy(direction * scroll.viewportSize * .8f) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            IconBtn(
                OtmIcons.Earlier, stringResource(R.string.media_previous_films), { page(-1) },
                enabled = scroll.canScrollBackward, tag = "previousFilms", size = 48.dp,
            )
            Row(
                Modifier.weight(1f, fill = false).horizontalScroll(scroll).testTag("filmStrip"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (stock in order) {
                    val thumbnail by produceState<ImageBitmap?>(null, preview, stock) { value = preview.thumbnail(stock).asImageBitmap() }
                    val selected = stock == film
                    val focus = remember { BringIntoViewRequester() }
                    LaunchedEffect(selected) { if (selected) focus.bringIntoView() }
                    Column(
                        Modifier.widthIn(min = 60.dp).bringIntoViewRequester(focus).clip(RoundedCornerShape(12.dp))
                            .selectable(selected = selected, role = Role.RadioButton) { onPick(stock) }
                            .testTag("film-${stock?.name ?: "None"}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(56.dp)
                                .then(if (selected) Modifier.border(2.dp, Otm.Slate, RoundedCornerShape(12.dp)).padding(3.dp) else Modifier)
                                .clip(RoundedCornerShape(if (selected) 9.dp else 12.dp))
                                .background(Otm.Haze),
                        ) {
                            thumbnail?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
                        }
                        Text(stringResource(filmName(stock)), style = OtmType.Secondary, color = if (selected) Otm.Slate else Otm.Ink)
                    }
                }
            }
            IconBtn(
                OtmIcons.Later, stringResource(R.string.media_next_films), { page(1) },
                enabled = scroll.canScrollForward, tag = "nextFilms", size = 48.dp,
            )
        }
        val uriHandler = LocalUriHandler.current
        Box(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { uriHandler.openUri(TUNGSTEN_URL) }.testTag("filmCredit"),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.film_credit), style = OtmType.Secondary, color = Otm.InkSoft)
        }
    }
}

@StringRes
private fun filmName(stock: FilmLook.Stock?): Int = when (stock) {
    null -> R.string.film_none
    FilmLook.Stock.Cinestill800T -> R.string.film_800t
    FilmLook.Stock.Cinestill50D -> R.string.film_50d
    FilmLook.Stock.Portra400 -> R.string.film_portra
    FilmLook.Stock.Ektar100 -> R.string.film_ektar
    FilmLook.Stock.Superia400 -> R.string.film_superia
    FilmLook.Stock.TriX400 -> R.string.film_trix
}

private const val TUNGSTEN_URL = "https://github.com/ian-te/tungsten"

/** "About 2.4 MB instead of 31 MB", or the size as it goes. */
internal fun sizeLine(sizes: SizeEstimate?, quality: SendQuality, strings: Strings): String = when {
    sizes == null -> strings.get(
        when (quality) {
            SendQuality.SD -> R.string.size_sd_unknown
            SendQuality.HD -> R.string.size_hd_unknown
            SendQuality.Original -> R.string.size_full_unknown
        },
    )
    quality == SendQuality.Original -> strings.get(R.string.size_full, formatSize(sizes.original))
    sizes.of(quality) < sizes.original * 9 / 10 -> strings.get(R.string.size_compressed, formatSize(sizes.of(quality)), formatSize(sizes.original))
    else -> strings.get(R.string.size_already_small, formatSize(sizes.original))
}

/** Picked files (sent as they are) with a caption field, before sending. */
@Composable
fun FilesPreviewScreen(
    uris: List<Uri>,
    chatTitle: String,
    initialCaption: String,
    onSend: (caption: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Names and sizes come from the app that has the files, which may be slow to answer.
    val files by produceState(emptyList(), uris) {
        value = withContext(Dispatchers.IO) {
            uris.map { uri ->
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) to formatSize(it.getLong(1)) else null }
                }.getOrNull() ?: (uri.lastPathSegment.orEmpty() to "")
            }
        }
    }
    SendPreview(
        title = pluralStringResource(R.plurals.files_count, uris.size, uris.size),
        chatTitle = chatTitle,
        initialCaption = initialCaption,
        captionTag = "fileCaption",
        sendTag = "sendFiles",
        onSend = onSend,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files) { (name, size) ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Otm.Card).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Otm.Haze), contentAlignment = Alignment.Center) {
                        Icon(OtmIcons.File, null, tint = Otm.SlateDeep, modifier = Modifier.size(22.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(name, style = OtmType.Body.copy(fontWeight = FontWeight.Medium), color = Otm.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (size.isNotEmpty()) Text(size, style = OtmType.Secondary, color = Otm.InkSoft)
                    }
                }
            }
        }
        Text(stringResource(R.string.files_hint), style = OtmType.Secondary, color = Otm.InkSoft, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun SendPreview(
    title: String,
    chatTitle: String,
    initialCaption: String,
    captionTag: String,
    sendTag: String,
    onSend: (caption: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    body: @Composable ColumnScope.() -> Unit,
) {
    var caption by rememberSaveable { mutableStateOf(initialCaption) }
    FullScreenDialog(onDismiss) {
        Column(modifier.fillMaxSize().paper().systemBarsPadding().imePadding().then(DialogTags)) {
            PreviewTopBar(onDismiss, "cancelSend", stringResource(R.string.back)) {
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(title, style = OtmType.Name, color = Otm.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.send_to, chatTitle), style = OtmType.Secondary, color = Otm.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = body)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = stringResource(R.string.caption),
                    maxLines = 4,
                    bordered = true,
                    keyboardOptions = ProseKeyboard,
                    modifier = Modifier.weight(1f).testTag(captionTag),
                )
                IconBtn(OtmIcons.Send, stringResource(R.string.send), { onSend(caption) }, tint = Otm.OnSlate, background = Otm.Slate, size = 48.dp, iconSize = 25.dp, tag = sendTag)
            }
        }
    }
}

/** A share is a proposed message. The destination chat's composer is never involved. */
@Composable
internal fun SharedTextPreview(
    recipient: String,
    initial: String,
    sending: Boolean,
    failed: Boolean,
    onSend: (String) -> Unit,
    onChangeChat: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    OtmDialog(
        title = stringResource(R.string.share_message, recipient),
        onDismiss = { if (!sending) onChangeChat() },
        dismissLabel = stringResource(R.string.share_change),
        content = {
            PillField(
                value = text,
                onValueChange = { if (!sending) text = it },
                modifier = Modifier.fillMaxWidth().testTag("sharedText"),
                maxLines = 8,
                bordered = true,
                placeholder = stringResource(R.string.composer_message),
            )
            if (failed) Text(stringResource(R.string.share_send_failed), style = OtmType.Secondary, color = Otm.Error)
        },
        confirm = {
            if (sending) CircularProgressIndicator(Modifier.size(24.dp)) else TextAction(
                stringResource(R.string.send), { onSend(text) }, enabled = recipient.isNotBlank() && text.isNotBlank(),
            )
        },
    )
}

@Composable
internal fun ShareProgress(item: Int, total: Int, failure: ShareFailure?, onRetry: () -> Unit, onChangeChat: () -> Unit) {
    OtmDialog(
        title = when (failure) {
            null -> stringResource(R.string.share_preparing, item.coerceAtLeast(1), total)
            ShareFailure.TooLarge -> stringResource(R.string.share_too_large)
            ShareFailure.NoRoom -> stringResource(R.string.share_no_room)
            ShareFailure.Other -> stringResource(R.string.share_failed)
        },
        onDismiss = onChangeChat,
        dismissLabel = stringResource(R.string.share_change),
        confirm = {
            when (failure) {
                null -> CircularProgressIndicator(Modifier.size(24.dp))
                // No retry can make an oversized file fit.
                ShareFailure.TooLarge -> Unit
                else -> TextAction(stringResource(R.string.retry), onRetry, Modifier.testTag("retryShare"))
            }
        },
    )
}
