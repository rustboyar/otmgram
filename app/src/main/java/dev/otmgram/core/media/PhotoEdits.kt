package dev.otmgram.core.media

import kotlin.math.min

/** Positions are fractions of the upright, rotated image, before cropping. */
data class PhotoPoint(val x: Float, val y: Float) {
    fun rotated() = PhotoPoint(1f - y, x)
}

data class PhotoCrop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width get() = right - left
    val height get() = bottom - top

    fun at(x: Float, y: Float) = PhotoPoint(left + x * width, top + y * height)
    fun rotated() = PhotoCrop(1f - bottom, left, 1f - top, right)

    fun move(dx: Float, dy: Float): PhotoCrop {
        val x = dx.coerceIn(-left, 1f - right)
        val y = dy.coerceIn(-top, 1f - bottom)
        return PhotoCrop(left + x, top + y, right + x, bottom + y)
    }

    /** Resize around the opposite corner. Ratio is in normalized image coordinates. */
    fun resize(start: Boolean, upper: Boolean, point: PhotoPoint, ratio: Float?): PhotoCrop {
        val x = if (start) right else left
        val y = if (upper) bottom else top
        val maxW = if (start) x else 1f - x
        val maxH = if (upper) y else 1f - y
        var w = (if (start) x - point.x else point.x - x).coerceIn(min(.08f, maxW), maxW)
        var h = (if (upper) y - point.y else point.y - y).coerceIn(min(.08f, maxH), maxH)
        if (ratio != null) {
            w = min((w + h * ratio) / 2f, min(maxW, maxH * ratio))
            h = w / ratio
        }
        return PhotoCrop(if (start) x - w else x, if (upper) y - h else y, if (start) x else x + w, if (upper) y else y + h)
    }

    companion object {
        fun centered(ratio: Float): PhotoCrop {
            val x = (1f - min(1f, ratio)) / 2
            val y = (1f - min(1f, 1f / ratio)) / 2
            return PhotoCrop(x, y, 1f - x, 1f - y)
        }
    }
}

data class InkStroke(val points: List<PhotoPoint>, val color: Int, val width: Float, val eraser: Boolean)
enum class LabelStyle { Simple, Serif, Bold, Box }
data class PhotoLabel(
    val text: String,
    val position: PhotoPoint,
    val color: Int = -1,
    val size: Float = .08f,
    val style: LabelStyle = LabelStyle.Simple,
)

data class PhotoEdits(
    val turns: Int = 0,
    val crop: PhotoCrop = PhotoCrop(),
    val ink: List<InkStroke> = emptyList(),
    val label: PhotoLabel? = null,
    val film: FilmLook.Stock? = null,
) {
    fun rotate() = copy(
        turns = (turns + 1) % 4,
        crop = crop.rotated(),
        ink = ink.map { line -> line.copy(points = line.points.map(PhotoPoint::rotated)) },
        label = label?.copy(position = label.position.rotated()),
    )

    fun aspect(width: Int, height: Int): Float =
        if (turns % 2 == 0) width.toFloat() / height else height.toFloat() / width

    fun resetCrop(): PhotoEdits {
        var current = this
        while (current.turns != 0) current = current.rotate()
        return current.copy(crop = PhotoCrop())
    }

    companion object {
        val None = PhotoEdits()
    }
}
