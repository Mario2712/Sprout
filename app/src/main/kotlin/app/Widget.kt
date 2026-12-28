package at.sprout.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import at.sprout.core.*
import java.time.LocalDate

/** Startbildschirm: Woche und nächster Termin. */
class SproutWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = update(c)

    companion object {
        fun update(c: Context) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(c, SproutWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(c))
        }

        fun views(c: Context): RemoteViews {
            val items = Catalog.effective(c.repo.store.value)
            val (title, next) = Timeline.of(items[SETTINGS_ID])?.let { Agenda.summary(items, it, LocalDate.now()) }
                ?: (c.getString(R.string.app_name) to "Bitte zuerst einrichten")
            val open = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(R.id.widget_title, title)
                setTextViewText(R.id.widget_next, next)
                setOnClickPendingIntent(R.id.widget_root, open)
            }
        }
    }
}
