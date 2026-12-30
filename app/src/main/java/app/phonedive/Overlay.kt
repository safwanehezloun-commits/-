package app.phonedive

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Logical assistant states shared across voice, live clients, and transient overlays. */
enum class AgentState(val color: Int, val labelRes: Int) {
    IDLE(GraphitePalette.BORDER, 0),
    WAKE(GraphitePalette.ACCENT, 0),
    LISTENING(GraphitePalette.ACCENT, R.string.state_listening),
    FOLLOW_UP(GraphitePalette.ACCENT, R.string.state_follow_up),
    HEARING(GraphitePalette.ACCENT, R.string.state_listening),
    FINISHING(GraphitePalette.ACCENT, R.string.state_processing),
    THINKING(GraphitePalette.ACCENT, R.string.state_thinking),
    ACTING(GraphitePalette.ACCENT, R.string.state_acting),
    WAITING(GraphitePalette.DANGER, R.string.state_confirm),
    RECORDING(GraphitePalette.DANGER, R.string.state_recording),
    DONE(GraphitePalette.ACCENT, R.string.state_done),
}

/**
 * Pure JVM-testable transient overlay positioning rules for PhoneDive 4.0.
 * PhoneDive 4.0 intentionally has NO permanent app-owned floating island window.
 */
object OverlayLayout {
    const val TOP_MARGIN_DP = 8f
    const val CARD_GAP_DP = 10f
    const val ENTER_MS = 160L
    const val CARD_CORNER_DP = 22f
    const val ERROR_CORNER_DP = 18f
    const val ERROR_AUTO_HIDE_MS = 12_000L

    /** Computes a safe top anchor below the display cutout for transient cards. */
    fun cardTopY(screenH: Int, cutoutBottomPx: Int, density: Float): Int {
        val base = if (cutoutBottomPx > 0) cutoutBottomPx else (TOP_MARGIN_DP * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        return (base + gap).coerceAtMost((screenH / 2).coerceAtLeast(gap))
    }
}

/**
 * PhoneDive 4.0 transient-only accessibility overlay suite (zero persistent floating island):
 * 1. Full-screen touch-transparent Canvas: pointer cursor, tap ripples, rings, boxes, arrows,
 *    vector ink strokes, and auto-expiring status bubble.
 * 2. Transient contextual cards (single visible card at a time): Answer Card (55% cap, non-focusable
 *    until input tapped), Choice Card, Risky-Action Confirm Card (400ms mis-tap guard, manual approval),
 *    Error Card (auto-expiring), and Inline Command Bar.
 * 3. Every view addition/removal is idempotent and cleaned up on session stop / hide.
 */
class Overlay(private val svc: AgentService) {
    private val wm = svc.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val density = svc.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val canvasView = CanvasView(svc)
    private var shown = false
    private var currentState = AgentState.IDLE
    private var confirmCard: View? = null
    private var answerCard: View? = null
    private var choiceCard: View? = null
    private var errorCard: View? = null
    private var errorAutoHide: Runnable? = null
    private var commandBar: View? = null
    private var endPill: View? = null

    /** Idempotent window removal to prevent IllegalArgumentException / leaked overlays. */
    private fun safeRemove(view: View?) {
        if (view == null) return
        runCatching {
            if (view.parent != null) wm.removeViewImmediate(view)
        }.onFailure {
            runCatching { wm.removeView(view) }
        }
    }

    /** Reads the active top DisplayCutout bottom inset so transient cards clear front cameras safely. */
    private fun cutoutBottomPx(): Int {
        val insets = runCatching {
            wm.currentWindowMetrics.windowInsets.displayCutout
        }.getOrNull() ?: runCatching {
            canvasView.rootWindowInsets?.displayCutout
        }.getOrNull() ?: return 0
        val topRect = insets.boundingRects.minByOrNull { it.top }
        return maxOf(topRect?.bottom ?: 0, insets.safeInsetTop)
    }

    private fun currentCardTopY(screenH: Int): Int =
        OverlayLayout.cardTopY(screenH, cutoutBottomPx(), density)

    private fun hapticTick(view: View? = null, strong: Boolean = false) {
        val target = view ?: canvasView
        val code = if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK
        runCatching { target.performHapticFeedback(code) }
    }

    fun show() {
        if (shown) return
        shown = true
        dismissEndPill()
        canvasView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val full = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "PhoneDive canvas"
        }
        runCatching { wm.addView(canvasView, full) }
            .onFailure { L.w(AgentService.TAG, "overlay canvas attach failed: ${it.message}") }
    }

    fun hide() {
        if (!shown) {
            hideTransientCardsNow()
            return
        }
        shown = false
        main.removeCallbacks(applyPending)
        pending = null
        safeRemove(canvasView)
        hideTransientCardsNow()
        canvasView.reset()
    }

    private fun hideTransientCardsNow() {
        hideConfirmNow()
        hideAnswerNow()
        hideChoicesNow()
        hideErrorCardNow()
        hideCommandBarNow()
    }

