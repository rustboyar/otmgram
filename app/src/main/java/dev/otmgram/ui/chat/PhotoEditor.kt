package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.otmgram.R
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.ui.theme.FullScreenDialog
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.paper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Decode with orientation applied. Changes always produce a private copy for this send. */
@Composable
internal fun PhotoEditor(uri: Uri, cancel: () -> Unit, done: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var drawing by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var reset by remember { mutableIntStateOf(0) }
    LaunchedEffect(uri, reset) {
        try {
            image = withContext(Dispatchers.IO) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = true
                    val scale = 2560f / maxOf(info.size.width, info.size.height)
                    if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    FullScreenDialog(cancel) {
        Column(Modifier.fillMaxSize().paper().safeDrawingPadding().padding(12.dp)) {
            val photo = image
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBtn(OtmIcons.Close, stringResource(R.string.close), cancel)
                Text(stringResource(R.string.photo_edit), color = Otm.Ink, modifier = Modifier.weight(1f))
                TextButton(enabled = photo != null && !saving, onClick = {
                    if (photo == null) return@TextButton
                    saving = true
                    scope.launch {
                        try {
                            val edited = withContext(Dispatchers.IO) {
                                val file = OutgoingFiles(context).newFile("jpg")
                                file.outputStream().use { check(photo.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                                FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                            }
                            done(edited)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                            saving = false
                        }
                    }
                }) { Text(stringResource(R.string.photo_apply)) }
            }
            if (failed) Text(stringResource(R.string.photo_failed), color = Otm.Error)
            if (photo != null) {
                val paint = remember(photo) {
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE
                        strokeWidth = maxOf(2f, photo.width / 120f)
                        strokeCap = Paint.Cap.ROUND
                        textSize = photo.width / 13f
                        textAlign = Paint.Align.CENTER
                        setShadowLayer(strokeWidth, 0f, 0f, android.graphics.Color.BLACK)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        remember(photo, revision) { photo.asImageBitmap() }, null,
                        Modifier.aspectRatio(photo.width.toFloat() / photo.height).pointerInput(photo, drawing, saving) {
                            if (!drawing || saving) return@pointerInput
                            fun Offset.scaled() = Offset(x * photo.width / size.width, y * photo.height / size.height)
                            val canvas = Canvas(photo)
                            detectDragGestures { event, _ ->
                                val a = event.previousPosition.scaled()
                                val b = event.position.scaled()
                                canvas.drawLine(a.x, a.y, b.x, b.y, paint)
                                revision++
                                event.consume()
                            }
                        },
                    )
                }
                if (!saving) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { image = Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, Matrix().apply { postRotate(90f) }, true) }) { Text(stringResource(R.string.photo_turn)) }
                        TextButton(onClick = {
                            val side = minOf(photo.width, photo.height)
                            image = Bitmap.createBitmap(photo, (photo.width - side) / 2, (photo.height - side) / 2, side, side)
                        }) { Text(stringResource(R.string.photo_crop)) }
                        TextButton(onClick = { drawing = !drawing }) { Text((if (drawing) "✓ " else "") + stringResource(R.string.photo_draw)) }
                        TextButton(onClick = { reset++ }) { Text(stringResource(R.string.photo_undo)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(label, { label = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.photo_add_text)) })
                        IconBtn(OtmIcons.Check, stringResource(R.string.photo_add_text), {
                            if (label.isNotBlank()) {
                                paint.textSize = photo.width / 13f
                                paint.textSize *= minOf(1f, photo.width * 0.9f / paint.measureText(label), photo.height * 0.18f / paint.textSize)
                                Canvas(photo).drawText(label, photo.width / 2f, photo.height * 0.9f, paint)
                                label = ""
                                revision++
                            }
                        })
                    }
                }
            }
        }
    }
}
