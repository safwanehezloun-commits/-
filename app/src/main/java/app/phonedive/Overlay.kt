package app.phonedive

import android.animation.ArgbEvaluator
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Minimal, clear pill states — IDLE and WAKE collapse into a sleek 44dp orb with zero text clutter. */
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
 * Pure JVM-testable Floating Island geometry for realme P1 Pro 5G punch-hole DisplayCutout
 * and PhoneDive 3.0 Section 2/3 specs.
 */
object IslandGeometry {
    const val HEIGHT_DP = 36f
    const val CORNER_DP = 18f
    const val TOP_MARGIN_DP = 6f
    const val CARD_GAP_DP = 8f
    const val ENTER_MS = 180L
    const val EXIT_MS = 140L
    const val MORPH_MS = 160L
    const val ISLAND_BG = 0xFF000000.toInt()
    const val CARD_CORNER_DP = 22f
    const val ERROR_CORNER_DP = 18f

    /** Target width in dp for each island state (0f = hidden when idle/wake). */
    fun widthDp(state: AgentState): Float = when (state) {
        AgentState.IDLE, AgentState.WAKE -> 0f
        AgentState.LISTENING, AgentState.FOLLOW_UP, AgentState.HEARING -> 200f
        AgentState.THINKING, AgentState.FINISHING, AgentState.WAITING, AgentState.DONE -> 180f
        AgentState.ACTING, AgentState.RECORDING -> 260f
    }