    /** Non-interactive 5-second session-end notice that outlives VoiceService. */
    fun showEndPill(message: String, durationMs: Long = 5_000L) = main.post {
        hide()
        dismissEndPill()
        if (!svc.isDeviceInteractiveAndUnlocked()) return@post
        val notice = TextView(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            background = GradientDrawable().apply {
                setColor(GraphitePalette.CARD)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
            }
            text = message
            textSize = 13.5f
            setTextColor(GraphitePalette.TEXT)
            setPadding(dp(16f).toInt(), dp(8f).toInt(), dp(16f).toInt(), dp(8f).toInt())
            gravity = Gravity.CENTER
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = currentCardTopY(svc.screen.size().second)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "PhoneDive session end"
        }
        runCatching {
            wm.addView(notice, lp)
            endPill = notice
            notice.postDelayed({ if (endPill === notice) dismissEndPill() }, durationMs)
        }.onFailure { L.w(AgentService.TAG, "end message not shown: ${it.message}") }
    }

    private fun dismissEndPill() {
        val view = endPill ?: return
        endPill = null
        safeRemove(view)
    }

    // ---- Transient Movable Answer Card (55% height cap, non-focusable until input tapped) ----

    @SuppressLint("ClickableViewAccessibility")
    fun showAnswer(text: String, anchorBounds: Rect? = null, onFollowUp: (String) -> Unit) = main.post {
        hideAnswerNow()
        hideChoicesNow()
        hideErrorCardNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val uiRtl = Strings.isRtl(svc.prefs.appLanguage)
        val textRtl = Words.hasArabic(text)
        val scale = svc.prefs.textScaleFactor()
        val (sw, sh) = svc.screen.size()
        val box = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_overlay_answer_card)
            orientation = LinearLayout.VERTICAL
            val pad = dp(16f).toInt()
            setPadding(pad, dp(10f).toInt(), pad, pad)
            background = GradientDrawable().apply {
                setColor(AppTheme.card)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.border)
                cornerRadius = dp(OverlayLayout.CARD_CORNER_DP)
            }
            layoutDirection = if (uiRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        val header = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val grab = View(svc).apply {
            background = GradientDrawable().apply { setColor(GraphitePalette.BORDER); cornerRadius = dp(3f) }
        }
        val grabWrap = LinearLayout(svc).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(grab, LinearLayout.LayoutParams(dp(34f).toInt(), dp(4f).toInt()))
            layoutParams = LinearLayout.LayoutParams(0, dp(24f).toInt(), 1f)
        }
        fun smallBtn(label: String, desc: String = label, onClick: () -> Unit) = TextView(svc).apply {
            this.text = label
            contentDescription = desc
            textSize = 12f
            minHeight = dp(48f).toInt()
            minWidth = dp(48f).toInt()
            gravity = Gravity.CENTER
            setTextColor(GraphitePalette.TEXT_SECONDARY)
            setPadding(dp(10f).toInt(), dp(5f).toInt(), dp(10f).toInt(), dp(5f).toInt())
            background = GradientDrawable().apply {
                setColor(GraphitePalette.BG)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
            setOnClickListener { onClick() }
        }
        header.addView(grabWrap)
        header.addView(smallBtn(uiRes.getString(R.string.btn_copy), uiRes.getString(R.string.cd_overlay_copy)) {
            svc.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("PhoneDive", text))
            Toast.makeText(svc, uiRes.getString(R.string.toast_copied), Toast.LENGTH_SHORT).show()
        })
        header.addView(View(svc), LinearLayout.LayoutParams(dp(8f).toInt(), 1))
        header.addView(smallBtn(uiRes.getString(R.string.btn_speak), uiRes.getString(R.string.cd_overlay_speak)) { svc.voice.say(text, force = true) })
        header.addView(View(svc), LinearLayout.LayoutParams(dp(8f).toInt(), 1))
        header.addView(smallBtn("✕", uiRes.getString(R.string.cd_overlay_close)) { hideAnswer() })
        box.addView(header)

        val maxAnswerH = (sh * 0.55f).toInt().coerceAtLeast(dp(120f).toInt())
        val scroll = object : ScrollView(svc) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxAnswerH, MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            addView(TextView(svc).apply {
                this.text = text
                textSize = 16f * scale
                setTextColor(AppTheme.text)
                setLineSpacing(dp(3f), 1f)
                setPadding(0, dp(8f).toInt(), 0, dp(8f).toInt())
                textDirection = if (textRtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            })
        }
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f).toInt() })

        val followRow = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val input = EditText(svc).apply {
            hint = uiRes.getString(R.string.hint_follow_up)
            setHintTextColor(GraphitePalette.TEXT_SECONDARY)
            setTextColor(GraphitePalette.TEXT)
            textSize = 14f
            isSingleLine = true
            minHeight = dp(48f).toInt()
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(12f).toInt(), dp(8f).toInt())
            background = GradientDrawable().apply {
                setColor(GraphitePalette.BG)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
        }
        val sendBtn = TextView(svc).apply {
            this.text = uiRes.getString(R.string.btn_send)
            textSize = 13f
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(GraphitePalette.BG)
            setPadding(dp(14f).toInt(), dp(9f).toInt(), dp(14f).toInt(), dp(9f).toInt())
            background = GradientDrawable().apply { setColor(GraphitePalette.ACCENT); cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP) }
            setOnClickListener {
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) { hideAnswer(); onFollowUp(q) }
            }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) { sendBtn.performClick(); true } else false
        }
        followRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f).toInt() })
        followRow.addView(sendBtn)
        box.addView(followRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6f).toInt() })

        val params = WindowManager.LayoutParams(
            (sw * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = currentCardTopY(sh)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "PhoneDive answer"
        }
        input.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN && (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                runCatching { wm.updateViewLayout(box, params) }
                input.post { input.requestFocus() }
            }
            false
        }

        var startY = 0
        var downY = 0f
        header.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = ev.rawY; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.y = (startY + (ev.rawY - downY)).toInt().coerceIn(dp(24f).toInt(), sh - dp(160f).toInt())
                    runCatching { wm.updateViewLayout(box, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (ev.rawY - downY < -dp(64f)) hideAnswer()
                    true
                }
                else -> false
            }
        }
        runCatching {
            wm.addView(box, params)
            answerCard = box
            if (!GraphitePalette.isReducedMotion(svc)) {
                box.alpha = 0f
                box.translationY = -dp(16f)
                box.animate().alpha(1f).translationY(0f).setDuration(OverlayLayout.ENTER_MS).start()
            }
        }
    }

    private fun hideAnswerNow() {
        val v = answerCard
        answerCard = null
        safeRemove(v)
    }

    fun hideAnswer() = main.post { hideAnswerNow() }

    suspend fun closeAnswer(): Boolean = withContext(Dispatchers.Main) {
        val open = answerCard != null
        hideAnswerNow()
        open
    }

    // ---- Transient Multi-Option Choice Card ----

    fun showChoices(choice: ChoicePrompt, onSelect: (Int, String) -> Unit, onOther: () -> Unit) = main.post {
        hideChoicesNow()
        hideAnswerNow()
        hideErrorCardNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val rtl = Words.hasArabic(choice.question) || Strings.isRtl(svc.prefs.appLanguage)
        val scale = svc.prefs.textScaleFactor()
        val (sw, sh) = svc.screen.size()
        val options = choice.options.take(6)
        val total = options.size

        val box = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_overlay_choice_card)
            orientation = LinearLayout.VERTICAL
            val pad = dp(12f).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(AppTheme.card)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.border)
                cornerRadius = dp(OverlayLayout.CARD_CORNER_DP)
            }
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        val headerRow = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(TextView(svc).apply {
            text = choice.question
            textSize = 15f * scale
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.text)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        }, LinearLayout.LayoutParams(0, -2, 1f))
        headerRow.addView(TextView(svc).apply {
            text = "✕"
            contentDescription = uiRes.getString(R.string.cd_overlay_close)
            minWidth = dp(48f).toInt()
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(AppTheme.textSecondary)
            setOnClickListener { hideChoices(); onOther() }
        })
        box.addView(headerRow)

        val maxChoiceH = (sh * 0.60f).toInt().coerceAtLeast(dp(160f).toInt())
        val scroll = object : ScrollView(svc) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxChoiceH, MeasureSpec.AT_MOST))
            }
        }
        val list = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL }
        var picked = false
        options.forEachIndexed { idx, opt ->
            val btn = TextView(svc).apply {
                text = "${idx + 1}. $opt"
                contentDescription = uiRes.getString(R.string.cd_overlay_choice_item_fmt, idx + 1, total, opt)
                textSize = 15f * scale
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(AppTheme.text)
                minHeight = dp(48f).toInt()
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
                textDirection = if (Words.hasArabic(opt)) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
                background = GradientDrawable().apply {
                    setColor(AppTheme.bg)
                    setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.border)
                    cornerRadius = dp(14f)
                }
                setOnClickListener {
                    if (picked) return@setOnClickListener
                    picked = true
                    alpha = 0.55f
                    hapticTick(this, strong = false)
                    hideChoices()
                    onSelect(idx + 1, opt)
                }
            }
            list.addView(btn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f).toInt() })
        }
        val otherBtn = TextView(svc).apply {
            text = uiRes.getString(R.string.choice_other)
            textSize = 14f * scale
            setTextColor(AppTheme.accent)
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            setPadding(dp(12f).toInt(), dp(8f).toInt(), dp(12f).toInt(), dp(8f).toInt())
            background = GradientDrawable().apply {
                setColor(AppTheme.bg)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.accent)
                cornerRadius = dp(14f)
            }
            setOnClickListener {
                if (picked) return@setOnClickListener
                picked = true
                hapticTick(this, strong = false)
                hideChoices()
                onOther()
            }
        }
        list.addView(otherBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f).toInt() })
        scroll.addView(list)
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        val lp = WindowManager.LayoutParams(
            (sw * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = currentCardTopY(sh)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "PhoneDive choices"
        }
        runCatching {
            wm.addView(box, lp)
            choiceCard = box
        }
    }

    private fun hideChoicesNow() {
        val v = choiceCard
        choiceCard = null
        safeRemove(v)
    }

    fun hideChoices() = main.post { hideChoicesNow() }

    // ---- Transient Error Card (with automatic expiry) ----

    fun showErrorCard(message: String, actionLabel: String, onAction: () -> Unit) = main.post {
        hideErrorCardNow()
        hideAnswerNow()
        hideChoicesNow()
        val rtl = Words.hasArabic(message) || Strings.isRtl(svc.prefs.appLanguage)
        val scale = svc.prefs.textScaleFactor()
        val (sw, sh) = svc.screen.size()
        val box = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(14f).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(AppTheme.card)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.danger)
                cornerRadius = dp(OverlayLayout.ERROR_CORNER_DP)
            }
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        box.addView(TextView(svc).apply {
            text = message
            textSize = 14f * scale
            setTextColor(AppTheme.text)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f).toInt() })
        box.addView(TextView(svc).apply {
            text = actionLabel
            textSize = 13.5f * scale
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.onAccent)
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            setPadding(dp(12f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
            background = GradientDrawable().apply {
                setColor(AppTheme.danger)
                cornerRadius = dp(12f)
            }
            setOnClickListener { hideErrorCard(); onAction() }
        })
        val lp = WindowManager.LayoutParams(
            (sw * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = currentCardTopY(sh)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "PhoneDive error"
        }
        runCatching {
            wm.addView(box, lp)
            errorCard = box
            hapticTick(box, strong = true)
            val autoHide = Runnable { hideErrorCardNow() }
            errorAutoHide = autoHide
            main.postDelayed(autoHide, OverlayLayout.ERROR_AUTO_HIDE_MS)
        }
    }

    private fun hideErrorCardNow() {
        errorAutoHide?.let { main.removeCallbacks(it) }
        errorAutoHide = null
        val v = errorCard
        errorCard = null
        safeRemove(v)
    }

    fun hideErrorCard() = main.post { hideErrorCardNow() }

    // ---- Transient Inline Command & Mic-Mode Bar ----

    fun toggleCommandBar() = main.post { if (commandBar != null) hideCommandBarNow() else showCommandBarNow() }
    fun showCommandBar() = main.post { showCommandBarNow() }
    fun hideCommandBar() = main.post { hideCommandBarNow() }

    private fun hideCommandBarNow() {
        val v = commandBar
        commandBar = null
        safeRemove(v)
    }

    private fun showCommandBarNow() {
        hideCommandBarNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val uiRtl = Strings.isRtl(svc.prefs.appLanguage)
        val (sw, _) = svc.screen.size()
        val box = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_overlay_command_bar)
            orientation = LinearLayout.VERTICAL
            val pad = dp(14f).toInt()
            setPadding(pad, dp(12f).toInt(), pad, pad)
            background = GradientDrawable().apply {
                setColor(GraphitePalette.CARD)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
            layoutDirection = if (uiRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        val modes = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun modeChip(id: String, label: String): TextView {
            val active = svc.prefs.micMode == id
            return TextView(svc).apply {
                text = label
                textSize = 12f
                minHeight = dp(48f).toInt()
                gravity = Gravity.CENTER
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) GraphitePalette.BG else GraphitePalette.TEXT_SECONDARY)
                setPadding(dp(10f).toInt(), dp(6f).toInt(), dp(10f).toInt(), dp(6f).toInt())
                background = GradientDrawable().apply {
                    setColor(if (active) GraphitePalette.ACCENT else GraphitePalette.BG)
                    if (!active) setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
                    cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
                }
                setOnClickListener {
                    svc.prefs.micMode = id
                    svc.applySettings()
                    hideCommandBarNow()
                    agentText(when (id) {
                        "smart" -> uiRes.getString(R.string.overlay_mode_smart)
                        "wake" -> uiRes.getString(R.string.overlay_mode_wake)
                        "live" -> uiRes.getString(R.string.overlay_mode_live)
                        else -> uiRes.getString(R.string.overlay_mode_type)
                    }, 1600)
                }
            }
        }
        modes.addView(modeChip("smart", uiRes.getString(R.string.overlay_chip_smart)))
        modes.addView(View(svc), LinearLayout.LayoutParams(dp(6f).toInt(), 1))
        modes.addView(modeChip("wake", uiRes.getString(R.string.overlay_chip_wake)))
        modes.addView(View(svc), LinearLayout.LayoutParams(dp(6f).toInt(), 1))
        modes.addView(modeChip("live", uiRes.getString(R.string.overlay_chip_live)))
        modes.addView(View(svc), LinearLayout.LayoutParams(dp(6f).toInt(), 1))
        modes.addView(modeChip("type", uiRes.getString(R.string.overlay_chip_type)))
        modes.addView(View(svc), LinearLayout.LayoutParams(0, 1, 1f))
        modes.addView(TextView(svc).apply {
            text = "✕"
            contentDescription = uiRes.getString(R.string.cd_overlay_close)
            minHeight = dp(48f).toInt()
            minWidth = dp(48f).toInt()
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(GraphitePalette.TEXT_SECONDARY)
            setPadding(dp(8f).toInt(), dp(4f).toInt(), dp(4f).toInt(), dp(4f).toInt())
            setOnClickListener { hideCommandBarNow() }
        })
        box.addView(modes)

        val row = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(svc).apply {
            hint = uiRes.getString(R.string.hint_type_command)
            setHintTextColor(GraphitePalette.TEXT_SECONDARY)
            setTextColor(GraphitePalette.TEXT)
            textSize = 15f
            isSingleLine = true
            minHeight = dp(48f).toInt()
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(12f).toInt(), dp(10f).toInt(), dp(12f).toInt(), dp(10f).toInt())
            background = GradientDrawable().apply {
                setColor(GraphitePalette.BG)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.BORDER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
        }
        val goBtn = TextView(svc).apply {
            text = uiRes.getString(R.string.btn_run)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(GraphitePalette.BG)
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            setPadding(dp(16f).toInt(), dp(10f).toInt(), dp(16f).toInt(), dp(10f).toInt())
            background = GradientDrawable().apply { setColor(GraphitePalette.ACCENT); cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP) }
            setOnClickListener {
                val cmd = input.text.toString().trim()
                hideCommandBarNow()
                if (cmd.isNotEmpty()) svc.agent.handle(cmd)
            }
        }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE) { goBtn.performClick(); true } else false
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f).toInt() })
        row.addView(goBtn)
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f).toInt() })

        val params = WindowManager.LayoutParams(
            (sw * 0.94f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(90f).toInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            title = "PhoneDive command bar"
        }
        runCatching { wm.addView(box, params); commandBar = box; input.requestFocus() }
    }

    // ---- Confirm Card (Explicit Manual User Approval Only — 400ms mis-tap guard) ----

    fun showConfirm(question: String, yes: String, no: String) = main.post {
        hideConfirmNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val rtl = Words.hasArabic(question) || Strings.isRtl(svc.prefs.appLanguage)
        val box = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_overlay_confirm_card)
            orientation = LinearLayout.VERTICAL
            val pad = dp(16f).toInt()
            setPadding(pad, pad, pad, dp(12f).toInt())
            background = GradientDrawable().apply {
                setColor(GraphitePalette.CARD)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.DANGER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        box.addView(TextView(svc).apply {
            text = question
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(GraphitePalette.TEXT)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        })
        box.addView(TextView(svc).apply {
            text = uiRes.getString(R.string.confirm_say_yes_no)
            textSize = 12.5f
            setTextColor(GraphitePalette.DANGER)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            setPadding(0, dp(4f).toInt(), 0, 0)
        })

        val row = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun button(label: String, color: Int, answer: Boolean) = Button(svc).apply {
            text = label
            contentDescription = label
            isAllCaps = false
            textSize = 14.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(GraphitePalette.BG)
            minimumHeight = dp(48f).toInt()
            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP) }
            isEnabled = false
            alpha = 0.65f
            postDelayed({ isEnabled = true; alpha = 1f }, 400L)
            setOnClickListener { hideConfirm(); svc.agent.confirmTapped(answer) }
        }
        row.addView(
            button(no, GraphitePalette.DANGER, false),
            LinearLayout.LayoutParams(0, dp(48f).toInt(), 1f).apply { marginEnd = dp(10f).toInt() }
        )
        row.addView(
            button(yes, GraphitePalette.ACCENT, true),
            LinearLayout.LayoutParams(0, dp(48f).toInt(), 1f)
        )
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12f).toInt() })
        val p = WindowManager.LayoutParams(
            (svc.screen.size().first * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(120f).toInt(); title = "PhoneDive confirm" }
        runCatching {
            wm.addView(box, p)
            confirmCard = box
            hapticTick(box, strong = true)
        }
    }

    private fun hideConfirmNow() {
        val v = confirmCard
        confirmCard = null
        safeRemove(v)
    }

    fun hideConfirm() = main.post { hideConfirmNow() }

    suspend fun <T> hiddenWhile(block: suspend () -> T): T {
        if (!shown) return block()
        canvasView.visibility = View.INVISIBLE
        delay(34)
        try {
            return block()
        } finally {
            canvasView.visibility = View.VISIBLE
        }
    }

    suspend fun passThrough(on: Boolean, x: Float = -1f, y: Float = -1f) {
        // No persistent floating pill exists in PhoneDive 4.0; touches pass directly to apps.
    }

    // ---- State & Visual Dispatch ----

    private fun updateKeepScreenOn(state: AgentState) {
        if (!shown) return
        val keepOn = state == AgentState.THINKING || state == AgentState.ACTING ||
            state == AgentState.WAITING || state == AgentState.RECORDING || state == AgentState.FINISHING
        val lp = canvasView.layoutParams as? WindowManager.LayoutParams ?: return
        val current = (lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        if (current == keepOn) return
        lp.flags = if (keepOn) lp.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        else lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        runCatching { wm.updateViewLayout(canvasView, lp) }
    }

    private var lastChange = 0L
    private var pending: AgentState? = null
    private val applyPending = Runnable {
        pending?.let {
            val prev = currentState
            pending = null
            currentState = it
            lastChange = SystemClock.uptimeMillis()
            updateKeepScreenOn(it)
            if (it != prev && (it == AgentState.LISTENING || it == AgentState.DONE)) {
                hapticTick(canvasView, strong = false)
            }
            if (it.labelRes != 0) {
                val res = Strings.of(svc, svc.prefs)
                VoiceService.updateSessionNotification(
                    svc,
                    res.getString(R.string.notif_listening_title),
                    res.getString(it.labelRes),
                )
            }
        }
    }

    fun state(s: AgentState) = main.post {
        if ((pending ?: currentState) == s) return@post
        pending = s
        main.removeCallbacks(applyPending)
        val wait = lastChange + MIN_DWELL_MS - SystemClock.uptimeMillis()
        if (wait <= 0) applyPending.run() else main.postDelayed(applyPending, wait)
    }

    val state get() = pending ?: currentState

    fun detail(text: String?) = main.post {
        if (pending == null && currentState == AgentState.ACTING && !text.isNullOrBlank()) {
            val res = Strings.of(svc, svc.prefs)
            VoiceService.updateSessionNotification(
                svc,
                res.getString(R.string.notif_listening_title),
                text.take(40),
            )
        }
    }

    fun level(rms: Float) {
        // No permanent floating pill meter in PhoneDive 4.0.
    }

    fun cursorTo(x: Float, y: Float, press: Boolean = false) = main.post { canvasView.flyTo(x, y, press) }
    fun ripple(x: Float, y: Float) = main.post { canvasView.ripple(x, y) }
    fun mark(x: Float, y: Float, label: String?) = main.post { canvasView.mark(x, y, label) }
    fun box(rect: Rect, label: String?) = main.post { canvasView.box(rect, label) }
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, label: String?) = main.post { canvasView.arrow(x1, y1, x2, y2, label) }
    fun inkStroke(colorName: String, widthDp: Float, pts: FloatArray) = main.post { canvasView.ink(colorName, widthDp, pts) }
    fun clearMarks() = main.post { canvasView.clearMarks() }
    fun userText(text: String) = main.post { canvasView.bubble(text, user = true, holdMs = 3600) }
    fun agentText(text: String, holdMs: Long = 5500) = main.post { canvasView.bubble(text, user = false, holdMs = holdMs) }

    // ---- Full-Screen Touch-Transparent Canvas (Pointer, Boxes, Arrows, Ink, Status Bubble) ----

    private data class ArrowMark(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val label: String?)
    private data class BoxMark(val rect: Rect, val label: String?)
    private data class InkMark(val path: Path, val color: Int, val widthPx: Float)

    private inner class CanvasView(context: Context) : View(context) {
        private var cx = -1f
        private var cy = -1f
        private var cursorAlpha = 0f
        private var cursorScale = 1f
        private var lastMove = 0L
        private val cursorBitmap: Bitmap? = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_cursor_calm)
        }.getOrNull()
        private val cursorW = dp(CURSOR_W_DP)
        private val cursorH = dp(CURSOR_W_DP * CURSOR_ASPECT)
        private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val cursorDest = RectF()
        private val ripples = ArrayList<Triple<Float, Float, Long>>()
        private val marks = ArrayList<Triple<Float, Float, String?>>()
        private val boxes = ArrayList<BoxMark>()
        private val arrows = ArrayList<ArrowMark>()
        private val inks = ArrayList<InkMark>()
        private var bubbleText: String? = null
        private var bubbleUser = false
        private var bubbleUntil = 0L
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(15f); color = GraphitePalette.TEXT }
        private val offset = IntArray(2)
        private var animator: ValueAnimator? = null
        private var pressAnim: ValueAnimator? = null
        private val fadeCursor = Runnable { invalidate() }

        fun reset() {
            animator?.cancel()
            pressAnim?.cancel()
            removeCallbacks(fadeCursor)
            cx = -1f
            cursorAlpha = 0f
            cursorScale = 1f
            ripples.clear()
            marks.clear()
            boxes.clear()
            arrows.clear()
            inks.clear()
            bubbleText = null
        }

        fun flyTo(x: Float, y: Float, press: Boolean) {
            animator?.cancel()
            removeCallbacks(fadeCursor)
            val dur = GraphitePalette.motionDurationMs(context)
            val hadPos = cx >= 0f
            if (!hadPos || dur <= 0L) {
                cx = x
                cy = y
            } else {
                val sx = cx
                val sy = cy
                val dx = x - sx
                val dy = y - sy
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = dur
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        val f = it.animatedFraction
                        cx = sx + dx * f
                        cy = sy + dy * f
                        invalidate()
                    }
                    start()
                }
            }
            cursorAlpha = 1f
            lastMove = SystemClock.uptimeMillis()
            if (press && dur > 0L) {
                pressAnim?.cancel()
                pressAnim = ValueAnimator.ofFloat(0.90f, 1.0f).apply {
                    duration = dur
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { cursorScale = it.animatedValue as Float; invalidate() }
                    start()
                }
            } else {
                cursorScale = 1f
            }
            invalidate()
            postDelayed(fadeCursor, CURSOR_IDLE_MS + 30L)
        }

        fun ripple(x: Float, y: Float) { ripples += Triple(x, y, SystemClock.uptimeMillis()); invalidate() }
        fun mark(x: Float, y: Float, label: String?) { marks += Triple(x, y, label); invalidate() }
        fun box(rect: Rect, label: String?) { boxes += BoxMark(Rect(rect), label); invalidate() }
        fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, label: String?) { arrows += ArrowMark(x1, y1, x2, y2, label); invalidate() }

        fun ink(colorName: String, widthDp: Float, pts: FloatArray) {
            val path = Path().apply {
                moveTo(pts[0], pts[1])
                var i = 2
                while (i + 1 < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
            }
            inks += InkMark(path, parseInkColor(colorName), dp(widthDp))
            invalidate()
        }

        fun clearMarks() { marks.clear(); boxes.clear(); arrows.clear(); inks.clear(); invalidate() }

        fun bubble(s: String, user: Boolean, holdMs: Long) {
            bubbleText = s
            bubbleUser = user
            bubbleUntil = SystemClock.uptimeMillis() + holdMs
            invalidate()
        }

        private fun parseInkColor(name: String): Int = when (name.lowercase()) {
            "red", "danger" -> GraphitePalette.DANGER
            "white", "text" -> GraphitePalette.TEXT
            "black", "ink", "bg" -> GraphitePalette.BG
            else -> GraphitePalette.ACCENT
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(offset)
            canvas.translate(-offset[0].toFloat(), -offset[1].toFloat())
            val now = SystemClock.uptimeMillis()
            var again = false

            for (ink in inks) {
                stroke.color = if (ink.color == GraphitePalette.BG) GraphitePalette.TEXT else GraphitePalette.BG
                stroke.strokeWidth = ink.widthPx + dp(2f)
                canvas.drawPath(ink.path, stroke)
                stroke.color = ink.color
                stroke.strokeWidth = ink.widthPx
                canvas.drawPath(ink.path, stroke)
            }

            for (b in boxes) {
                val rf = RectF(b.rect)
                stroke.color = GraphitePalette.ACCENT
                stroke.strokeWidth = dp(2f)
                canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
                b.label?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, rf.centerX(), rf.top - dp(16f)) }
            }

            for (a in arrows) {
                val angle = atan2((a.y2 - a.y1).toDouble(), (a.x2 - a.x1).toDouble())
                val head = dp(16f)
                val p = Path().apply {
                    moveTo(a.x1, a.y1)
                    lineTo(a.x2, a.y2)
                    moveTo(a.x2, a.y2)
                    lineTo((a.x2 - head * cos(angle - 0.5)).toFloat(), (a.y2 - head * sin(angle - 0.5)).toFloat())
                    moveTo(a.x2, a.y2)
                    lineTo((a.x2 - head * cos(angle + 0.5)).toFloat(), (a.y2 - head * sin(angle + 0.5)).toFloat())
                }
                stroke.color = GraphitePalette.BG
                stroke.strokeWidth = dp(5f)
                canvas.drawPath(p, stroke)
                stroke.color = GraphitePalette.ACCENT
                stroke.strokeWidth = dp(2.5f)
                canvas.drawPath(p, stroke)
                a.label?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, (a.x1 + a.x2) / 2f, (a.y1 + a.y2) / 2f - dp(18f)) }
            }

            for (m in marks) {
                stroke.color = GraphitePalette.BG
                stroke.strokeWidth = dp(5f)
                canvas.drawCircle(m.first, m.second, dp(32f), stroke)
                stroke.color = GraphitePalette.ACCENT
                stroke.strokeWidth = dp(2.5f)
                canvas.drawCircle(m.first, m.second, dp(32f), stroke)
                m.third?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, m.first, m.second + dp(52f)) }
            }

            val rippleDur = GraphitePalette.motionDurationMs(context).coerceAtLeast(1L)
            if (GraphitePalette.isReducedMotion(context)) {
                ripples.clear()
            } else {
                ripples.removeAll { now - it.third > rippleDur }
                for (r in ripples) {
                    val t = ((now - r.third) / rippleDur.toFloat()).coerceIn(0f, 1f)
                    val rad = dp(8f) + dp(20f) * t
                    val alpha = (170 * (1f - t)).toInt()
                    stroke.color = Color.argb(
                        alpha,
                        Color.red(GraphitePalette.ACCENT),
                        Color.green(GraphitePalette.ACCENT),
                        Color.blue(GraphitePalette.ACCENT),
                    )
                    stroke.strokeWidth = dp(2f)
                    canvas.drawCircle(r.first, r.second, rad, stroke)
                    again = true
                }
            }

            if (cx >= 0 && cursorAlpha > 0f) {
                if (now - lastMove > CURSOR_IDLE_MS) cursorAlpha = (cursorAlpha - 0.08f).coerceAtLeast(0f)
                val flipX = if (width > 0 && cx + cursorW > width - dp(4f)) -1f else 1f
                val flipY = if (height > 0 && cy + cursorH > height - dp(4f)) -1f else 1f
                val a = (255 * cursorAlpha).toInt()
                val bmp = cursorBitmap
                canvas.save()
                canvas.translate(cx, cy)
                canvas.scale(flipX * cursorScale, flipY * cursorScale)
                if (bmp != null) {
                    cursorDest.set(
                        -cursorW * CURSOR_TIP_X,
                        -cursorH * CURSOR_TIP_Y,
                        cursorW * (1f - CURSOR_TIP_X),
                        cursorH * (1f - CURSOR_TIP_Y),
                    )
                    cursorPaint.alpha = a
                    canvas.drawBitmap(bmp, null, cursorDest, cursorPaint)
                } else {
                    val ptr = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(dp(6f), dp(20f))
                        lineTo(dp(10.5f), dp(12f))
                        lineTo(dp(19.5f), dp(8f))
                        close()
                    }
                    stroke.color = Color.argb(a, Color.red(GraphitePalette.BG), Color.green(GraphitePalette.BG), Color.blue(GraphitePalette.BG))
                    stroke.strokeWidth = dp(2.4f)
                    canvas.drawPath(ptr, stroke)
                    fill.color = Color.argb(a, Color.red(GraphitePalette.TEXT), Color.green(GraphitePalette.TEXT), Color.blue(GraphitePalette.TEXT))
                    canvas.drawPath(ptr, fill)
                }
                canvas.restore()
                if (now - lastMove > CURSOR_IDLE_MS && cursorAlpha > 0f) again = true
            }

            val b = bubbleText
            if (b != null && now < bubbleUntil) {
                val maxW = (width * 0.86f).toInt()
                text.color = if (bubbleUser) GraphitePalette.TEXT_SECONDARY else GraphitePalette.TEXT
                val layout = StaticLayout.Builder.obtain(b, 0, b.length, text, maxW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(4)
                    .setEllipsize(TextUtils.TruncateAt.END).build()
                var lw = 0f
                for (i in 0 until layout.lineCount) lw = maxOf(lw, layout.getLineWidth(i))
                val pad = dp(14f)
                val left = (width - lw) / 2f - pad + offset[0]
                val top = dp(64f)
                val rf = RectF(left, top, left + lw + pad * 2, top + layout.height + pad * 2)
                fill.color = GraphitePalette.CARD
                canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), fill)
                stroke.color = GraphitePalette.BORDER
                stroke.strokeWidth = maxOf(1f, dp(GraphitePalette.BORDER_DP))
                canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
                canvas.save()
                canvas.translate(left + pad - (maxW - lw).let { if (layout.getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT) it else 0f }, top + pad)
                layout.draw(canvas)
                canvas.restore()
                postInvalidateDelayed(bubbleUntil - now)
            }

            if (again) postInvalidateOnAnimation()
        }

        private fun pillLabel(canvas: Canvas, s: String, x: Float, y: Float) {
            val w = text.measureText(s)
            val pad = dp(9f)
            val clampedX = x.coerceIn(w / 2 + pad + dp(8f), width - w / 2 - pad - dp(8f))
            val clampedY = y.coerceIn(dp(60f), height - dp(40f))
            val rf = RectF(clampedX - w / 2 - pad, clampedY - dp(14f), clampedX + w / 2 + pad, clampedY + dp(10f))
            fill.color = GraphitePalette.CARD
            canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), fill)
            stroke.color = GraphitePalette.BORDER
            stroke.strokeWidth = maxOf(1f, dp(GraphitePalette.BORDER_DP))
            canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
            text.color = GraphitePalette.TEXT
            canvas.drawText(s, clampedX - w / 2, clampedY + dp(4f), text)
        }
    }

    private companion object {
        const val MIN_DWELL_MS = 280L
        const val CURSOR_W_DP = GraphitePalette.CURSOR_W_DP
        const val CURSOR_ASPECT = GraphitePalette.CURSOR_ASPECT
        const val CURSOR_TIP_X = GraphitePalette.CURSOR_TIP_X
        const val CURSOR_TIP_Y = GraphitePalette.CURSOR_TIP_Y
        const val CURSOR_IDLE_MS = 4500L
    }
}
