package dev.otmgram.ui.chats

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.MainActivity
import dev.otmgram.R
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.OtmgramTheme
import dev.otmgram.ui.theme.paper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A launcher tile for one chosen conversation. Its id and the title last shown are kept, in
 * the app's private storage: the launcher asks for the tile again after a restart or an
 * update, when no chat list is at hand to name it.
 */
class ConversationWidget : AppWidgetProvider() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit {
            appWidgetIds.forEach {
                remove(it.toString())
                remove(titleKey(it))
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, restoredViews(context, id)) }
    }

    companion object {
        const val STORE = "widget_chats"

        fun refresh(context: Context, chats: List<ChatItem>?) {
            val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            if (chats == null) prefs.edit { clear() }
            if (chats != null && prefs.all.isEmpty()) return
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, ConversationWidget::class.java)).forEach { id ->
                val chat = chats?.find { it.id == prefs.getLong(id.toString(), 0L) }
                // A chat outside the selected folder loses its title, but keeps its configured ID.
                if (prefs.getString(titleKey(id), null) != chat?.title) prefs.edit { putString(titleKey(id), chat?.title) }
                manager.updateAppWidget(id, views(context, id, chat?.id ?: 0L, chat?.title))
            }
        }

        /** Finish persisting both fields before the picker tells the launcher it succeeded. */
        internal suspend fun configure(context: Context, id: Int, chat: Long, title: String): Boolean = withContext(Dispatchers.IO) {
            val saved = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putLong(id.toString(), chat)
                .putString(titleKey(id), title)
                .commit()
            if (saved) AppWidgetManager.getInstance(context).updateAppWidget(id, views(context, id, chat, title))
            saved
        }

        internal fun restoredViews(context: Context, id: Int): RemoteViews {
            val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            return views(context, id, prefs.getLong(id.toString(), 0L), prefs.getString(titleKey(id), null))
        }

        private fun titleKey(id: Int) = "title-$id"

        private fun views(context: Context, id: Int, chat: Long, title: String?): RemoteViews {
            // As a message's notification opens its chat: a fresh task, the chat over the chat
            // list, whatever was open. The data tells the tiles' intents apart; extras don't.
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (chat != 0L) {
                open.data = "otmgram://chat/$chat".toUri()
                open.putExtra(MainActivity.EXTRA_OPEN_CHAT, chat)
            }
            val views = RemoteViews(context.packageName, R.layout.conversation_widget)
            views.setTextViewText(R.id.conversation, title ?: context.getString(R.string.widget_empty))
            views.setOnClickPendingIntent(R.id.conversation, PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return views
        }
    }
}

@AndroidEntryPoint
class WidgetPicker : ComponentActivity() {
    private val model by viewModels<ChatListViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider != ComponentName(this, ConversationWidget::class.java)) {
            finish()
            return
        }
        setContent {
            val chats by model.chats.collectAsStateWithLifecycle()
            var saving by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            OtmgramTheme(dark) {
                Column(Modifier.fillMaxSize().paper().safeDrawingPadding().padding(20.dp)) {
                    Text(stringResource(R.string.widget_choose), color = Otm.Ink, style = OtmType.BarTitle)
                    if (failed) Text(stringResource(R.string.widget_save_failed), color = Otm.Error, style = OtmType.Body)
                    LazyColumn {
                        items(chats.orEmpty(), key = { it.id }) { chat ->
                            TextButton(enabled = !saving, onClick = {
                                saving = true
                                lifecycleScope.launch {
                                    if (ConversationWidget.configure(this@WidgetPicker, id, chat.id, chat.title)) {
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                        finish()
                                    } else {
                                        saving = false
                                        failed = true
                                    }
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text(chat.title) }
                        }
                    }
                }
            }
        }
    }
}
