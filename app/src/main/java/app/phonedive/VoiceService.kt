package app.phonedive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A foreground service of type microphone / mediaProjection so Android lets PhoneDive listen and capture while another app is in front. */
class VoiceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        projectionFgsReady.value = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END) {
            AgentService.instance?.endSession("notification")
            stopSelf()
            return START_NOT_STICKY
        }
        val res = Strings.of(this, Prefs(this))
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, res.getString(R.string.notif_channel_session), NotificationManager.IMPORTANCE_LOW)
        )
        val notification = buildSessionNotification(this, res.getString(R.string.notif_listening_title), res.getString(R.string.notif_listening_text))
        val wantProjection = intent?.getBooleanExtra(EXTRA_WITH_PROJECTION, false) == true
        val hasMic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        var fgType = 0
        if (hasMic) fgType = fgType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (wantProjection) fgType = fgType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (fgType == 0) {
            L.i("PhoneDive", "voice service not started: neither microphone permission nor screen projection active")
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching { startForeground(NOTIF_ID, notification, fgType) }
            .onSuccess {
                projectionFgsReady.value = wantProjection
            }
            .onFailure {
                projectionFgsReady.value = false
                L.i("PhoneDive", "voice service failed with type=$fgType (${it.message}); retrying mic-only")
                if (hasMic && wantProjection) {
                    runCatching { startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
                        .onFailure { stopSelf() }
                } else {
                    stopSelf()
                }
            }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL = "session"
        const val NOTIF_ID = 1
        const val ACTION_END = "app.phonedive.END"
        const val EXTRA_WITH_PROJECTION = "with_projection"
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
        val projectionFgsReady = MutableStateFlow(false)

        fun buildSessionNotification(ctx: android.content.Context, title: String, text: String, chipText: String? = null): Notification {
            val res = Strings.of(ctx, Prefs(ctx))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val end = PendingIntent.getService(ctx, 1, Intent(ctx, VoiceService::class.java).setAction(ACTION_END), PendingIntent.FLAG_IMMUTABLE)
            val builder = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, res.getString(R.string.notif_action_end), end).build())
                .setOngoing(true)
            // Path B: Android 16+ / realme UI Live Alerts promoted ongoing chip
            if (android.os.Build.VERSION.SDK_INT >= 36) {
                val extras = android.os.Bundle().apply {
                    putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                }
                builder.addExtras(extras)
                runCatching {
                    val m = builder.javaClass.getMethod("setShortCriticalText", String::class.java)
                    m.invoke(builder, (chipText ?: title).take(16))
                }
            }
            return builder.build()
        }

        /** Updates the ongoing notification & realme Live Alerts chip when the Floating Island state changes. */
        fun updateLiveAlert(ctx: android.content.Context, title: String, chipText: String) {
            runCatching {
                val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                val res = Strings.of(ctx, Prefs(ctx))
                val n = buildSessionNotification(ctx, title, res.getString(R.string.notif_listening_text), chipText)
                nm.notify(NOTIF_ID, n)
            }
        }

        suspend fun awaitProjectionReady(timeoutMs: Long = 2_500L): Boolean {
            if (projectionFgsReady.value) return true
            return withTimeoutOrNull(timeoutMs) { projectionFgsReady.first { it } } == true
        }
    }
}
