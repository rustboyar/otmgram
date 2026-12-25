package dev.otmgram.ui.chat

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.data.DeviceGallery
import dev.otmgram.data.GalleryAsset
import dev.otmgram.data.GalleryFolder
import dev.otmgram.ui.format.formatDuration
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

@Composable
internal fun GalleryFolderButton(name: String?, open: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = open).testTag("galleryAlbums"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(name ?: stringResource(R.string.gallery_recent), Modifier.weight(1f, fill = false), style = OtmType.Name, color = Otm.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(OtmIcons.ChevronDown, null, Modifier.size(18.dp), tint = Otm.SlateDeep)
    }
}

@Composable
internal fun GalleryFolderMenu(
    gallery: DeviceGallery,
    close: () -> Unit,
    browse: (() -> Unit)?,
    manage: (() -> Unit)?,
    choose: (GalleryFolder?) -> Unit,
) {
    var folders by remember { mutableStateOf<List<GalleryFolder>?>(null) }
    LaunchedEffect(gallery) {
        folders = try {
            gallery.folders()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    fun pick(folder: GalleryFolder?) {
        choose(folder)
        close()
    }
    DropdownMenu(true, close, Modifier.widthIn(min = 184.dp).heightIn(max = 320.dp)) {
        DropdownMenuItem({ Text(stringResource(R.string.gallery_recent)) }, { pick(null) })
        if (browse != null) {
            DropdownMenuItem(
                { Text(stringResource(R.string.media_attach_browse)) },
                { close(); browse() },
                Modifier.testTag("browseAll"), leadingIcon = { Icon(OtmIcons.Gallery, null) },
            )
        }
        if (manage != null) DropdownMenuItem({ Text(stringResource(R.string.gallery_access_more)) }, { close(); manage() })
        if (folders == null) CircularProgressIndicator(Modifier.padding(16.dp).size(20.dp))
        if (!folders.isNullOrEmpty()) {
            Text(stringResource(R.string.gallery_albums), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = OtmType.Secondary, color = Otm.InkSoft)
        }
        for (album in folders.orEmpty()) {
            DropdownMenuItem(
                { Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, { pick(album) },
                leadingIcon = { Icon(OtmIcons.Folder, null, tint = Otm.Slate) },
            )
        }
    }
}

private const val PAGE_SIZE = 72

@Composable
internal fun GalleryGrid(gallery: DeviceGallery, folder: String?, generation: Int, scroll: LazyGridState, draft: MediaDraft<Uri>, retry: () -> Unit) {
    var entries by remember(folder, generation) { mutableStateOf<List<GalleryAsset>?>(null) }
    var failed by remember(folder, generation) { mutableStateOf(false) }
    LaunchedEffect(gallery, folder, generation) {
        try {
            // Restore enough rows to keep the same photo at the top after a trip into the editor.
            var limit = maxOf(PAGE_SIZE, scroll.firstVisibleItemIndex + 24)
            var cursor: GalleryAsset? = null
            while (true) {
                val page = gallery.page(folder, cursor, limit)
                val loaded = entries.orEmpty() + page
                entries = loaded
                if (page.size < limit) break
                cursor = page.last()
                limit = PAGE_SIZE
                snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.first { it >= loaded.size - 18 }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val media = entries
    when {
        failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MediaNote(stringResource(R.string.gallery_failed))
            TextAction(stringResource(R.string.retry), retry)
        }
        media == null -> CircularProgressIndicator()
        media.isEmpty() -> MediaNote(stringResource(R.string.gallery_empty))
        else -> LazyVerticalGrid(
            GridCells.Adaptive(100.dp), state = scroll, modifier = Modifier.fillMaxSize().testTag("galleryGrid"),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(media, key = { _, asset -> asset.uri }) { index, asset ->
                GalleryTile(asset, index, draft)
            }
        }
    }
}

@Composable
private fun GalleryTile(asset: GalleryAsset, index: Int, draft: MediaDraft<Uri>) {
    val uri = asset.uri
    val order = draft.items.indexOf(uri) + 1
    val replacing = draft.replace != null
    val enabled = !replacing || order == 0 || draft.replace == uri
    val scale by animateFloatAsState(if (order > 0) .9f else 1f, label = "Selected photo")
    var failed by remember(uri) { mutableStateOf(false) }
    Box(
        Modifier.aspectRatio(1f).background(Otm.Haze)
            .clickable(enabled = enabled, role = Role.Button) { draft.review(uri) }.testTag("galleryTile-$index"),
    ) {
        Box(Modifier.fillMaxSize().scale(scale).clip(RoundedCornerShape(if (order > 0) 10.dp else 0.dp))) {
            PhotoThumbnail(uri, draft.edits[uri], stringResource(R.string.media_item, index + 1)) { failed = it }
            if (failed || uri in draft.unavailable) {
                Icon(OtmIcons.Alert, stringResource(R.string.media_bad_item), Modifier.align(Alignment.Center), tint = Otm.Error)
            }
            if (asset.duration != null || asset.gif) {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(5.dp).background(Otm.MediaScrim, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (asset.duration != null) Icon(OtmIcons.Play, null, Modifier.size(13.dp), tint = Color.White)
                    Text(asset.duration?.let(::formatDuration) ?: stringResource(R.string.gallery_gif), color = Color.White, style = OtmType.Time)
                }
            }
            if (!enabled) Box(Modifier.fillMaxSize().background(Color.Black.copy(.55f)))
        }
        if (!replacing) {
            val label = stringResource(R.string.gallery_select, index + 1)
            val state = if (order > 0) stringResource(R.string.gallery_selected, order) else null
            Box(
                Modifier.align(Alignment.TopEnd).size(48.dp)
                    .toggleable(order > 0, role = Role.Checkbox) { draft.toggle(uri) }
                    .semantics {
                        contentDescription = label
                        if (state != null) stateDescription = state
                    }.testTag("gallerySelect-$index").padding(7.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Box(
                    // A dark rim outside the white one: on a pale photo the white ring alone disappears.
                    Modifier.size(27.dp).border(1.dp, Otm.Shade.copy(alpha = .45f), CircleShape).padding(1.dp)
                        .background(if (order > 0) Otm.Slate else Otm.Shade.copy(alpha = .38f), CircleShape)
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (order > 0) Text(order.toString(), color = Otm.OnSlate, style = OtmType.Secondary)
                }
            }
        }
    }
}
