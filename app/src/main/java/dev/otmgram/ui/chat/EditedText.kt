package dev.otmgram.ui.chat

import org.drinkless.tdlib.TdApi

/**
 * [edited], typed over [original] in a plain text field, with the formatting [original] had
 * where its text is unchanged: bold, links and mentions before the change stay, those after
 * it move along, one typed into grows or shrinks with what's typed, and one whose text was
 * replaced goes. A link keeps its destination while some of its text remains; a mention or
 * custom emoji goes as soon as any of its own text is removed, since what's left no longer
 * names it. Entities [edited] has itself (people mentioned by name while editing) are
 * kept. Addresses, hashtags and the like aren't carried: Telegram finds those again.
 */
internal fun carryFormatting(original: TdApi.FormattedText, edited: TdApi.FormattedText): TdApi.FormattedText {
    val old = original.text
    val new = edited.text
    var prefix = old.commonPrefixWith(new).length
    // Offsets count UTF-16 units: never cut an emoji in half.
    if (prefix > 0 && old[prefix - 1].isHighSurrogate()) prefix--
    val wholeSuffix = old.commonSuffixWith(new).length
    var suffix = wholeSuffix.coerceAtMost(minOf(old.length, new.length) - prefix)
    // Typing "l" before "link" reads the same as typing it after the first "l": the change
    // could sit up to this far to the left, and formatting that starts there is given that reading.
    val slack = (wholeSuffix - suffix).coerceAtMost(prefix)
    if (suffix > 0 && old[old.length - suffix].isLowSurrogate()) suffix--
    val oldEnd = old.length - suffix
    val newEnd = new.length - suffix
    val delta = newEnd - oldEnd
    val carried = original.entities.orEmpty().mapNotNull { entity ->
        if (!entity.type.isManual()) return@mapNotNull null
        val start = entity.offset
        val end = entity.offset + entity.length
        val named = entity.type is TdApi.TextEntityTypeCustomEmoji || entity.type is TdApi.TextEntityTypeMentionName
        val (from, to) = when {
            end <= prefix -> start to end
            start >= oldEnd - slack -> start + delta to end + delta
            // Replaced text must not point at the previous contact, link or custom emoji.
            start >= prefix && end <= oldEnd -> return@mapNotNull null
            named && oldEnd > prefix -> return@mapNotNull null
            entity.type is TdApi.TextEntityTypeCustomEmoji -> return@mapNotNull null
            start <= prefix && end >= oldEnd -> start to end + delta
            start < prefix -> start to prefix
            end > oldEnd -> newEnd to end + delta
            else -> return@mapNotNull null
        }
        if (to > from) TdApi.TextEntity(from, to - from, entity.type) else null
    }
    // A freshly picked mention takes precedence even if the two names are identical.
    val typed = edited.entities.orEmpty()
    val kept = carried.filterNot { previous ->
        (previous.type is TdApi.TextEntityTypeMentionName || previous.type is TdApi.TextEntityTypeTextUrl) && typed.any {
            it.type is TdApi.TextEntityTypeMentionName && it.offset < previous.offset + previous.length && previous.offset < it.offset + it.length
        }
    }
    return TdApi.FormattedText(new, (kept + typed).sortedBy { it.offset }.toTypedArray())
}

/** The entities a client may set itself; the rest Telegram works out from the text. */
private fun TdApi.TextEntityType.isManual() = when (this) {
    is TdApi.TextEntityTypeBold, is TdApi.TextEntityTypeItalic, is TdApi.TextEntityTypeUnderline,
    is TdApi.TextEntityTypeStrikethrough, is TdApi.TextEntityTypeSpoiler, is TdApi.TextEntityTypeCode,
    is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode, is TdApi.TextEntityTypeBlockQuote,
    is TdApi.TextEntityTypeExpandableBlockQuote, is TdApi.TextEntityTypeTextUrl, is TdApi.TextEntityTypeMentionName,
    is TdApi.TextEntityTypeCustomEmoji,
    -> true
    else -> false
}
