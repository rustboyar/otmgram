package dev.otmgram.data

import dev.otmgram.R
import dev.otmgram.core.Strings
import org.drinkless.tdlib.TdApi

/** Turn Telegram's block tree into the text and UTF-16 ranges the chat already renders. */
internal fun TdApi.RichMessage.formatted(strings: Strings): TdApi.FormattedText? =
    RichMessageText(strings).render(this)

/** Previews have no spans to conceal spoilers. */
internal fun TdApi.FormattedText.richPreview(): String {
    val hidden = entities.filter { it.type is TdApi.TextEntityTypeSpoiler }
    val shown = if (hidden.isEmpty()) text else StringBuilder(text).apply {
        for (entity in hidden) {
            for (i in entity.offset until entity.offset + entity.length) set(i, '•')
        }
    }.toString()
    return shown.replace('\n', ' ').trim()
}

private class RichMessageText(private val strings: Strings) {
    private val out = StringBuilder()
    private val entities = mutableListOf<TdApi.TextEntity>()

    fun render(message: TdApi.RichMessage): TdApi.FormattedText? {
        blocks(message.blocks)
        if (out.isBlank()) return null
        if (!message.isFull) out.append('…')
        return TdApi.FormattedText(out.toString(), entities.toTypedArray())
    }

    private fun blocks(blocks: Array<TdApi.PageBlock>) {
        blocks.forEach { block -> line { block(block) } }
    }

    /** Skip empty blocks without leaving blank lines or shifting any earlier ranges. */
    private inline fun line(write: () -> Unit) {
        val before = out.length
        if (before > 0 && out.last() != '\n') out.append('\n')
        val start = out.length
        write()
        if (out.length == start) out.setLength(before)
    }

    private fun block(block: TdApi.PageBlock) {
        when (block) {
            is TdApi.PageBlockParagraph -> text(block.text)
            is TdApi.PageBlockTitle -> text(block.title, TdApi.TextEntityTypeBold())
            is TdApi.PageBlockSubtitle -> text(block.subtitle)
            is TdApi.PageBlockHeader -> text(block.header, TdApi.TextEntityTypeBold())
            is TdApi.PageBlockSubheader -> text(block.subheader, TdApi.TextEntityTypeBold())
            is TdApi.PageBlockSectionHeading -> text(block.text, TdApi.TextEntityTypeBold())
            is TdApi.PageBlockKicker -> text(block.kicker)
            is TdApi.PageBlockAuthorDate -> text(block.author)
            is TdApi.PageBlockFooter -> text(block.footer)
            is TdApi.PageBlockThinking -> text(block.text)
            is TdApi.PageBlockPreformatted -> text(block.text, TdApi.TextEntityTypePre())
            is TdApi.PageBlockMathematicalExpression -> out.append(block.expression)
            is TdApi.PageBlockDivider -> out.append("───")
            is TdApi.PageBlockList -> block.items.forEach { item ->
                line {
                    val label = when {
                        item.hasCheckbox -> if (item.isChecked) "☑" else "☐"
                        item.label.isNotBlank() -> item.label
                        item.value > 0 -> "${item.value}."
                        else -> "•"
                    }
                    out.append(label).append(' ')
                    item.blocks.forEachIndexed { index, child -> if (index == 0) block(child) else line { block(child) } }
                }
            }
            is TdApi.PageBlockBlockQuote -> {
                blocks(block.blocks)
                line { text(block.credit) }
            }
            is TdApi.PageBlockExpandableBlockQuote -> caption(block.text, block.credit)
            is TdApi.PageBlockPullQuote -> caption(block.text, block.credit)
            is TdApi.PageBlockDetails -> {
                text(block.header, TdApi.TextEntityTypeBold())
                blocks(block.blocks)
            }
            is TdApi.PageBlockTable -> {
                text(block.caption)
                block.cells.forEach { row ->
                    line {
                        row.forEachIndexed { index, cell ->
                            if (index > 0) out.append(" | ")
                            text(cell.text)
                        }
                    }
                }
            }
            is TdApi.PageBlockPhoto -> media(R.string.summary_photo, block.caption)
            is TdApi.PageBlockVideo -> media(R.string.summary_video, block.caption)
            is TdApi.PageBlockAnimation -> media(R.string.summary_gif, block.caption)
            is TdApi.PageBlockAudio -> media(R.string.summary_audio, block.caption)
            is TdApi.PageBlockVoiceNote -> media(R.string.summary_voice, block.caption)
            is TdApi.PageBlockDocument -> media(R.string.summary_file, block.caption)
            is TdApi.PageBlockMap -> media(R.string.summary_location, block.caption)
            is TdApi.PageBlockCollage -> gallery(block.blocks, block.caption)
            is TdApi.PageBlockSlideshow -> gallery(block.blocks, block.caption)
        }
    }

