package app.schiefer.files.suche

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.RemoteViews
import app.schiefer.files.R

/**
 * Die Suchleiste auf dem Startbildschirm. Mit Erlaubnis „Über anderen Apps einblenden“ öffnet ein
 * Tipp das Suchfeld als Einblendung (kein App-Start), sonst die [SucheActivity].
 */
class SuchleisteWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        // MUTABLE, weil der Startbildschirm die Lage des Widgets (sourceBounds) ergänzt.
        val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val tipp = if (Settings.canDrawOverlays(ctx)) {
            // Vordergrund-Warteschlange: sonst stellt Android den Tipp bei ruhender App
            // hinten an, und das Feld kommt spürbar verzögert.
            val i = Intent(ctx, SuchleisteWidget::class.java).setAction(OEFFNEN)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            PendingIntent.getBroadcast(ctx, 1, i, flags)
        } else {
            val i = Intent(ctx, SucheActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            PendingIntent.getActivity(ctx, 0, i, flags)
        }
        for (id in ids) {
            val v = RemoteViews(ctx.packageName, R.layout.suche_widget)
            v.setOnClickPendingIntent(R.id.leiste, tipp)
            mgr.updateAppWidget(id, v)
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == OEFFNEN) {
            if (Settings.canDrawOverlays(ctx)) Einblendung.zeigen(ctx.applicationContext, intent.sourceBounds)
            return
        }
        super.onReceive(ctx, intent)
    }

    companion object {
        const val OEFFNEN = "app.schiefer.files.SUCHE_OEFFNEN"
    }
}
