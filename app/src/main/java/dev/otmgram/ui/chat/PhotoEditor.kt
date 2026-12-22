package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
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
internal fun EditorHeader(onCancel: () -> Unit, onDone: () -> Unit) {
    PreviewTopBar(onCancel, "cancelTool", stringResource(R.string.cancel)) {
        Spacer(Modifier.weight(1f))
        TextAction(stringResource(R.string.media_apply), onDone, Modifier.testTag("applyTool"))
    }
}

@Composable
internal fun PhotoPanel(
    item: Uri,
    draft: MediaDraft<Uri>,
    editable: Boolean,
    videos: Set<Uri>,
    films: FilmPreviews,
    lastFilm: FilmLook.Stock?,
    photoCount: Int,
    keyboardVisible: Boolean,
    tight: Boolean,
    landscape: Boolean,
    add: () -> Unit,
    caption: (@Composable () -> Unit)?,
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
    val captioning = keyboardVisible && session == null
    val selecting = draft.peek != null && draft.items.isNotEmpty()
    val strip = !selecting && draft.items.size > 1 && (!tight || landscape)
    val controls: @Composable (Modifier) -> Unit = { area ->
        Crossfade(targetState = session, modifier = area, animationSpec = tween(130), label = "Photo tools") { editing ->
            if (editing != null) {
                val ready = preview
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (ready != null && frame != null) ToolControls(editing, frame, ready, lastFilm, photoCount) { compare = false }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                    if (!captioning && !selecting && (strip || editable)) {
                        Column(
                            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (strip) PhotoRow(draft, videos, add)
                            if (editable) PhotoToolRow(draft, frame != null)
                        }
                    }
                    caption?.invoke()
                }
            }
        }
    }
    val image: @Composable (Modifier) -> Unit = { area ->
        Box(area.clipToBounds().background(Otm.Paper), contentAlignment = Alignment.Center) {
            when {
                failed || item in draft.unavailable -> MediaNote(stringResource(if (draft.peek != null) R.string.media_cant_preview else R.string.media_bad_item))
                item in videos -> LocalVideoPreview(item, paused = keyboardVisible || draft.preparingItem != null || draft.failure != null)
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
                            Modifier.align(Alignment.BottomEnd).padding(10.dp).background(Otm.Night.copy(alpha = .8f), CircleShape).testTag("compareFilm"),
                            color = Otm.NightText,
                        )
                    }
                }
            }
            if (draft.peek == null && !keyboardVisible && session == null && draft.removed != null) {
                RemovalNotice(draft, Modifier.align(Alignment.TopCenter).padding(10.dp).background(Otm.Night.copy(alpha = .95f), CircleShape))
            }
        }
    }
    if (landscape) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            image(Modifier.weight(1f).fillMaxSize())
            if (caption != null) controls(Modifier.width(288.dp).fillMaxHeight())
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            image(Modifier.weight(1f).fillMaxSize())
            if (caption != null) {
                // Keep one height for the review controls and every edit tool. Only the keyboard
                // changes the space available to the photo. The extra row is for album thumbnails.
                val extra = with(LocalDensity.current) { (OtmType.Secondary.lineHeight.toDp() - 18.dp).coerceAtLeast(0.dp) }
                val panelHeight = when {
                    selecting -> 72.dp
                    strip -> 194.dp + extra * 2
                    editable -> 156.dp + extra
                    else -> 64.dp
                }
                val area = Modifier.fillMaxWidth().animateContentSize(tween(160))
                controls(if (captioning) area else area.height(panelHeight))
            }
        }
    }
}

@Composable
private fun PhotoToolRow(draft: MediaDraft<Uri>, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (tool in PhotoTool.entries) {
            val icon = when (tool) {
                PhotoTool.Crop -> OtmIcons.Crop
                PhotoTool.Draw -> OtmIcons.Edit
                PhotoTool.Text -> OtmIcons.Text
                PhotoTool.Film -> OtmIcons.Film
            }
            MediaTool(icon, stringResource(tool.label), { draft.start(tool) }, Modifier.testTag("tool-${tool.name}"), enabled = enabled)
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
    val grip = with(LocalDensity.current) { 30.dp.toPx() }

    // Reserve only the two bands containing the crop handles. Back still works elsewhere.
    fun Modifier.protectHandles(y: Float) = systemGestureExclusion { coordinates ->
        val w = coordinates.size.width.toFloat()
        val h = coordinates.size.height.toFloat()
        Rect(
            (edits.crop.left * w - grip).coerceAtLeast(0f), (y * h - grip).coerceAtLeast(0f),
            (edits.crop.right * w + grip).coerceAtMost(w), (y * h + grip).coerceAtMost(h),
        )
    }
    Canvas(
        Modifier.aspectRatio(ratio)
            .then(if (cropMode) Modifier.protectHandles(edits.crop.top).protectHandles(edits.crop.bottom) else Modifier)
            .testTag("filmPhoto").semantics { contentDescription = description }
            .pointerInput(session, aspect, viewport) {
                if (session == null || session.tool == PhotoTool.Film) return@pointerInput
                val radius = grip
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
                    var changed = false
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
                            session.changeContinuously(next)
                            changed = true
                        }
                    }
                    down.consume()
                    session.finishChange()
                    try {
                        if (session.tool == PhotoTool.Draw) update(first)
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) {
                                if (!changed && (session.tool != PhotoTool.Crop || !corner)) update(first, true)
                                session.finishChange()
                                break
                            }
                            if (change.position != change.previousPosition) update(point(change.position))
                            change.consume()
                        } while (true)
                    } finally {
                        session.cancelChange()
                    }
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
    // Keep the grips inside the image, including on an uncropped, edge-to-edge photo.
    val length = min(20.dp.toPx(), min(w, h) / 3)
    val weight = min(3.dp.toPx(), length / 2)
    for (right in listOf(false, true)) {
        for (bottom in listOf(false, true)) {
            fun grip(color: Color, thickness: Float) {
                val left = if (right) x + w - thickness else x
                val top = if (bottom) y + h - thickness else y
                drawRect(color, Offset(if (right) x + w - length else x, top), Size(length, thickness))
                drawRect(color, Offset(left, if (bottom) y + h - length else y), Size(thickness, length))
            }
            grip(shade, weight * 1.4f)
            grip(Color.White, weight)
        }
    }
}
