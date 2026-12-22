package dev.otmgram.data

import org.drinkless.tdlib.TdApi

/** Mask UTF-16 code units so the remaining entity and quote offsets stay valid. */
internal fun String.maskRanges(ranges: List<IntRange>): String {
    if (ranges.isEmpty()) return this
    return StringBuilder(this).apply {
        for (range in ranges) {
            for (i in range.first.coerceAtLeast(0)..minOf(range.last, lastIndex)) set(i, '•')
        }
    }.toString()
}

private fun TdApi.FormattedText.spoilerRanges(): List<IntRange> = entities.orEmpty().mapNotNull {
    if (it.type !is TdApi.TextEntityTypeSpoiler || it.length <= 0) return@mapNotNull null
    val end = minOf(it.offset.toLong() + it.length, text.length.toLong()).toInt()
    it.offset.coerceAtLeast(0) until end
}

internal fun TdApi.FormattedText.maskedText(): String = text.maskRanges(spoilerRanges())

/** Some quotes omit the original entities. Keep both sets of spoiler ranges when possible. */
internal fun TdApi.TextQuote.preview(original: TdApi.FormattedText?): String? {
    val quote = text ?: return null
    val masked = quote.maskedText()
    val hidden = original?.spoilerRanges()?.takeIf { it.isNotEmpty() } ?: return masked
    val start = if (original.text.startsWith(quote.text, position)) position else original.text.indexOf(quote.text)
    if (start < 0) return masked
    return masked.maskRanges(hidden.map { (it.first - start)..(it.last - start) })
}
