package dev.otmgram.core.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import kotlin.math.min
import kotlin.math.roundToInt

/** Preview and export share the same transform, including the uncropped view in the crop tool. */
fun PhotoEdits.paint(canvas: Canvas, bitmap: Bitmap, width: Float, height: Float, window: PhotoCrop = crop) {
    val w = width / window.width
    val h = height / window.height
    val unit = min(w, h)
    canvas.withSave {
        clipRect(0f, 0f, width, height)
        translate(-window.left * w, -window.top * h)
        withSave {
            translate(w / 2, h / 2)
            rotate(90f * turns)
            val a = (if (turns % 2 == 0) w else h) / 2
            val b = (if (turns % 2 == 0) h else w) / 2
            drawBitmap(bitmap, null, RectF(-a, -b, a, b), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        if (ink.isNotEmpty()) {
            // CLEAR only touches the annotation layer.
            val layer = if (ink.any { it.eraser }) saveLayer(null, null) else null
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                style = Paint.Style.STROKE
            }
            ink.forEach { stroke ->
                val first = stroke.points.first()
                pen.strokeWidth = unit * stroke.width
                pen.color = stroke.color
                pen.xfermode = if (stroke.eraser) PorterDuffXfermode(PorterDuff.Mode.CLEAR) else null
                if (stroke.points.size == 1) {
                    drawPoint(first.x * w, first.y * h, pen)
                } else {
                    val path = Path()
                    path.moveTo(first.x * w, first.y * h)
                    for (i in 1 until stroke.points.size) {
                        val point = stroke.points[i]
                        path.lineTo(point.x * w, point.y * h)
                    }
                    drawPath(path, pen)
                }
            }
            if (layer != null) restoreToCount(layer)
        }
        label?.takeIf { it.text.isNotBlank() }?.let {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = when (it.style) {
                    LabelStyle.Serif -> Typeface.SERIF
                    LabelStyle.Bold -> Typeface.DEFAULT_BOLD
                    else -> Typeface.DEFAULT
                }
                textSize = unit * it.size
                color = it.color
            }
            val labelWidth = w * crop.width
            val labelHeight = h * crop.height
            val paddedWidth = p.measureText(it.text) + p.textSize * .4f
            p.textSize *= minOf(1f, labelWidth * .96f / paddedWidth.coerceAtLeast(1f), labelHeight * .55f / p.textSize)
            val half = min(labelWidth * .49f, p.measureText(it.text) / 2 + p.textSize * .2f)
            val dy = p.textSize * .7f
            val x = (it.position.x * w).coerceIn(crop.left * w + half, crop.right * w - half)
            val y = (it.position.y * h).coerceIn(crop.top * h + dy, crop.bottom * h - dy)
            if (it.style == LabelStyle.Box) {
                val bg = if (Color.luminance(it.color) > .4f) Color.BLACK else Color.WHITE
                drawRoundRect(x - half, y - dy, x + half, y + dy, dy * .22f, dy * .22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            } else p.setShadowLayer(p.textSize * .08f, 0f, p.textSize * .04f, Color.BLACK)
            drawText(it.text, x, y - (p.ascent() + p.descent()) / 2, p)
        }
    }
}

fun PhotoEdits.render(bitmap: Bitmap, maxSide: Int): Bitmap {
    val w = (if (turns % 2 == 0) bitmap.width else bitmap.height) * crop.width
    val h = (if (turns % 2 == 0) bitmap.height else bitmap.width) * crop.height
    val scale = min(1f, maxSide / maxOf(w, h))
    val result = createBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
    paint(Canvas(result), bitmap, result.width.toFloat(), result.height.toFloat())
    return result
}
