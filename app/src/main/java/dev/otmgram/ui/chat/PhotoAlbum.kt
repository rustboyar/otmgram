package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Scale
import coil3.size.Size
import coil3.transform.Transformation
import dev.otmgram.R
import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.PhotoEdits
import dev.otmgram.core.media.render
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItems

@Composable
internal fun PhotoRow(draft: MediaDraft<Uri>, videos: Set<Uri>, add: () -> Unit) {
    val scroll = rememberLazyListState()
    LaunchedEffect(draft.index) {
        if (draft.index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == draft.index }) scroll.scrollToItem(draft.index)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            state = scroll, modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            itemsIndexed(draft.items, key = { _, uri -> uri }) { i, item ->
                MediaTile(draft, item, i, false, item in videos, Modifier.size(53.dp))
            }
        }
        if (draft.items.size < MAX_PICKED_MEDIA) {
            IconBtn(OtmIcons.Add, stringResource(R.string.media_add), add, Modifier.border(1.dp, Otm.Outline, RoundedCornerShape(10.dp)), size = 48.dp, tag = "addMedia")
        }
    }
}

@Composable
private fun MediaTile(draft: MediaDraft<Uri>, item: Uri, index: Int, numbered: Boolean, video: Boolean, modifier: Modifier = Modifier) {
    val selected = draft.active == item
    var failed by remember(item) { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (numbered) 6.dp else 11.dp)
    Box(
        modifier.then(if (selected) Modifier.border(2.dp, Otm.Slate, shape).padding(3.dp) else Modifier)
            .clip(shape).background(Otm.Haze).selectable(selected, role = Role.Tab) { draft.show(item) }.testTag("mediaItem-$index"),
    ) {
        PhotoThumbnail(item, draft.edits[item], stringResource(R.string.media_item, index + 1)) { failed = it }
        if (failed || item in draft.unavailable) Icon(OtmIcons.Alert, stringResource(R.string.media_bad_item), Modifier.align(Alignment.Center), tint = Otm.Error)
        if (numbered) {
            Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(26.dp).background(Otm.Slate, CircleShape).border(1.dp, Otm.OnSlate, CircleShape), contentAlignment = Alignment.Center) {
                Text((index + 1).toString(), style = OtmType.Secondary, color = Otm.OnSlate)
            }
        }
        if (video) {
            Icon(
                OtmIcons.Play, stringResource(R.string.media_video_badge),
                Modifier.align(Alignment.BottomStart).padding(3.dp).size(if (numbered) 24.dp else 18.dp)
                    .background(Color.Black.copy(.7f), CircleShape).padding(3.dp),
                tint = Color.White,
            )
        }
        if (item in draft.edits) {
            Icon(OtmIcons.Edit, stringResource(R.string.photo_edit), Modifier.align(Alignment.BottomStart).padding(3.dp).size(18.dp).background(Color.Black.copy(.62f), CircleShape).padding(3.dp), tint = Color.White)
        }
    }
}

@Composable
internal fun PhotoThumbnail(item: Uri, edits: PhotoEdits?, description: String, onFailure: (Boolean) -> Unit) {
    val context = LocalContext.current
    val model = remember(item, edits) {
        if (edits == null) item else ImageRequest.Builder(context).data(item)
            .size(480).scale(Scale.FIT).transformations(EditedThumbnail(edits)).build()
    }
    AsyncImage(
        model, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        onError = { onFailure(true) }, onSuccess = { onFailure(false) },
    )
}

/** Coil runs transformations off the UI thread and caches each revision separately. */
private class EditedThumbnail(private val edits: PhotoEdits) : Transformation() {
    override val cacheKey = "edited-${edits.hashCode()}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val stock = edits.film ?: return edits.render(input, 480)
        val photo = input.copy(Bitmap.Config.ARGB_8888, true)
        return try {
            FilmLook.mask(photo).use { FilmLook.develop(it, photo, stock) }
            edits.render(photo, 480)
        } finally {
            photo.recycle()
        }
    }
}

@Composable
internal fun AlbumPanel(draft: MediaDraft<Uri>, videos: Set<Uri>, add: () -> Unit, landscape: Boolean, modifier: Modifier = Modifier) {
    if (landscape) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AlbumGrid(draft, videos, 4, Modifier.weight(1f))
            AlbumControls(draft, add, Modifier.width(288.dp).verticalScroll(rememberScrollState()))
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            AlbumGrid(draft, videos, if (draft.items.size > 4) 3 else 2, Modifier.weight(1f))
            AlbumControls(draft, add, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AlbumGrid(draft: MediaDraft<Uri>, videos: Set<Uri>, columns: Int, modifier: Modifier = Modifier) {
    val grid = rememberLazyGridState()
    LaunchedEffect(draft.index) {
        if (draft.index >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == draft.index }) grid.scrollToItem(draft.index)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns), state = grid,
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        gridItems(draft.items, key = { _, uri -> uri }) { index, uri ->
            MediaTile(draft, uri, index, true, uri in videos, Modifier.animateItem().aspectRatio(1f))
        }
    }
}

@Composable
private fun AlbumControls(draft: MediaDraft<Uri>, add: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        draft.active?.let { active ->
            MediaNote(stringResource(R.string.media_position, draft.index + 1, draft.items.size))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MediaTool(OtmIcons.Earlier, stringResource(R.string.media_earlier), { draft.move(-1) }, Modifier.testTag("moveEarlier"), enabled = draft.index > 0)
                MediaTool(OtmIcons.Later, stringResource(R.string.media_later), { draft.move(1) }, Modifier.testTag("moveLater"), enabled = draft.index < draft.items.lastIndex)
                MediaTool(OtmIcons.Eye, stringResource(R.string.media_view), {
                    draft.returnToAlbum = true
                    draft.page = MediaPage.Preview
                }, Modifier.testTag("reviewItem"))
                MediaTool(OtmIcons.Trash, stringResource(R.string.media_remove), { draft.remove(active) }, Modifier.testTag("removeItem"))
            }
        }
        if (draft.items.size < MAX_PICKED_MEDIA) TextAction(stringResource(R.string.media_add), add, Modifier.testTag("addMedia"))
    }
}