    private fun media(label: Int, caption: TdApi.PageBlockCaption?) {
        out.append(strings.get(label))
        line { caption(caption?.text, caption?.credit) }
    }

    private fun gallery(items: Array<TdApi.PageBlock>, caption: TdApi.PageBlockCaption?) {
        blocks(items)
        line { caption(caption?.text, caption?.credit) }
    }

    private fun caption(body: TdApi.RichText?, credit: TdApi.RichText?) {
        text(body)
        line { text(credit) }
    }

    private fun text(node: TdApi.RichText?, style: TdApi.TextEntityType? = null) {
        val start = out.length
        when (node) {
            is TdApi.RichTextPlain -> out.append(node.text)
            is TdApi.RichTexts -> node.texts.forEach { text(it) }
            is TdApi.RichTextBold -> text(node.text, TdApi.TextEntityTypeBold())
            is TdApi.RichTextItalic -> text(node.text, TdApi.TextEntityTypeItalic())
            is TdApi.RichTextStrikethrough -> text(node.text, TdApi.TextEntityTypeStrikethrough())
            is TdApi.RichTextSpoiler -> text(node.text, TdApi.TextEntityTypeSpoiler())
            is TdApi.RichTextFixed -> text(node.text, TdApi.TextEntityTypeCode())
            is TdApi.RichTextUrl -> text(node.text, TdApi.TextEntityTypeTextUrl(node.url))
            is TdApi.RichTextEmailAddress -> text(node.text, TdApi.TextEntityTypeTextUrl("mailto:${node.emailAddress}"))
            is TdApi.RichTextPhoneNumber -> text(node.text, TdApi.TextEntityTypeTextUrl("tel:${node.phoneNumber}"))
            is TdApi.RichTextCustomEmoji -> text(TdApi.RichTextPlain(node.alternativeText), TdApi.TextEntityTypeCustomEmoji(node.customEmojiId))
            is TdApi.RichTextMathematicalExpression -> out.append(node.expression)
            is TdApi.RichTextUnderline -> text(node.text)
            is TdApi.RichTextMarked -> text(node.text)
            is TdApi.RichTextSubscript -> text(node.text)
            is TdApi.RichTextSuperscript -> text(node.text)
            is TdApi.RichTextDateTime -> text(node.text)
            is TdApi.RichTextMention -> text(node.text)
            is TdApi.RichTextMentionName -> text(node.text)
            is TdApi.RichTextHashtag -> text(node.text)
            is TdApi.RichTextCashtag -> text(node.text)
            is TdApi.RichTextBotCommand -> text(node.text)
            is TdApi.RichTextBankCardNumber -> text(node.text)
            is TdApi.RichTextTonAddress -> text(node.text)
            is TdApi.RichTextDiff -> text(node.text)
            is TdApi.RichTextReference -> text(node.text)
            is TdApi.RichTextReferenceLink -> text(node.text)
            is TdApi.RichTextAnchorLink -> text(node.text)
            is TdApi.RichTextButton -> text(node.button.text)
        }
        if (style != null && out.length > start) entities += TdApi.TextEntity(start, out.length - start, style)
    }
}
