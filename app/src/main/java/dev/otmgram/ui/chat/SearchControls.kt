package dev.otmgram.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.core.td.TdException
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmSheet
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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
    val focus = LocalFocusManager.current
    val filter = search.filter
    var types by remember { mutableStateOf(false) }
    var senders by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    val arrow = @Composable { Icon(OtmIcons.ChevronDown, null, Modifier.size(16.dp)) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            FilterChip(
                selected = filter.kind != SearchKind.All,
                onClick = { types = true },
                label = { Text(stringResource(filter.kind.label)) },
                trailingIcon = arrow,
                modifier = Modifier.testTag("kindFilter"),
            )
            DropdownMenu(types, onDismissRequest = { types = false }, containerColor = Otm.Sheet) {
                SearchKind.entries.forEach { kind ->
                    val current = kind == filter.kind
                    DropdownMenuItem(
                        text = { Text(stringResource(kind.label), color = if (current) Otm.SlateDeep else Otm.Ink) },
                        trailingIcon = { if (current) Icon(OtmIcons.Check, null, tint = Otm.SlateDeep) },
                        modifier = Modifier.semantics { selected = current }.testTag("filter-" + kind.name),
                        onClick = {
                            types = false
                            search.filterBy(filter.copy(kind = kind))
                        },
                    )
                }
            }
        }
        FilterChip(
            selected = search.day != null,
            onClick = { focus.clearFocus(); calendar = true },
            label = { Text(search.day?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) ?: stringResource(R.string.filter_date)) },
            leadingIcon = { Icon(OtmIcons.Calendar, null, Modifier.size(17.dp)) },
            modifier = Modifier.testTag("dateFilter"),
        )
        if (group) {
            FilterChip(
                selected = filter.sender != null,
                onClick = { focus.clearFocus(); senders = true },
                label = { Text(filter.sender?.second ?: stringResource(R.string.filter_sender), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = arrow,
                modifier = Modifier.testTag("senderFilter"),
            )
        }
    }
    if (calendar) {
        val today = remember { LocalDate.now() }
        CalendarDialog(
            search.day ?: today, LocalDate.of(2013, 1, 1), today, stringResource(R.string.search_jump),
            onPick = { calendar = false; jumpToDay(it) },
            onDismiss = { calendar = false },
        )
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
            SenderOption(stringResource(R.string.filter_everyone), filter.sender == null) {
                search.filterBy(filter.copy(sender = null))
                senders = false
            }
            if (failed) Text(stringResource(R.string.filter_failed))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(members) { member ->
                    SenderOption(member.second, filter.sender?.first == member.first) {
                        search.filterBy(filter.copy(sender = member))
                        senders = false
                    }
                }
            }
        }
    }
}

@Composable
private fun SenderOption(label: String, current: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { selected = current }) {
        Text(label, Modifier.weight(1f), color = Otm.Ink)
        if (current) Icon(OtmIcons.Check, null, tint = Otm.SlateDeep)
    }
}
