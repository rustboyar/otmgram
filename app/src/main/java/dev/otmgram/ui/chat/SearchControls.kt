package dev.otmgram.ui.chat

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.core.td.TdException
import dev.otmgram.ui.theme.OtmSheet
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import java.time.LocalDate

data class SearchFilter(val kind: SearchKind = SearchKind.All, val sender: Pair<Long, String>? = null)

enum class SearchKind(val label: Int) {
    All(R.string.filter_all),
    Bookmarks(R.string.bookmarks),
    Media(R.string.filter_media),
    Files(R.string.filter_files),
    Links(R.string.filter_links),
    Voice(R.string.filter_voice),
    Polls(R.string.filter_polls),
    ;

    internal fun tdFilter(): TdApi.SearchMessagesFilter? = when (this) {
        All, Bookmarks -> null
        Media -> TdApi.SearchMessagesFilterPhotoAndVideo()
        Files -> TdApi.SearchMessagesFilterDocument()
        Links -> TdApi.SearchMessagesFilterUrl()
        Voice -> TdApi.SearchMessagesFilterVoiceAndVideoNote()
        Polls -> TdApi.SearchMessagesFilterPoll()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchControls(
    search: ChatSearch,
    group: Boolean,
    jumpToDay: (LocalDate) -> Unit,
    findSenders: suspend (String) -> List<Pair<Long, String>>,
) {
    val context = LocalContext.current
    val filter = search.filter
    var types by remember { mutableStateOf(false) }
    var senders by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth()) {
        Box(Modifier.weight(1.3f)) {
            TextButton(onClick = { types = true }) { Text(stringResource(filter.kind.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            DropdownMenu(types, onDismissRequest = { types = false }) {
                SearchKind.entries.forEach { kind ->
                    DropdownMenuItem(text = { Text(stringResource(kind.label)) }, onClick = {
                        types = false
                        search.filterBy(filter.copy(kind = kind))
                    })
                }
            }
        }
        if (group) {
            TextButton(onClick = { senders = true }, modifier = Modifier.weight(1f)) {
                Text(filter.sender?.second ?: stringResource(R.string.filter_sender), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = {
            val today = LocalDate.now()
            DatePickerDialog(context, { _, y, m, d -> jumpToDay(LocalDate.of(y, m + 1, d)) }, today.year, today.monthValue - 1, today.dayOfMonth).apply {
                datePicker.maxDate = System.currentTimeMillis()
                show()
            }
        }) { Text(stringResource(R.string.filter_date)) }
    }
    if (senders) OtmSheet({ senders = false }) {
        var name by remember { mutableStateOf("") }
        var members by remember { mutableStateOf(emptyList<Pair<Long, String>>()) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(name) {
            delay(220)
            failed = false
            try {
                members = findSenders(name)
            } catch (_: TdException) {
                failed = true
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.filter_member)) }, singleLine = true)
            TextButton(onClick = { search.filterBy(filter.copy(sender = null)); senders = false }) { Text(stringResource(R.string.filter_everyone)) }
            if (failed) Text(stringResource(R.string.filter_failed))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(members) { member ->
                    TextButton(onClick = { search.filterBy(filter.copy(sender = member)); senders = false }) { Text(member.second) }
                }
            }
        }
    }
}
