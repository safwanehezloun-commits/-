package app.phonedive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Upgraded Large 4x2 home screen widget (PhoneDive 4.0):
 * - Displays active/ready badge and selected provider/model name.
 * - 3 instant >=48dp actions: Listen/Stop (zero-launch when service connected),
 *   Type (opens transient command bar), and Assistant (jumps to Assistant tab).
 */
class PhoneDiveLargeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = Prefs(context)
        val res = Strings.of(context, prefs)
        val svc = AgentService.instance
        val active = svc != null && svc.sessionOn
        val modelName = Assistants.currentName(prefs)
        val stateLabel = res.getString(
            if (active) R.string.widget_large_status_active else R.string.widget_large_status_ready
        )
        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_phonedive_large)
            views.setTextViewText(R.id.widget_large_title, res.getString(R.string.widget_large_label))
            views.setTextViewText(
                R.id.widget_large_subtitle,
                res.getString(
                    R.string.widget_large_subtitle_fmt,
                    res.getString(if (active) R.string.widget_large_subtitle_active else R.string.widget_large_subtitle_ready),
                    modelName,
                ),
            )
            views.setTextViewText(R.id.widget_large_status_badge, stateLabel)
            views.setTextViewText(
                R.id.widget_large_listen_btn,
                res.getString(if (active) R.string.widget_large_btn_stop else R.string.widget_large_btn_listen),
            )
            views.setTextViewText(R.id.widget_large_type_btn, res.getString(R.string.widget_large_btn_type))
            views.setTextViewText(R.id.widget_large_open_btn, res.getString(R.string.widget_large_btn_open))

            val listenIntent = Intent(context, PhoneDiveLargeWidget::class.java).apply { action = ACTION_LISTEN }
            val listenPi = PendingIntent.getBroadcast(
                context, id * 3, listenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_large_listen_btn, listenPi)
            views.setOnClickPendingIntent(R.id.widget_large_root, listenPi)

            val typeIntent = Intent(context, PhoneDiveLargeWidget::class.java).apply { action = ACTION_TYPE }
            val typePi = PendingIntent.getBroadcast(
                context, id * 3 + 1, typeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_large_type_btn, typePi)

            val openIntent = Intent(context, PhoneDiveLargeWidget::class.java).apply { action = ACTION_OPEN }
            val openPi = PendingIntent.getBroadcast(
                context, id * 3 + 2, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_large_open_btn, openPi)

            manager.updateAppWidget(id, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_LISTEN -> {
                val svc = AgentService.instance
                if (svc != null) {
                    if (svc.sessionOn) {
                        svc.endSession("large widget stop")
                    } else {
                        svc.startSession(listenNow = true)
                    }
                    updateAll(context)
                } else {
                    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            ACTION_TYPE -> {
                val svc = AgentService.instance
                if (svc != null) {
                    if (!svc.sessionOn) svc.startSession(listenNow = false)
                    svc.overlay.showCommandBar()
                    updateAll(context)
                } else {
                    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            ACTION_OPEN -> {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_ASSISTANT, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
    }

    companion object {
        const val ACTION_LISTEN = "app.phonedive.LARGE_WIDGET_LISTEN"
        const val ACTION_TYPE = "app.phonedive.LARGE_WIDGET_TYPE"
        const val ACTION_OPEN = "app.phonedive.LARGE_WIDGET_OPEN"

        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, PhoneDiveLargeWidget::class.java))
            if (ids.isEmpty()) return
            val intent = Intent(context, PhoneDiveLargeWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}
