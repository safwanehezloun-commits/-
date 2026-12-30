package app.phonedive

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pure JVM-testable 4-destination navigation model for PhoneDive 4.0 (F002, F003).
 */
enum class AppTab(val id: String, val labelRes: Int) {
    HOME("home", R.string.nav_home),
    ASSISTANT("assistant", R.string.nav_assistant),
    MODELS("models", R.string.nav_models),
    SETTINGS("settings", R.string.nav_settings);

    companion object {
        fun fromId(id: String?): AppTab = entries.firstOrNull { it.id == id } ?: HOME
    }
}

/**
 * Builds a single fixed 4-destination Bottom Navigation Bar (equal widths, >=48dp touch targets,
 * single selected state, RTL-safe, Graphite/Light theme aware).
 */
internal fun MainActivity.buildBottomNavBar(
    active: AppTab,
    onSelect: (AppTab) -> Unit,
): LinearLayout {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
        background = GradientDrawable().apply {
            setColor(bgCard)
            setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP)), strokeSubtle)
        }
    }
    AppTab.entries.forEach { tab ->
        val selected = tab == active
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(48f)
            isSelected = selected
            contentDescription = getString(tab.labelRes)
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
            background = if (selected) rounded(bgPage, GraphitePalette.CORNER_RADIUS_DP, stroke = strokeSubtle) else null
            attachGraphitePressFeedback(0.96f)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelect(tab)
            }
        }
        val indicator = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) accentBlue else strokeSubtle)
            }
        }
        item.addView(indicator, LinearLayout.LayoutParams(dp(if (selected) 7f else 5f), dp(if (selected) 7f else 5f)).apply {
            bottomMargin = dp(4f)
        })
        item.addView(TextView(this).apply {
            text = getString(tab.labelRes)
            textSize = 12f
            maxLines = 1
            gravity = Gravity.CENTER
            setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) accentBlue else textMuted)
        })
        bar.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(2f)
            marginEnd = dp(2f)
        })
    }
    return bar
}
