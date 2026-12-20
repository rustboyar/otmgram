package dev.otmgram.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType
import org.drinkless.tdlib.TdApi

data class Choice(val id: Int, val text: String, val checked: Boolean, val percent: Int? = null, val correct: Boolean = false)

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
)

internal fun TdApi.MessageContent.choices(): Choices? = when (this) {
    is TdApi.MessagePoll -> poll?.let { p ->
        val quiz = p.type as? TdApi.PollTypeQuiz
        val order = p.optionOrder?.toList().orEmpty().ifEmpty { p.options.indices.toList() }
        val voted = p.options.any { it.isChosen }
        Choices(
            rows = order.map { index ->
                val option = p.options[index]
                Choice(index, option.text.text, option.isChosen, option.votePercentage.takeIf { p.canSeeResults }, quiz?.correctOptionIds?.contains(index) == true)
            },
            enabled = !p.isClosed && p.voteRestrictionReason == null && (!voted || p.allowsRevoting) && p.options.none { it.isBeingChosen },
            multiple = p.allowsMultipleAnswers,
            quiz = quiz != null,
            anonymous = p.isAnonymous,
            closed = p.isClosed,
            total = p.totalVoterCount,
            description = description?.text,
            explanation = quiz?.explanation?.text?.takeIf { voted || p.isClosed },
        )
    }
    is TdApi.MessageChecklist -> Choices(
        list.tasks.map { Choice(it.id, it.text.text, it.completionDate > 0) },
        list.canMarkTasksAsDone,
        tasks = true,
        multiple = true,
    )
    else -> null
}

@Composable
internal fun ChoicePanel(model: Choices, selecting: Boolean, submit: (Set<Int>) -> Unit) {
    val chosen = model.rows.filter { it.checked }.map { it.id }.toSet()
    var checked by remember(chosen, model.rows.map { it.id }) { mutableStateOf(chosen) }
    val enabled = model.enabled && !selecting
    Column(Modifier.width(256.dp)) {
        if (!model.tasks) {
            val kind = stringResource(if (model.quiz) R.string.summary_quiz else R.string.kind_poll)
            val state = stringResource(if (model.closed) R.string.poll_closed else if (model.anonymous) R.string.poll_anonymous else R.string.poll_public)
            Text("$kind · $state", style = OtmType.Secondary, color = Otm.InkSoft)
            model.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = Otm.InkBody, style = OtmType.Body) }
        }
        model.rows.forEach { choice ->
            val selected = choice.id in checked
            val change = if (!enabled) Modifier else Modifier.toggleable(selected, role = if (model.multiple) Role.Checkbox else Role.RadioButton) {
                val next = if (!model.multiple) setOf(choice.id) else if (selected) checked - choice.id else checked + choice.id
                if (model.tasks) submit(next) else checked = next
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(change), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model.multiple) Checkbox(selected, null, enabled = enabled) else RadioButton(selected, null, enabled = enabled)
                Text((if (choice.correct) "✓ " else "") + choice.text, color = Otm.Ink, style = OtmType.Body, modifier = Modifier.weight(1f))
                choice.percent?.let { Text("$it%", style = OtmType.Secondary, color = Otm.Slate) }
            }
        }
        if (!model.tasks) {
            model.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, color = Otm.InkSoft, style = OtmType.Body) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pluralStringResource(R.plurals.poll_count, model.total, model.total), color = Otm.InkSoft, style = OtmType.Secondary, modifier = Modifier.weight(1f))
                if (enabled) {
                    val retract = chosen.isNotEmpty() && (chosen == checked || checked.isEmpty())
                    TextButton(onClick = { submit(if (retract) emptySet() else checked) }, enabled = retract || checked.isNotEmpty()) {
                        Text(stringResource(if (retract) R.string.poll_retract else R.string.poll_vote))
                    }
                }
            }
        }
    }
}