    /** Computes the Floating Island top Y coordinate in px based on user position preference & DisplayCutout. */
    fun anchorY(position: String, screenH: Int, cutoutTopPx: Int, cutoutBottomPx: Int, density: Float): Int {
        val hPx = (HEIGHT_DP * density).toInt()
        val topMargin = (TOP_MARGIN_DP * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        return when (position) {
            "below" -> {
                val base = if (cutoutBottomPx > 0) cutoutBottomPx else topMargin + hPx
                (base + gap).coerceAtMost((screenH - hPx - gap).coerceAtLeast(0))
            }
            "bottom" -> (screenH - hPx - (72f * density).toInt()).coerceAtLeast(topMargin)
            else -> { // "cutout": center vertically around the realme P1 Pro 5G front camera cutout
                if (cutoutBottomPx > cutoutTopPx) {
                    val cutoutCenter = (cutoutTopPx + cutoutBottomPx) / 2
                    (cutoutCenter - hPx / 2).coerceAtLeast(topMargin / 2)
                } else {
                    topMargin
                }
            }
        }
    }

    /** Computes the top Y anchor for cards (Answer / Choice / Error) positioned 8dp below the island. */
    fun cardTopY(position: String, screenH: Int, cutoutTopPx: Int, cutoutBottomPx: Int, density: Float): Int {
        val islandY = anchorY(position, screenH, cutoutTopPx, cutoutBottomPx, density)
        val hPx = (HEIGHT_DP * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        return if (position == "bottom") {
            (cutoutBottomPx.takeIf { it > 0 } ?: (TOP_MARGIN_DP * density).toInt()) + gap
        } else {
            (islandY + hPx + gap).coerceAtMost((screenH / 2).coerceAtLeast(gap))
        }
    }

    /** Pure JVM-testable Floating Island gesture types. */
    enum class IslandGesture { TAP, LONG_PRESS, SWIPE_UP, SWIPE_LEFT, NONE }

    /** Classifies a touch release/move on the realme P1 Pro 5G Floating Island capsule. */
    fun classifyGesture(
        dxLeftPx: Float,
        dyDownPx: Float,
        heldMs: Long,
        swipeUpThresholdPx: Float,
        swipeLeftThresholdPx: Float = swipeUpThresholdPx * 1.2f,
        longPressMs: Long = 520L,
    ): IslandGesture {
        val absDx = kotlin.math.abs(dxLeftPx)
        val absDy = kotlin.math.abs(dyDownPx)
        return when {
            dyDownPx <= -swipeUpThresholdPx && absDy >= absDx * 1.15f -> IslandGesture.SWIPE_UP
            dxLeftPx >= swipeLeftThresholdPx && absDx > absDy * 1.4f -> IslandGesture.SWIPE_LEFT
            heldMs >= longPressMs && absDx < swipeUpThresholdPx && absDy < swipeUpThresholdPx -> IslandGesture.LONG_PRESS
            absDx < swipeUpThresholdPx * 0.6f && absDy < swipeUpThresholdPx * 0.6f -> IslandGesture.TAP
            else -> IslandGesture.NONE
        }
    }
}

/**
 * Skydive-grade accessibility overlay suite (zero "draw over other apps" permission needed):
 * 1. Full-screen touch-transparent Canvas: expressive edge-flipping cursor, tap ripples, rings, boxes, arrows,
 *    contrast-rimmed vector ink strokes, status bubble, and silky-smooth non-resizing capsule pill.
 * 2. Fixed-size Pill Touch Target: tap to talk/stop, swipe-left for inline Command/Mode bar, drag vertically, long-press to end.
 * 3. Smart Anchored Movable Answer Card with Follow-up, Copy & Neural Speak.
 * 4. Inline Quick Command & Mic Mode Bar (type or switch Smart PTT / Live / Silent over any app).
 * 5. Risky-Action Confirm Card with Yes/No buttons.
 */
class Overlay(private val svc: AgentService) {
    private val wm = svc.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val density = svc.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val canvasView = CanvasView(svc)
    private val pill = PillView(svc)
    private var shown = false
    private var pillParams: WindowManager.LayoutParams? = null
    private var confirmCard: View? = null
    private var confirmAnimator: ValueAnimator? = null
    private var confirmTick: Runnable? = null
    private var answerCard: View? = null
    private var choiceCard: View? = null
    private var errorCard: View? = null
    private var quickActionsCard: View? = null
    private var islandDismissed = false
    private var commandBar: View? = null
    private var endPill: View? = null

    /** Reads the active top DisplayCutout bounds (e.g., realme P1 Pro 5G punch-hole camera). */
    private fun cutoutBounds(): Rect? {
        val insets = runCatching {
            wm.currentWindowMetrics.windowInsets.displayCutout
        }.getOrNull() ?: runCatching {
            canvasView.rootWindowInsets?.displayCutout
        }.getOrNull() ?: return null
        val rects = insets.boundingRects
        return rects.minByOrNull { it.top } ?: Rect(0, 0, 0, insets.safeInsetTop)
    }

    private fun currentIslandY(screenH: Int): Int {
        val cut = cutoutBounds()
        return IslandGeometry.anchorY(
            position = svc.prefs.islandPosition,
            screenH = screenH,
            cutoutTopPx = cut?.top ?: 0,
            cutoutBottomPx = cut?.bottom ?: 0,
            density = density,
        )
    }

    private fun currentCardTopY(screenH: Int): Int {
        val cut = cutoutBounds()
        return IslandGeometry.cardTopY(
            position = svc.prefs.islandPosition,
            screenH = screenH,
            cutoutTopPx = cut?.top ?: 0,
            cutoutBottomPx = cut?.bottom ?: 0,
            density = density,
        )
    }

    /** Enforces PhoneDive 3.0 E10: single visible agent surface at all times. */
    private fun syncIslandVisibility() {
        if (!shown) return
        val cardOpen = answerCard != null || choiceCard != null || confirmCard != null || errorCard != null || quickActionsCard != null
        val shouldShow = !islandDismissed && !cardOpen && IslandGeometry.widthDp(pill.state) > 0f
        if (shouldShow) {
            if (pill.visibility != View.VISIBLE) {
                pill.translationY = -dp(10f)
                pill.alpha = 0f
                pill.visibility = View.VISIBLE
                val dur = if (GraphitePalette.isReducedMotion(svc)) 0L else IslandGeometry.ENTER_MS
                pill.animate().translationY(0f).alpha(1f).setDuration(dur).setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
            pillParams?.let { p ->
                val (_, sh) = svc.screen.size()
                val newY = currentIslandY(sh)
                if (p.y != newY) {
                    p.y = newY
                    runCatching { wm.updateViewLayout(pill, p) }
                }
            }
        } else {
            pill.visibility = View.INVISIBLE
            pill.translationY = 0f
            pill.alpha = 1f
        }
        canvasView.invalidate()
    }

    fun refreshIslandLayout() = main.post { syncIslandVisibility() }

    private fun hapticTick(view: View? = null, strong: Boolean = false) {
        val target = view ?: pill
        val code = if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK
        runCatching { target.performHapticFeedback(code) }
    }

    fun show() {
        if (shown) return
        shown = true
        dismissEndPill()
        canvasView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        pill.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        pill.contentDescription = Strings.of(svc, svc.prefs).getString(R.string.cd_overlay_island)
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
        wm.addView(canvasView, full)
        val (_, h) = svc.screen.size()
        pillParams = WindowManager.LayoutParams(
            dp(260f).toInt(), dp(IslandGeometry.HEIGHT_DP).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = currentIslandY(h)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "PhoneDive island"
        }
        wm.addView(pill, pillParams)
        syncIslandVisibility()
    }

    fun hide() {
        if (!shown) return
        shown = false
        runCatching { wm.removeView(canvasView) }
        runCatching { wm.removeView(pill) }
        hideConfirm()
        hideAnswer()
        hideChoices()
        hideErrorCard()
        hideQuickActions()
        hideCommandBar()
        canvasView.reset()
    }

    /** Non-interactive 5-second session-end pill that outlives VoiceService (Joyride pattern). */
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
            y = dp(42f).toInt()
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
        runCatching { if (view.parent != null) wm.removeViewImmediate(view) }
    }

    // ---- Smart Anchored Movable Answer Card (ported from Freedive AnswerPlacement + AnswerOverlay) ----

    @SuppressLint("ClickableViewAccessibility")
    fun showAnswer(text: String, anchorBounds: Rect? = null, onFollowUp: (String) -> Unit) = main.post {
        islandDismissed = false
        hideAnswerNow()
        hideChoicesNow()
        hideErrorCardNow()
        hideQuickActionsNow()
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
                cornerRadius = dp(IslandGeometry.CARD_CORNER_DP)
            }
            layoutDirection = if (uiRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        // Minimal draggable header with hairline grab pill + Copy / Speak / Close.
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

        // Scrollable answer body capped at 55% of screen height (E01) so follow-up input stays visible.
        val maxAnswerH = (sh * 0.55f).toInt().coerceAtLeast(dp(120f).toInt())
        val scroll = object : ScrollView(svc) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = View.MeasureSpec.makeMeasureSpec(maxAnswerH, View.MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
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
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(4f).toInt()
        })

        // Inline follow-up row.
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

        // Start non-focusable (E07) so Back still works in the underlying app; unlock focus when tapping input.
        val placeAtTop = anchorBounds == null || anchorBounds.centerY() > sh / 2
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

        // Swipe up on header to dismiss, or drag vertically to reposition.
        var startY = 0; var downY = 0f
        header.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = ev.rawY; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.y = (startY + (ev.rawY - downY)).toInt().coerceIn(dp(24f).toInt(), sh - dp(160f).toInt())
                    runCatching { wm.updateViewLayout(box, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (ev.rawY - downY < -dp(64f)) { hideAnswer() }
                    true
                }
                else -> false
            }
        }
        runCatching {
            wm.addView(box, params)
            answerCard = box
            syncIslandVisibility()
            if (!GraphitePalette.isReducedMotion(svc)) {
                box.alpha = 0f
                box.translationY = -dp(16f)
                box.animate().alpha(1f).translationY(0f).setDuration(IslandGeometry.ENTER_MS).start()
            }
        }
    }

