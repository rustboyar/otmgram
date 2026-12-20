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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.MainActivity
import dev.otmgram.R
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.OtmgramTheme
import dev.otmgram.ui.theme.paper

/** A launcher tile for one chosen conversation. Only the id is persisted. */
class ConversationWidget : AppWidgetProvider() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { prefs.remove(it.toString()) }
        prefs.apply()
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        ids.forEach { update(context, it, prefs.getLong(it.toString(), 0L), null) }
    }

    companion object {
        const val STORE = "widget_chats"

        fun refresh(context: Context, chats: List<ChatItem>?) {
            val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            if (chats == null) prefs.edit().clear().apply()
            if (chats != null && prefs.all.isEmpty()) return
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, ConversationWidget::class.java)).forEach { id ->
                val chat = chats?.find { it.id == prefs.getLong(id.toString(), 0L) }
                update(context, id, chat?.id ?: 0L, chat?.title)
            }
        }

        fun update(context: Context, id: Int, chat: Long, title: String?) {
            val open = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_CHAT, chat)
            val views = RemoteViews(context.packageName, R.layout.conversation_widget)
            views.setTextViewText(R.id.conversation, title ?: context.getString(R.string.widget_empty))
            views.setOnClickPendingIntent(R.id.conversation, PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            AppWidgetManager.getInstance(context).updateAppWidget(id, views)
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
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            OtmgramTheme(dark) {
                Column(Modifier.fillMaxSize().paper().safeDrawingPadding().padding(20.dp)) {
                    Text(stringResource(R.string.widget_choose), color = Otm.Ink, style = OtmType.BarTitle)
                    LazyColumn {
                        items(chats.orEmpty(), key = { it.id }) { chat ->
                            TextButton(onClick = {
                                getSharedPreferences(ConversationWidget.STORE, MODE_PRIVATE).edit().putLong(id.toString(), chat.id).apply()
                                ConversationWidget.update(this@WidgetPicker, id, chat.id, chat.title)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                finish()
                            }, modifier = Modifier.fillMaxWidth()) { Text(chat.title) }
                        }
                    }
                }
            }
        }
    }
}
