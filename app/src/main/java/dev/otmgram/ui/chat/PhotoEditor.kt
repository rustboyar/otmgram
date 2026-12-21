package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.otmgram.R
import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.InkStroke
import dev.otmgram.core.media.PhotoCrop
import dev.otmgram.core.media.PhotoEdits
import dev.otmgram.core.media.PhotoPoint
import dev.otmgram.core.media.paint
import dev.otmgram.data.FilmPreview
import dev.otmgram.data.FilmPreviews
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import kotlin.math.abs
import kotlin.math.min

internal val PhotoTool.label get() = when (this) {
    PhotoTool.Crop -> R.string.media_crop
    PhotoTool.Draw -> R.string.photo_draw
    PhotoTool.Text -> R.string.photo_add_text
    PhotoTool.Film -> R.string.media_film
}

@Composable
internal fun EditorHeader(session: EditSession, onCancel: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextAction(stringResource(R.string.cancel), onCancel, Modifier.testTag("cancelTool"), color = Otm.NightText)
        Text(stringResource(session.tool.label), style = OtmType.Name, color = Otm.NightText)
        TextAction(stringResource(R.string.photo_apply), onDone, Modifier.testTag("applyTool"))
    }
}

@Composable
internal fun PhotoPanel(
    item: Uri,
    draft: MediaDraft<Uri>,
    editable: Boolean,
    films: FilmPreviews,
    lastFilm: FilmLook.Stock?,
    photoCount: Int,
    captioning: Boolean,
    tight: Boolean,
    landscape: Boolean,
    add: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var failed by remember(item) { mutableStateOf(false) }
    val preview by produceState<FilmPreview?>(null, item, editable) {
        if (!editable) return@produceState
        val loaded = films.load(item)
        failed = loaded == null
        draft.markUnavailable(item, failed)
        value = loaded
        awaitDispose { loaded?.close() }
    }
    val session = draft.session
    val edits = session?.value ?: draft.current
    var compare by remember(session) { mutableStateOf(false) }
    val stock = edits.film.takeUnless { compare }
    var bitmap by remember(item) { mutableStateOf<Bitmap?>(null) }
    // Hold the previous frame until the replacement is developed.
    LaunchedEffect(preview, stock) {
        bitmap = preview?.developed(stock)
    }
    val frame = bitmap
    val controls: @Composable () -> Unit = {
        if (session != null) {
            val ready = preview
            if (ready != null && frame != null) ToolControls(session, frame, ready, lastFilm, photoCount) { compare = false }
        } else {
            if (draft.items.size > 1 && (!tight || landscape)) PhotoRow(draft, add)
            if (editable) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (tool in PhotoTool.entries) {
                        val icon = when (tool) {
                            PhotoTool.Crop -> OtmIcons.Crop
                            PhotoTool.Draw -> OtmIcons.Edit
                            PhotoTool.Text -> OtmIcons.Text
                            PhotoTool.Film -> OtmIcons.Film
                        }
                        MediaTool(icon, stringResource(tool.label), { draft.start(tool) }, Modifier.testTag("tool-${tool.name}"), enabled = frame != null)
                    }
                }
            }
        }
    }
    val image: @Composable (Modifier) -> Unit = { area ->
        Box(area.clipToBounds().background(Color(0xFF111A21)), contentAlignment = Alignment.Center) {
            when {
                failed || item in draft.unavailable -> MediaNote(stringResource(R.string.media_bad_item))
                !editable -> AsyncImage(
                    item, stringResource(R.string.media_selected), Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                    onError = { failed = true },
                )
                frame == null -> CircularProgressIndicator()
                else -> {
                    EditorCanvas(frame, edits, session)
                    if (session?.tool == PhotoTool.Film && edits.film != null) {
                        TextAction(
                            stringResource(if (compare) R.string.media_compare_end else R.string.media_compare),
                            { compare = !compare },
                            Modifier.align(Alignment.BottomEnd).padding(10.dp).background(Otm.Night.copy(alpha = .8f), androidx.compose.foundation.shape.CircleShape).testTag("compareFilm"),
                            color = Otm.NightText,
                        )
                    }
                }
            }
        }
    }
    if (landscape) {
        Row(modifier.fillMaxWidth()) {
            image(Modifier.weight(1f).fillMaxSize())
            if (!captioning) Column(Modifier.width(288.dp).verticalScroll(rememberScrollState())) { controls() }
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            image(Modifier.weight(1f).fillMaxSize())
            AnimatedVisibility(
                visible = !captioning,
                enter = fadeIn(tween(130)) + expandVertically(tween(170)),
                exit = fadeOut(tween(85)) + shrinkVertically(tween(135)),
            ) {
                Column(Modifier.fillMaxWidth()) { controls() }
            }
        }
    }
}