    private fun hideAnswerNow() {
        answerCard?.let { runCatching { wm.removeView(it) } }
        answerCard = null
        syncIslandVisibility()
    }

    fun hideAnswer() = main.post { hideAnswerNow() }

    /** The card takes the focus from the app below it. Returns true when a card was open. */
    suspend fun closeAnswer(): Boolean = withContext(Dispatchers.Main) {
        val open = answerCard != null
        hideAnswerNow()
        open
    }

    // ---- Multi-Option Choice Card (E03 / PhoneDive 3.0 Section 4) ----

    fun showChoices(choice: ChoicePrompt, onSelect: (Int, String) -> Unit, onOther: () -> Unit) = main.post {
        islandDismissed = false
        hideChoicesNow()
        hideAnswerNow()
        hideErrorCardNow()
        hideQuickActionsNow()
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
                cornerRadius = dp(IslandGeometry.CARD_CORNER_DP)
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
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(maxChoiceH, View.MeasureSpec.AT_MOST))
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
            syncIslandVisibility()
        }
    }

    private fun hideChoicesNow() {
        choiceCard?.let { runCatching { wm.removeView(it) } }
        choiceCard = null
        syncIslandVisibility()
    }

    fun hideChoices() = main.post { hideChoicesNow() }

    // ---- Compact Error Card (PhoneDive 3.0 Section 3) ----

    fun showErrorCard(message: String, actionLabel: String, onAction: () -> Unit) = main.post {
        islandDismissed = false
        hideErrorCardNow()
        hideAnswerNow()
        hideChoicesNow()
        hideQuickActionsNow()
        val uiRes = Strings.of(svc, svc.prefs)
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
                cornerRadius = dp(IslandGeometry.ERROR_CORNER_DP)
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
            syncIslandVisibility()
        }
    }

    private fun hideErrorCardNow() {
        errorCard?.let { runCatching { wm.removeView(it) } }
        errorCard = null
        syncIslandVisibility()
    }

    fun hideErrorCard() = main.post { hideErrorCardNow() }

    // ---- Inline Command & Mic-Mode Bar (swipe pill left OR tap pill in Silent Type mode) ----

    // ---- Floating Island Quick Actions Card (Tap on Island) ----

    fun toggleQuickActions() = main.post {
        if (quickActionsCard != null) hideQuickActionsNow() else showQuickActionsNow()
    }

    fun hideQuickActions() = main.post { hideQuickActionsNow() }

    private fun hideQuickActionsNow() {
        val card = quickActionsCard ?: return
        quickActionsCard = null
        val dur = if (GraphitePalette.isReducedMotion(svc)) 0L else IslandGeometry.EXIT_MS
        if (dur <= 0L) {
            runCatching { wm.removeView(card) }
            syncIslandVisibility()
        } else {
            card.animate().alpha(0f).translationY(-dp(8f)).setDuration(dur).withEndAction {
                runCatching { wm.removeView(card) }
                syncIslandVisibility()
            }.start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showQuickActionsNow() {
        hideQuickActionsNow()
        hideAnswerNow()
        hideChoicesNow()
        hideErrorCardNow()
        hideCommandBarNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val uiRtl = Strings.isRtl(svc.prefs.appLanguage)
        val (_, sh) = svc.screen.size()
        val listening = svc.voice.listening || svc.agent.liveClient?.micStreaming == true
        val busy = svc.agent.busy || svc.agent.waiting

        val row = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_island_quick_actions)
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(8f).toInt()
            setPadding(pad, pad, pad, pad)
            layoutDirection = if (uiRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            background = GradientDrawable().apply {
                setColor(IslandGeometry.ISLAND_BG)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.border)
                cornerRadius = dp(IslandGeometry.CARD_CORNER_DP)
            }
        }

        fun actionPill(label: String, textColor: Int, bgColor: Int = AppTheme.card, onClick: () -> Unit) = TextView(svc).apply {
            text = label
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
            minHeight = dp(48f).toInt()
            gravity = Gravity.CENTER
            setPadding(dp(12f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
            background = GradientDrawable().apply {
                setColor(bgColor)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), AppTheme.border)
                cornerRadius = dp(16f)
            }
            setOnClickListener {
                hapticTick(this, strong = false)
                onClick()
            }
        }

        val micLabel = uiRes.getString(if (listening) R.string.island_action_pause else R.string.island_action_resume)
        row.addView(actionPill(micLabel, GraphitePalette.TEXT) {
            hideQuickActionsNow()
            svc.agent.pillTapped()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6f).toInt() })

        row.addView(actionPill(uiRes.getString(R.string.island_action_type), GraphitePalette.TEXT) {
            hideQuickActionsNow()
            showCommandBarNow()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6f).toInt() })

        row.addView(actionPill(
            uiRes.getString(R.string.island_action_stop),
            if (busy) GraphitePalette.BG else GraphitePalette.DANGER,
            if (busy) GraphitePalette.DANGER else AppTheme.card,
        ) {
            hideQuickActionsNow()
            svc.agent.stopTask(spoken = false)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6f).toInt() })

        row.addView(actionPill(uiRes.getString(R.string.island_action_hide), GraphitePalette.TEXT_SECONDARY) {
            islandDismissed = true
            hideQuickActionsNow()
        }, LinearLayout.LayoutParams(0, -2, 1f))

        val (sw, _) = svc.screen.size()
        val lp = WindowManager.LayoutParams(
            (sw * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = currentCardTopY(sh)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "PhoneDive quick actions"
        }
        row.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                hideQuickActionsNow()
                true
            } else false
        }
        row.alpha = 0f
        row.translationY = -dp(10f)
        runCatching {
            wm.addView(row, lp)
            quickActionsCard = row
            syncIslandVisibility()
            val dur = if (GraphitePalette.isReducedMotion(svc)) 0L else IslandGeometry.ENTER_MS
            row.animate().alpha(1f).translationY(0f).setDuration(dur).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    fun toggleCommandBar() = main.post { if (commandBar != null) hideCommandBarNow() else showCommandBarNow() }
    fun showCommandBar() = main.post { showCommandBarNow() }
    fun hideCommandBar() = main.post { hideCommandBarNow() }

    private fun hideCommandBarNow() {
        commandBar?.let { runCatching { wm.removeView(it) } }
        commandBar = null
    }

    private fun showCommandBarNow() {
        hideQuickActionsNow()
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

        // Row 1: 1-Tap Mic Mode Switcher (Smart PTT / Hands-Free Live / Silent Type) + Clear + Close.
        val modes = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun modeChip(id: String, label: String): TextView {
            val active = svc.prefs.micMode == id
            return TextView(svc).apply {
                text = label; textSize = 12f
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
            textSize = 15f; setTextColor(GraphitePalette.TEXT_SECONDARY)
            setPadding(dp(8f).toInt(), dp(4f).toInt(), dp(4f).toInt(), dp(4f).toInt())
            setOnClickListener { hideCommandBarNow() }
        })
        box.addView(modes)

        // Row 2: Type any command over any app.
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
            textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(GraphitePalette.BG)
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

    // ---- Confirm Card (Explicit Manual User Approval Only — E02) ----

    fun showConfirm(question: String, yes: String, no: String) = main.post {
        islandDismissed = false
        hideQuickActionsNow()
        hideConfirmNow()
        val uiRes = Strings.of(svc, svc.prefs)
        val rtl = Words.hasArabic(question) || Strings.isRtl(svc.prefs.appLanguage)
        val box = LinearLayout(svc).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = uiRes.getString(R.string.cd_overlay_confirm_card)
            orientation = LinearLayout.VERTICAL
            val pad = dp(16f).toInt(); setPadding(pad, pad, pad, dp(12f).toInt())
            background = GradientDrawable().apply {
                setColor(GraphitePalette.CARD)
                setStroke(maxOf(1, dp(GraphitePalette.BORDER_DP).toInt()), GraphitePalette.DANGER)
                cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP)
            }
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        box.addView(TextView(svc).apply {
            text = question; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(GraphitePalette.TEXT)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        })
        val subtitle = TextView(svc).apply {
            text = uiRes.getString(R.string.confirm_say_yes_no)
            textSize = 12.5f; setTextColor(GraphitePalette.DANGER)
            textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            setPadding(0, dp(4f).toInt(), 0, 0)
        }
        box.addView(subtitle)

        val row = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun button(label: String, color: Int, answer: Boolean) = Button(svc).apply {
            text = label; contentDescription = label; isAllCaps = false; textSize = 14.5f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(GraphitePalette.BG)
            minimumHeight = dp(48f).toInt()
            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(GraphitePalette.CORNER_RADIUS_DP) }
            // Brief 400ms mis-tap guard per PhoneDive 3.0 requirements.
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
            syncIslandVisibility()
        }
    }

    private fun hideConfirmNow() {
        confirmAnimator?.cancel(); confirmAnimator = null
        confirmTick?.let { main.removeCallbacks(it) }; confirmTick = null
        confirmCard?.let { runCatching { wm.removeView(it) } }; confirmCard = null
        syncIslandVisibility()
    }

    fun hideConfirm() = main.post { hideConfirmNow() }

    suspend fun <T> hiddenWhile(block: suspend () -> T): T {
        if (!shown) return block()
        canvasView.visibility = View.INVISIBLE
        pill.visibility = View.INVISIBLE
        delay(34)
        try { return block() } finally {
            canvasView.visibility = View.VISIBLE
            pill.visibility = View.VISIBLE
        }
    }

    suspend fun passThrough(on: Boolean, x: Float = -1f, y: Float = -1f) {
        withContext(Dispatchers.Main) {
            val p = pillParams ?: return@withContext
            if (!shown) return@withContext
            p.flags = if (on) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            val margin = dp(16f)
            val at = IntArray(2).also(pill::getLocationOnScreen)
            if (on && x >= at[0] - margin && x <= at[0] + pill.width + margin && y >= at[1] - margin && y <= at[1] + pill.height + margin) {
                val h = svc.screen.size().second
                val shift = (pill.height + dp(56f)).toInt()
                p.y = if (p.y + shift + pill.height < h - dp(80f)) p.y + shift else p.y - shift
            }
            runCatching { wm.updateViewLayout(pill, p) }
            canvasView.invalidate()
        }
        if (on) delay(34)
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
            val prev = pill.state
            pending = null
            lastChange = SystemClock.uptimeMillis()
            if (it != prev && it != AgentState.IDLE && it != AgentState.WAKE) {
                islandDismissed = false
            }
            pill.show(it, null)
            updateKeepScreenOn(it)
            syncIslandVisibility()
            if (it != prev && (it == AgentState.LISTENING || it == AgentState.DONE)) {
                hapticTick(pill, strong = false)
            }
            if (it.labelRes != 0) {
                val res = Strings.of(svc, svc.prefs)
                val chip = res.getString(it.labelRes)
                VoiceService.updateLiveAlert(svc, res.getString(R.string.notif_listening_title), chip)
            }
        }
    }

    fun state(s: AgentState) = main.post {
        if ((pending ?: pill.state) == s) return@post
        pending = s
        main.removeCallbacks(applyPending)
        val wait = lastChange + MIN_DWELL_MS - SystemClock.uptimeMillis()
        if (wait <= 0) applyPending.run() else main.postDelayed(applyPending, wait)
    }
    val state get() = pending ?: pill.state

    fun detail(text: String?) = main.post {
        if (pending == null) {
            pill.show(pill.state, text?.take(24))
            if (pill.state == AgentState.ACTING && !text.isNullOrBlank()) {
                val res = Strings.of(svc, svc.prefs)
                VoiceService.updateLiveAlert(svc, res.getString(R.string.notif_listening_title), text.take(16))
            }
        }
    }
    fun level(rms: Float) = main.post { pill.target = ((rms + 2f) / 12f).coerceIn(0f, 1f); canvasView.invalidate() }
    fun cursorTo(x: Float, y: Float, press: Boolean = false) = main.post { canvasView.flyTo(x, y, press) }
    fun ripple(x: Float, y: Float) = main.post { canvasView.ripple(x, y) }
    fun mark(x: Float, y: Float, label: String?) = main.post { canvasView.mark(x, y, label) }
    fun box(rect: Rect, label: String?) = main.post { canvasView.box(rect, label) }
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, label: String?) = main.post { canvasView.arrow(x1, y1, x2, y2, label) }
    fun inkStroke(colorName: String, widthDp: Float, pts: FloatArray) = main.post { canvasView.ink(colorName, widthDp, pts) }
    fun clearMarks() = main.post { canvasView.clearMarks() }
    fun userText(text: String) = main.post { canvasView.bubble(text, user = true, holdMs = 3600) }
    fun agentText(text: String, holdMs: Long = 5500) = main.post { canvasView.bubble(text, user = false, holdMs = holdMs) }

    // ---- Full-Screen Canvas (Graphite Minimal Pointer, Boxes, Arrows, Vector Ink, Status Capsule) ----

    private data class ArrowMark(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val label: String?)
    private data class BoxMark(val rect: Rect, val label: String?)
    private data class InkMark(val path: Path, val color: Int, val widthPx: Float)

    private inner class CanvasView(context: Context) : View(context) {
        private var cx = -1f; private var cy = -1f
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
        private val pillAt = IntArray(2)
        private var animator: ValueAnimator? = null
        private var pressAnim: ValueAnimator? = null
        private val fadeCursor = Runnable { invalidate() }

        fun reset() {
            animator?.cancel(); pressAnim?.cancel(); removeCallbacks(fadeCursor)
            cx = -1f; cursorAlpha = 0f; cursorScale = 1f
            ripples.clear(); marks.clear()
            boxes.clear(); arrows.clear(); inks.clear(); bubbleText = null
        }

        fun flyTo(x: Float, y: Float, press: Boolean) {
            animator?.cancel()
            removeCallbacks(fadeCursor)
            val dur = GraphitePalette.motionDurationMs(context)
            val hadPos = cx >= 0f
            if (!hadPos || dur <= 0L) {
                cx = x; cy = y
            } else {
                val sx = cx; val sy = cy
                val dx = x - sx; val dy = y - sy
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
            bubbleText = s; bubbleUser = user; bubbleUntil = SystemClock.uptimeMillis() + holdMs; invalidate()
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

            // 1. Vector Ink Strokes with Graphite Contrast Rim
            for (ink in inks) {
                stroke.color = if (ink.color == GraphitePalette.BG) GraphitePalette.TEXT else GraphitePalette.BG
                stroke.strokeWidth = ink.widthPx + dp(2f)
                canvas.drawPath(ink.path, stroke)
                stroke.color = ink.color
                stroke.strokeWidth = ink.widthPx
                canvas.drawPath(ink.path, stroke)
            }

            // 2. Highlight Boxes
            for (b in boxes) {
                val rf = RectF(b.rect)
                stroke.color = GraphitePalette.ACCENT; stroke.strokeWidth = dp(2f)
                canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
                b.label?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, rf.centerX(), rf.top - dp(16f)) }
            }

            // 3. Directional Arrows
            for (a in arrows) {
                val angle = atan2((a.y2 - a.y1).toDouble(), (a.x2 - a.x1).toDouble())
                val head = dp(16f)
                val p = Path().apply {
                    moveTo(a.x1, a.y1); lineTo(a.x2, a.y2)
                    moveTo(a.x2, a.y2)
                    lineTo((a.x2 - head * cos(angle - 0.5)).toFloat(), (a.y2 - head * sin(angle - 0.5)).toFloat())
                    moveTo(a.x2, a.y2)
                    lineTo((a.x2 - head * cos(angle + 0.5)).toFloat(), (a.y2 - head * sin(angle + 0.5)).toFloat())
                }
                stroke.color = GraphitePalette.BG; stroke.strokeWidth = dp(5f); canvas.drawPath(p, stroke)
                stroke.color = GraphitePalette.ACCENT; stroke.strokeWidth = dp(2.5f); canvas.drawPath(p, stroke)
                a.label?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, (a.x1 + a.x2) / 2f, (a.y1 + a.y2) / 2f - dp(18f)) }
            }

            // 4. Target Rings
            for (m in marks) {
                stroke.color = GraphitePalette.BG; stroke.strokeWidth = dp(5f)
                canvas.drawCircle(m.first, m.second, dp(32f), stroke)
                stroke.color = GraphitePalette.ACCENT; stroke.strokeWidth = dp(2.5f)
                canvas.drawCircle(m.first, m.second, dp(32f), stroke)
                m.third?.takeIf { it.isNotBlank() }?.let { pillLabel(canvas, it, m.first, m.second + dp(52f)) }
            }

            // 5. Single Subtle Tap Ripple Ring (no dual ring, respects reduced motion)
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

            // 6. Calm Minimal White Arrow Pointer (24dp, edge-flipped on all 4 edges, no trail/sparkles/shadow)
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

            // 7. Live Transcript / Status Bubble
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
                stroke.color = GraphitePalette.BORDER; stroke.strokeWidth = maxOf(1f, dp(GraphitePalette.BORDER_DP))
                canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
                canvas.save()
                canvas.translate(left + pad - (maxW - lw).let { if (layout.getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT) it else 0f }, top + pad)
                layout.draw(canvas)
                canvas.restore()
                postInvalidateDelayed(bubbleUntil - now)
            }

            // 8. Floating Island is rendered directly inside its DisplayCutout-anchored window (single surface, zero overlap!).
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
            stroke.color = GraphitePalette.BORDER; stroke.strokeWidth = maxOf(1f, dp(GraphitePalette.BORDER_DP))
            canvas.drawRoundRect(rf, dp(GraphitePalette.CORNER_RADIUS_DP), dp(GraphitePalette.CORNER_RADIUS_DP), stroke)
            text.color = GraphitePalette.TEXT
            canvas.drawText(s, clampedX - w / 2, clampedY + dp(4f), text)
        }
    }

    // ---- Capsule Pill Controller (Tap = Talk/Stop, Swipe Left = Command & Mic-Mode Bar, Drag Y = Move, Long = End) ----

    private inner class PillView(context: Context) : View(context) {
        var state = AgentState.IDLE
            private set
        private var detail: String? = null
        var target = 0f
        private var level = 0f
        private var from = AgentState.IDLE
        private var fromText = ""
        private var fromW = 0f
        private var toW = 0f
        private var t0 = 0L
        private var tState = 0L
        private var fromColor = AgentState.IDLE.color
        private val evaluator = ArgbEvaluator()
        private val ease = DecelerateInterpolator(1.6f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); strokeCap = Paint.Cap.ROUND }
        private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = GraphitePalette.TEXT; textSize = dp(13.5f); isFakeBoldText = true; textAlign = Paint.Align.RIGHT }
        private var downX = 0f; private var downY = 0f; private var startY = 0; private var downAt = 0L
        private var dragged = false; private var swipedLeft = false; private var swipedUp = false
        private val longPress = Runnable {
            if (!dragged && !swipedLeft && !swipedUp) {
                hapticTick(this, strong = true)
                if (svc.agent.busy || svc.agent.waiting) {
                    svc.agent.stopTask(spoken = false)
                } else {
                    svc.agent.pillTapped()
                }
            }
        }

        private fun textOf(st: AgentState, d: String?): String {
            if (st.labelRes == 0) return ""
            val base = Strings.of(svc, svc.prefs).getString(st.labelRes)
            if (base.isEmpty()) return ""
            return d?.let { "$base · $it" } ?: base
        }
        private fun widthOf(text: String) = dp(IslandGeometry.widthDp(state).coerceAtLeast(0f))

        fun show(st: AgentState, d: String?) {
            val newText = textOf(st, d)
            if (st == state && newText == textOf(state, detail)) return
            val now = SystemClock.uptimeMillis()
            if (st != state) {
                fromColor = evaluator.evaluate(ease.getInterpolation(progress(tState)), fromColor, state.color) as Int
                from = state
                tState = now
            }
            fromW = if (toW == 0f) dp(IslandGeometry.widthDp(st)) else fromW + (toW - fromW) * ease.getInterpolation(progress(t0))
            fromText = textOf(state, detail)
            state = st
            detail = if (st == AgentState.ACTING || st == AgentState.RECORDING) d else null
            toW = dp(IslandGeometry.widthDp(st))
            t0 = now
            val res = Strings.of(svc, svc.prefs)
            contentDescription = when (st) {
                AgentState.LISTENING, AgentState.HEARING, AgentState.FOLLOW_UP -> res.getString(R.string.cd_overlay_island_listening)
                AgentState.ACTING, AgentState.RECORDING -> newText.ifEmpty { res.getString(R.string.cd_overlay_island_stop) }
                else -> res.getString(R.string.cd_overlay_island)
            }
            invalidate()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            invalidate()
        }

        private fun progress(start: Long = t0): Float {
            val dur = if (GraphitePalette.isReducedMotion(context)) 0L else IslandGeometry.MORPH_MS
            return if (start == 0L || dur <= 0L) 1f else ((SystemClock.uptimeMillis() - start) / dur.toFloat()).coerceIn(0f, 1f)
        }

        override fun onDraw(canvas: Canvas) {
            val targetW = dp(IslandGeometry.widthDp(state))
            if (targetW <= 0f) return
            if (toW == 0f) { toW = targetW; fromW = targetW }
            val raw = progress()
            val e = ease.getInterpolation(raw)
            val es = ease.getInterpolation(progress(tState))
            val h = dp(IslandGeometry.HEIGHT_DP)
            val capW = (fromW + (toW - fromW) * e).coerceIn(dp(72f), width.toFloat())
            val left = (width - capW) / 2f
            val right = left + capW
            val color = evaluator.evaluate(es, fromColor, state.color) as Int
            level += (target - level) * 0.25f

            // Pure AMOLED #000000 Floating Island pill melts seamlessly into realme P1 Pro 5G punch-hole camera.
            paint.color = IslandGeometry.ISLAND_BG
            paint.alpha = 255
            val r = dp(IslandGeometry.CORNER_DP)
            canvas.drawRoundRect(RectF(left, 0f, right, h), r, r, paint)

            // Subtle breathing accent perimeter while actively listening, thinking, or acting.
            if (state == AgentState.ACTING || state == AgentState.RECORDING || state == AgentState.LISTENING || state == AgentState.HEARING) {
                val pulse = 0.25f + 0.35f * (0.5f + 0.5f * sin(SystemClock.uptimeMillis() / 360.0).toFloat())
                ring.color = color
                ring.strokeWidth = dp(1.25f)
                ring.alpha = (pulse * 255).toInt()
                canvas.drawRoundRect(RectF(left + dp(1f), dp(1f), right - dp(1f), h - dp(1f)), r, r, ring)
                ring.strokeWidth = dp(2f)
                ring.alpha = 255
            }

            val rtl = Strings.isRtl(svc.prefs.appLanguage)
            val iconCx = if (rtl) right - dp(18f) else left + dp(18f)
            val cy = h / 2f
            if (state == AgentState.ACTING || state == AgentState.RECORDING) {
                val stopCx = if (rtl) left + dp(18f) else right - dp(18f)
                val pulseR = dp(6f) + dp(0.8f) * sin(SystemClock.uptimeMillis() / 220.0).toFloat()
                paint.color = GraphitePalette.DANGER
                paint.alpha = 55
                canvas.drawCircle(stopCx, cy, dp(11f), paint)
                paint.alpha = 255
                canvas.drawRoundRect(RectF(stopCx - pulseR, cy - pulseR, stopCx + pulseR, cy + pulseR), dp(2.5f), dp(2.5f), paint)
            }
            if (es < 1f && from != state) drawIcon(canvas, from, iconCx, cy, ((1f - es) * 255).toInt())
            drawIcon(canvas, state, iconCx, cy, if (from == state) 255 else (es * 255).toInt())

            val cur = textOf(state, detail)
            if (cur.isNotEmpty() && capW > dp(90f)) {
                label.color = GraphitePalette.TEXT
                label.textSize = dp(13f * svc.prefs.textScaleFactor().coerceAtMost(1.15f))
                label.textAlign = Paint.Align.CENTER
                val fm = label.fontMetrics
                val ty = cy - (fm.ascent + fm.descent) / 2f
                val textLeft = left + dp(34f)
                val textRight = right - dp(if (state == AgentState.ACTING || state == AgentState.RECORDING) 34f else 14f)
                canvas.save()
                canvas.clipRect(textLeft, 0f, textRight, h)
                label.alpha = (((raw - 0.15f) / 0.85f).coerceIn(0f, 1f) * 255).toInt()
                val clipped = TextUtils.ellipsize(cur, label, (textRight - textLeft).coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()
                canvas.drawText(clipped, (textLeft + textRight) / 2f, ty, label)
                label.alpha = 255
                canvas.restore()
            }

            if (raw < 1f || progress(tState) < 1f || (state != AgentState.IDLE && state != AgentState.DONE)) {
                postInvalidateOnAnimation()
            }
        }

        private fun drawIcon(canvas: Canvas, st: AgentState, cx: Float, cy: Float, alpha: Int) {
            if (alpha <= 0) return
            val iconColor = when (st) {
                AgentState.WAITING -> GraphitePalette.DANGER
                AgentState.IDLE -> GraphitePalette.TEXT
                else -> GraphitePalette.ACCENT
            }
            paint.color = iconColor; paint.alpha = alpha
            ring.color = iconColor; ring.alpha = alpha
            when (st) {
                AgentState.WAKE -> {
                    // Subtle breathing indigo mic icon — signals "Hey Jarvis" is armed offline.
                    val pulse = 0.65f + 0.35f * sin(SystemClock.uptimeMillis() / 550.0).toFloat()
                    paint.alpha = (alpha * pulse).toInt()
                    canvas.drawRoundRect(RectF(cx - dp(3.6f), cy - dp(8f), cx + dp(3.6f), cy + dp(2f)), dp(3.6f), dp(3.6f), paint)
                    ring.alpha = (alpha * pulse).toInt()
                    canvas.drawArc(RectF(cx - dp(6.8f), cy - dp(3.5f), cx + dp(6.8f), cy + dp(5.5f)), 10f, 160f, false, ring)
                    canvas.drawLine(cx, cy + dp(5.5f), cx, cy + dp(9f), ring)
                }
                AgentState.LISTENING, AgentState.FOLLOW_UP, AgentState.HEARING -> {
                    val bw = dp(2.6f); val gap = dp(2.4f)
                    val live = if (st == AgentState.HEARING) level else level * 0.45f
                    val t = SystemClock.uptimeMillis() / 190.0
                    val weights = floatArrayOf(0.55f, 1.0f, 0.85f, 0.5f)
                    for (idx in 0..3) {
                        val idle = dp(1.8f) * (1f + sin(t + idx * 0.9).toFloat())
                        val hgt = dp(5f) + idle + dp(12f) * live * weights[idx]
                        val x = cx + (idx - 1.5f) * (bw + gap)
                        canvas.drawRoundRect(RectF(x - bw / 2, cy - hgt / 2, x + bw / 2, cy + hgt / 2), bw, bw, paint)
                    }
                }
                AgentState.IDLE -> {
                    canvas.drawRoundRect(RectF(cx - dp(3.8f), cy - dp(8.5f), cx + dp(3.8f), cy + dp(2.5f)), dp(3.8f), dp(3.8f), paint)
                    canvas.drawLine(cx - dp(8.5f), cy - dp(8.5f), cx + dp(8.5f), cy + dp(8.5f), ring)
                }
                AgentState.FINISHING -> {
                    val t = SystemClock.uptimeMillis() / 220.0
                    for (i in -1..1) {
                        val wave = 0.5f + 0.5f * sin(t + i * 0.9).toFloat()
                        paint.alpha = (alpha * (0.35f + 0.65f * wave)).toInt()
                        canvas.drawCircle(cx + i * dp(6.2f), cy - dp(1.8f) * wave, dp(2.3f), paint)
                    }
                    paint.alpha = alpha
                }
                AgentState.DONE -> {
                    val p = Path().apply { moveTo(cx - dp(6.5f), cy); lineTo(cx - dp(1.8f), cy + dp(4.8f)); lineTo(cx + dp(7.5f), cy - dp(5.8f)) }
                    canvas.drawPath(p, ring)
                }
                AgentState.THINKING -> {
                    val t = SystemClock.uptimeMillis() / 220.0
                    for (i in -1..1) {
                        val wave = 0.5f + 0.5f * sin(t + i * 0.9).toFloat()
                        paint.alpha = (alpha * (0.35f + 0.65f * wave)).toInt()
                        canvas.drawCircle(cx + i * dp(5.5f), cy - dp(1.6f) * wave, dp(2.2f), paint)
                    }
                    paint.alpha = alpha
                }
                AgentState.WAITING -> {
                    // Live reacting mic waves inside red confirm orb so the user clearly sees hands-free voice is open!
                    val bw = dp(3.2f); val gap = dp(3.2f)
                    val t = SystemClock.uptimeMillis() / 220.0
                    for (i in -1..1) {
                        val idle = dp(1.5f) * (1f + sin(t + i).toFloat())
                        val hgt = dp(6.5f) + idle + dp(13f) * level * (if (i == 0) 1f else 0.65f)
                        val x = cx + i * (bw + gap)
                        canvas.drawRoundRect(RectF(x - bw / 2, cy - hgt / 2, x + bw / 2, cy + hgt / 2), bw, bw, paint)
                    }
                }
                AgentState.ACTING -> {
                    val sz = dp(6.2f) + dp(1.1f) * sin(SystemClock.uptimeMillis() / 180.0).toFloat()
                    canvas.drawRoundRect(RectF(cx - sz, cy - sz, cx + sz, cy + sz), dp(2.4f), dp(2.4f), paint)
                }
                AgentState.RECORDING -> {
                    val r = dp(6.5f) + dp(1.5f) * sin(SystemClock.uptimeMillis() / 200.0).toFloat()
                    canvas.drawCircle(cx, cy, r, paint)
                }
            }
            paint.alpha = 255; ring.alpha = 255
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> { svc.agent.userTouched(); return false }
                MotionEvent.ACTION_DOWN -> {
                    if (SystemClock.uptimeMillis() < svc.ownTouchUntil) return false
                    downX = e.rawX; downY = e.rawY; startY = pillParams?.y ?: 0; downAt = SystemClock.uptimeMillis()
                    dragged = false; swipedLeft = false; swipedUp = false
                    postDelayed(longPress, 520L)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dxLeft = downX - e.rawX
                    val dyDown = e.rawY - downY
                    if (!dragged && !swipedUp && dxLeft > dp(34f) && dxLeft > abs(dyDown) * 1.4f) {
                        swipedLeft = true
                        removeCallbacks(longPress)
                    } else if (!swipedLeft && dyDown < -dp(28f) && abs(dyDown) >= abs(dxLeft) * 1.15f) {
                        swipedUp = true
                        removeCallbacks(longPress)
                        translationY = dyDown * 0.45f
                        alpha = (1f - abs(dyDown) / dp(80f)).coerceIn(0.25f, 1f)
                    } else if (!swipedLeft && !swipedUp && abs(dyDown) > dp(14f)) {
                        dragged = true
                        removeCallbacks(longPress)
                        pillParams?.let {
                            it.y = (startY + dyDown).toInt()
                            wm.updateViewLayout(this, it)
                            canvasView.invalidate()
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    val dxLeft = downX - e.rawX
                    val dyDown = e.rawY - downY
                    val held = SystemClock.uptimeMillis() - downAt
                    when (IslandGeometry.classifyGesture(dxLeft, dyDown, held, dp(28f), dp(34f), 520L)) {
                        IslandGeometry.IslandGesture.SWIPE_UP -> {
                            hapticTick(this, strong = false)
                            val dur = if (GraphitePalette.isReducedMotion(context)) 0L else IslandGeometry.EXIT_MS
                            animate().translationY(-dp(26f)).alpha(0f).setDuration(dur).withEndAction {
                                islandDismissed = true
                                syncIslandVisibility()
                            }.start()
                        }
                        IslandGeometry.IslandGesture.SWIPE_LEFT -> {
                            translationY = 0f; alpha = 1f
                            toggleCommandBar()
                        }
                        IslandGeometry.IslandGesture.TAP -> {
                            translationY = 0f; alpha = 1f
                            hapticTick(this, strong = false)
                            toggleQuickActions()
                        }
                        else -> {
                            translationY = 0f; alpha = 1f
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    translationY = 0f
                    alpha = 1f
                }
            }
            return true
        }
    }

    private companion object {
        const val PILL_H = IslandGeometry.HEIGHT_DP
        const val ANIM_MS = IslandGeometry.MORPH_MS
        const val MIN_DWELL_MS = 280L
        const val CURSOR_W_DP = GraphitePalette.CURSOR_W_DP
        const val CURSOR_ASPECT = GraphitePalette.CURSOR_ASPECT
        const val CURSOR_TIP_X = GraphitePalette.CURSOR_TIP_X
        const val CURSOR_TIP_Y = GraphitePalette.CURSOR_TIP_Y
        const val CURSOR_IDLE_MS = 4500L
    }
}
