package com.whatcode.assistant

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.whatcode.MainActivity
import com.whatcode.R

/** The Home screen widget with the open to-dos; a tap opens the Assistant section. */
class TodoWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TodoWidget::class.java))
            if (ids.isNotEmpty()) draw(context, manager, ids)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val open = PersonalStore.of(context).todos().filter { !it.done }
            val lines = open.take(6).joinToString("\n") { "• " + it.text }.ifEmpty { context.getString(R.string.personal_no_todos) }
            val views = RemoteViews(context.packageName, R.layout.widget_todos)
            views.setTextViewText(R.id.widget_todos_list, lines)
            views.setOnClickPendingIntent(
                R.id.widget_todos_root,
                PendingIntent.getActivity(context, 1, MainActivity.assistantIntent(context), PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(ids, views)
        }
    }
}