@Composable
private fun EditorCanvas(bitmap: Bitmap, edits: PhotoEdits, session: EditSession?) {
    val cropMode = session?.tool == PhotoTool.Crop
    val viewport = if (cropMode) PhotoCrop() else edits.crop
    val aspect = edits.aspect(bitmap.width, bitmap.height)
    val ratio = aspect * viewport.width / viewport.height
    val description = stringResource(R.string.media_selected)
    Canvas(
        Modifier.padding(if (cropMode) 12.dp else 0.dp).aspectRatio(ratio)
            .testTag("filmPhoto").semantics { contentDescription = description }
            .pointerInput(session, aspect, viewport) {
                if (session == null || session.tool == PhotoTool.Film) return@pointerInput
                val radius = 30.dp.toPx()
                fun point(offset: Offset) = viewport.at((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val first = point(down.position)
                    val initial = session.value
                    val crop = initial.crop
                    val left = first.x < (crop.left + crop.right) / 2
                    val top = first.y < (crop.top + crop.bottom) / 2
                    val corner = abs(first.x - (if (left) crop.left else crop.right)) * size.width < radius &&
                        abs(first.y - (if (top) crop.top else crop.bottom)) * size.height < radius
                    val points = mutableListOf<PhotoPoint>()
                    var checkpoint = true
                    fun update(p: PhotoPoint, tap: Boolean = false) {
                        val next = when (session.tool) {
                            PhotoTool.Crop -> {
                                val rect = when {
                                    corner -> crop.resize(left, top, p, session.ratio?.div(aspect))
                                    tap -> crop.move(p.x - (crop.left + crop.right) / 2, p.y - (crop.top + crop.bottom) / 2)
                                    else -> crop.move(p.x - first.x, p.y - first.y)
                                }
                                initial.copy(crop = rect)
                            }
                            PhotoTool.Draw -> {
                                points += p
                                val line = InkStroke(points.toList(), session.color, session.brush, session.erasing)
                                initial.copy(ink = initial.ink + line)
                            }
                            PhotoTool.Text -> initial.copy(label = initial.label?.copy(position = p))
                            PhotoTool.Film -> initial
                        }
                        if (next != session.value) {
                            session.change(next, checkpoint)
                            checkpoint = false
                        }
                    }
                    down.consume()
                    if (session.tool == PhotoTool.Draw) update(first)
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (checkpoint && (session.tool != PhotoTool.Crop || !corner)) update(first, true)
                            break
                        }
                        if (change.position != change.previousPosition) update(point(change.position))
                        change.consume()
                    } while (true)
                }
            },
    ) {
        drawIntoCanvas { edits.paint(it.nativeCanvas, bitmap, size.width, size.height, viewport) }
        if (cropMode) cropFrame(edits.crop)
    }
}

private fun DrawScope.cropFrame(crop: PhotoCrop) {
    val x = crop.left * size.width
    val y = crop.top * size.height
    val w = crop.width * size.width
    val h = crop.height * size.height
    val shade = Color.Black.copy(.58f)
    drawRect(shade, size = Size(size.width, y))
    drawRect(shade, Offset(0f, y + h), Size(size.width, (size.height - y - h).coerceAtLeast(0f)))
    drawRect(shade, Offset(0f, y), Size(x, h))
    drawRect(shade, Offset(x + w, y), Size((size.width - x - w).coerceAtLeast(0f), h))
    drawRect(Color.White, Offset(x, y), Size(w, h), style = Stroke(1.dp.toPx()))
    for (i in 1..2) {
        val grid = Color.White.copy(.65f)
        drawLine(grid, Offset(x + w * i / 3, y), Offset(x + w * i / 3, y + h))
        drawLine(grid, Offset(x, y + h * i / 3), Offset(x + w, y + h * i / 3))
    }
    val length = min(20.dp.toPx(), min(w, h) / 3)
    for (dx in listOf(0f, w)) {
        for (dy in listOf(0f, h)) {
            val origin = Offset(x + dx, y + dy)
            drawLine(Color.White, origin, origin + Offset(if (dx == 0f) length else -length, 0f), 4.dp.toPx())
            drawLine(Color.White, origin, origin + Offset(0f, if (dy == 0f) length else -length), 4.dp.toPx())
        }
    }
}
