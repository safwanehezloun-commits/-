package app.phonedive

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pure JVM-testable readiness snapshot for realme P1 Pro 5G daily health checks.
 */
object RealmeReadiness {
    const val TOTAL_COUNT = 4

    data class Status(
        val accessibility: Boolean,
        val mic: Boolean,
        val batteryUnrestricted: Boolean,
        val notifications: Boolean,
    ) {
        fun readyCount(): Int =
            (if (accessibility) 1 else 0) +
                (if (mic) 1 else 0) +
                (if (batteryUnrestricted) 1 else 0) +
                (if (notifications) 1 else 0)

        fun allReady(): Boolean = readyCount() == TOTAL_COUNT
    }
}

internal fun Context.notificationsEnabled(): Boolean = try {
    getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
} catch (_: Exception) {
    true
}

/**
 * Compact Home cockpit card displaying live status chips for Accessibility, Mic, Battery,
 * and Live Alerts (notifications). Each chip jumps straight to its fix flow when tapped.
 */
internal fun MainActivity.buildRealmeReadinessCard(
    status: RealmeReadiness.Status,
    onAccessibility: () -> Unit,
    onMic: () -> Unit,
    onBattery: () -> Unit,
    onAlerts: () -> Unit,
): LinearLayout {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle, bgCard)
    }

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    header.addView(TextView(this).apply {
        text = getString(R.string.realme_readiness_title)
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textPrimary)
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    })
    header.addView(TextView(this).apply {
        text = getString(R.string.realme_readiness_fmt, status.readyCount(), RealmeReadiness.TOTAL_COUNT)
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (status.allReady()) accentBlue else accentRed)
    })
    box.addView(header, lp(bottom = 8))

    val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    row1.addView(
        readinessChip(getString(R.string.realme_chip_access), status.accessibility, onAccessibility),
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f) },
    )
    row1.addView(
        readinessChip(getString(R.string.realme_chip_mic), status.mic, onMic),
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    box.addView(row1, lp(bottom = 8))

    val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    row2.addView(
        readinessChip(getString(R.string.realme_chip_battery), status.batteryUnrestricted, onBattery),
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f) },
    )
    row2.addView(
        readinessChip(getString(R.string.realme_chip_alerts), status.notifications, onAlerts),
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    box.addView(row2, lp(bottom = 6))

    box.addView(TextView(this).apply {
        val oem = DeviceCapabilityRegistry.evaluateOemLiveAlerts(status.notifications)
        text = getString(R.string.diag_oem_alerts_note_fmt, oem.status.name)
        textSize = 11.5f
        setTextColor(textMuted)
    })
    return box
}

private fun MainActivity.readinessChip(label: String, ok: Boolean, onClick: () -> Unit): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48f)
        setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        background = rounded(
            color = bgPage,
            radiusDp = GraphitePalette.CORNER_RADIUS_DP,
            stroke = if (ok) strokeSubtle else accentRed,
        )
        attachGraphitePressFeedback(0.97f)
        setOnClickListener { onClick() }

        addView(View(this@readinessChip).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (ok) accentBlue else accentRed)
            }
        }, LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(8f) })

        addView(TextView(this@readinessChip).apply {
            text = label
            textSize = 12.5f
            maxLines = 1
            setTypeface(typeface, if (ok) Typeface.NORMAL else Typeface.BOLD)
            setTextColor(if (ok) textPrimary else accentRed)
        })
    }
