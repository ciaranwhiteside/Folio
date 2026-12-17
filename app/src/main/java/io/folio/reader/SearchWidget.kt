package io.folio.reader

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import folio.Navigation

class SearchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val nav = Navigation.read((context.applicationContext as FolioApp).store)
        val action =
            PendingIntent.getActivity(
                context,
                10,
                Intent(context, WorkspaceActivity::class.java).putExtra("search", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val view = RemoteViews(context.packageName, R.layout.search_widget)
        view.setTextViewText(R.id.widget_search_text, nav("Search your library"))
        view.setOnClickPendingIntent(R.id.widget_search, action)
        manager.updateAppWidget(ids, view)
    }
}
