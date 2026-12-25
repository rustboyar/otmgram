package dev.otmgram.ui.chat

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.data.maskedText
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import org.drinkless.tdlib.TdApi

/** [text] has spoilers masked; [plain] is what it says once the reader asks. [pending]: a vote on its way. */
data class Choice(
    val id: Int,
    val text: String,
    val checked: Boolean,
    val percent: Int? = null,
    val correct: Boolean = false,
    val plain: String = text,
    val pending: Boolean = false,
)

data class Choices(
    val rows: List<Choice>,
    val enabled: Boolean,
    val tasks: Boolean = false,
    val multiple: Boolean = false,
    val quiz: Boolean = false,
    val anonymous: Boolean = true,
    val closed: Boolean = false,
    val total: Int = 0,
    val explanation: String? = null,
    val description: String? = null,
    @StringRes val restriction: Int? = null,
    val plainExplanation: String? = explanation,
    val plainDescription: String? = description,
) {
    val hasHidden: Boolean get() = plainExplanation != explanation || plainDescription != description || rows.any { it.plain != it.text }
}

internal fun TdApi.MessageContent.choices(isPremium: Boolean = false): Choices? = when (this) {
    is TdApi.MessagePoll -> poll?.let { p ->
        val quiz = p.type as? TdApi.PollTypeQuiz
        val order = p.optionOrder?.toList().orEmpty().ifEmpty { p.options.indices.toList() }
        val voted = p.options.any { it.isChosen }
        val closed = p.isClosed || p.voteRestrictionReason is TdApi.PollVoteRestrictionReasonClosed
        val restriction = when (p.voteRestrictionReason) {
            is TdApi.PollVoteRestrictionReasonClosed -> null // Shown in the poll header.
            is TdApi.PollVoteRestrictionReasonCountryRestricted -> R.string.poll_region
            is TdApi.PollVoteRestrictionReasonMembershipRequired -> R.string.poll_membership
            is TdApi.PollVoteRestrictionReasonYetUnsent -> R.string.poll_unsent
            is TdApi.PollVoteRestrictionReasonScheduled -> R.string.poll_scheduled
            null -> when {
                closed -> null
                p.options.any { it.isBeingChosen } -> R.string.poll_pending
                voted && !p.allowsRevoting -> R.string.poll_final
                else -> null
            }
            else -> R.string.poll_restricted
        }
        Choices(
            rows = order.map { index ->
                val option = p.options[index]
                Choice(
                    index,
                    option.text.maskedText(),
                    option.isChosen,
                    option.votePercentage.takeIf { p.canSeeResults },
                    p.canSeeResults && quiz?.correctOptionIds?.contains(index) == true,
                    plain = option.text.text,
                    pending = option.isBeingChosen,
                )
            },
            enabled = !closed && restriction == null,
            restriction = restriction,
            multiple = p.allowsMultipleAnswers,
            quiz = quiz != null,
            anonymous = p.isAnonymous,
            closed = closed,
            total = p.totalVoterCount,
            description = description?.maskedText(),
            explanation = quiz?.explanation?.maskedText()?.takeIf { p.canSeeResults && (voted || closed) },
            plainExplanation = quiz?.explanation?.text?.takeIf { p.canSeeResults && (voted || closed) },
            plainDescription = description?.text,
        )
    }
    is TdApi.MessageChecklist -> Choices(
        list.tasks.map { Choice(it.id, it.text.maskedText(), it.completionDate > 0, plain = it.text.text) },
        enabled = isPremium && list.canMarkTasksAsDone,
        restriction = when {
            !isPremium -> R.string.checklist_premium
            !list.canMarkTasksAsDone -> R.string.checklist_read_only
            else -> null
        },
        tasks = true,
        multiple = true,
    )
    else -> null
}

@Composable
internal fun ChoicePanel(model: Choices, selecting: Boolean, submit: (Set<Int>) -> Unit) {
    val chosen = model.rows.filter { it.checked }.map { it.id }.toSet()
    val ids = model.rows.map { it.id }
    var checked by remember(chosen, ids, model.enabled) { mutableStateOf(chosen) }
    var changing by remember(chosen, ids, model.enabled) { mutableStateOf(false) }
    val enabled = model.enabled && !selecting
    val results = !model.tasks && (!model.enabled || (chosen.isNotEmpty() && !changing))
    // Rows are tap targets themselves, so hidden text is shown by one action for the whole panel.
    var revealed by rememberSaveable(ids) { mutableStateOf(false) }
    Column(Modifier.width(256.dp)) {
        if (!model.tasks) {
            val kind = stringResource(if (model.quiz) R.string.summary_quiz else R.string.kind_poll)
            val state = stringResource(if (model.closed) R.string.poll_closed else if (model.anonymous) R.string.poll_anonymous else R.string.poll_public)
            Text("$kind · $state", style = OtmType.Secondary, color = Otm.InkSoft)
            (if (revealed) model.plainDescription else model.description)?.takeIf { it.isNotBlank() }?.let { Text(it, color = Otm.InkBody, style = OtmType.Body) }
        }
        model.rows.forEach { choice ->
            if (results) {
                ResultRow(choice, revealed)
            } else {
                val marked = choice.id in checked
                val change: () -> Unit = {
                    val next = if (!model.multiple) setOf(choice.id) else if (marked) checked - choice.id else checked + choice.id
                    if (model.tasks) submit(next) else checked = next
                }
                val control = when {
                    !enabled -> Modifier.semantics(mergeDescendants = true) { toggleableState = ToggleableState(marked) }
                    model.multiple -> Modifier.toggleable(marked, role = Role.Checkbox) { change() }
                    else -> Modifier.selectable(marked, role = Role.RadioButton, onClick = change)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(control), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.multiple) Checkbox(marked, null, enabled = enabled) else RadioButton(marked, null, enabled = enabled)
                    Text(if (revealed) choice.plain else choice.text, color = Otm.Ink, style = OtmType.Body, modifier = Modifier.weight(1f))
                    choice.percent?.let { Text("$it%", style = OtmType.Secondary, color = Otm.Slate) }
                }
            }
        }
        model.restriction?.let { Text(stringResource(it), style = OtmType.Secondary, color = Otm.InkSoft) }
        if (model.hasHidden && !revealed) {
            TextAction(stringResource(R.string.spoiler_show), { revealed = true }, Modifier.testTag("showHidden"))
        }
        if (!model.tasks) {
            if (results && model.rows.none { it.percent != null } && (model.closed || chosen.isNotEmpty())) {
                Text(stringResource(R.string.poll_hidden), style = OtmType.Secondary, color = Otm.InkSoft)
            }
            (if (revealed) model.plainExplanation else model.explanation)?.takeIf { it.isNotBlank() }?.let { Text(it, color = Otm.InkSoft, style = OtmType.Body) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (changing && enabled) {
                    TextAction(stringResource(R.string.cancel), { checked = chosen; changing = false })
                    Spacer(Modifier.weight(1f))
                } else {
                    Text(pluralStringResource(R.plurals.poll_count, model.total, model.total), color = Otm.InkSoft, style = OtmType.Secondary, modifier = Modifier.weight(1f))
                }
                if (enabled && results) {
                    TextAction(stringResource(R.string.poll_change), { changing = true })
                } else if (enabled) {
                    val retract = chosen.isNotEmpty() && (chosen == checked || checked.isEmpty())
                    TextAction(
                        stringResource(if (retract) R.string.poll_retract else R.string.poll_vote),
                        { submit(if (retract) emptySet() else checked) },
                        enabled = retract || checked.isNotEmpty(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultRow(choice: Choice, revealed: Boolean) {
    val mine = choice.checked || choice.pending
    val accent = if (mine || choice.correct) Otm.SlateDeep else Otm.Ridge
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { selected = mine }.padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (revealed) choice.plain else choice.text, color = Otm.Ink, style = OtmType.Body, modifier = Modifier.weight(1f))
            choice.percent?.let { Text("$it%", style = OtmType.Body, color = Otm.SlateDeep) }
        }
        choice.percent?.let { percent ->
            Box(Modifier.fillMaxWidth().height(5.dp).background(Otm.Haze, CircleShape)) {
                Box(Modifier.fillMaxWidth(percent.coerceIn(0, 100) / 100f).height(5.dp).background(accent, CircleShape))
            }
        }
        val labels = listOfNotNull(
            if (mine) stringResource(R.string.poll_yours) else null,
            if (choice.correct) stringResource(R.string.poll_correct) else null,
        )
        if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = OtmType.Secondary, color = Otm.SlateDeep)
    }
}
