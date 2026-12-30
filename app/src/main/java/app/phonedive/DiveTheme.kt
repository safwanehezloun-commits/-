package app.phonedive

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * PhoneDive 2.1 "Graphite" ("جرافيت") design system.
 * Dark, neutral, flat 1dp-bordered UI with a single accent (#8EA2C6) and danger-only (#C9827A).
 * Zero gradients, zero colored shadows, zero clouds or sparkles, 14dp corners, 8dp grid, 160ms non-bouncy motion.
 */
object GraphitePalette {
    const val BG = 0xFF0F1115.toInt()
    const val CARD = 0xFF171A20.toInt()
    const val BORDER = 0xFF262A32.toInt()
    const val TEXT = 0xFFE7E9ED.toInt()
    const val TEXT_SECONDARY = 0xFF959BA6.toInt()
    const val ACCENT = 0xFF8EA2C6.toInt()
    const val DANGER = 0xFFC9827A.toInt()

    const val CORNER_RADIUS_DP = 14f
    const val GRID_DP = 8f
    const val BORDER_DP = 1f
    const val ORB_SIZE_DP = 44f
    const val CURSOR_W_DP = 24f
    const val CURSOR_ASPECT = 1f
    const val CURSOR_TIP_X = 26f / 256f
    const val CURSOR_TIP_Y = 14f / 256f
    const val MOTION_MS = 160L
    const val MIN_CONTRAST_RATIO = 4.5

    /** The exact set of 7 colors allowed in Graphite UI surfaces. */
    val ALLOWED_COLORS: Set<Int> = setOf(BG, CARD, BORDER, TEXT, TEXT_SECONDARY, ACCENT, DANGER)

    /** Pure-JVM WCAG 2.1 relative luminance calculation (works without android.graphics.Color). */
    fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val s = ((argb shr shift) and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** Pure-JVM WCAG 2.1 contrast ratio between two opaque ARGB colors. */
    fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /** True when the user has enabled Android "Remove animations" / reduced motion. */
    fun isReducedMotion(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f
    }.getOrDefault(false)

    /** Returns 0ms when reduced motion is active, otherwise [GraphitePalette.MOTION_MS] (160ms). */
    fun motionDurationMs(context: Context): Long = if (isReducedMotion(context)) 0L else MOTION_MS
}

/**
 * Legacy token bridge mapped strictly to the 7 [GraphitePalette] colors so every existing screen
 * renders purely in Graphite with zero off-palette sky/coral/sun colors.
 */
object DivePalette {
    // Typography & surfaces
    const val INK = GraphitePalette.TEXT
    const val DETAIL = GraphitePalette.TEXT_SECONDARY
    const val MUTED = GraphitePalette.TEXT_SECONDARY
    const val HAIRLINE = GraphitePalette.BORDER

    // Flat canvas
    const val SKY_TOP = GraphitePalette.BG
    const val SKY_CALM_TOP = GraphitePalette.BG
    const val SKY_SHEET = GraphitePalette.BG
    const val CARD_FILL = GraphitePalette.CARD
    const val FIELD_FILL = GraphitePalette.BG

    // Single accent + danger-only
    const val SKY_BLUE = GraphitePalette.ACCENT
    const val SKY_START = GraphitePalette.ACCENT
    const val SKY_DEEP = GraphitePalette.ACCENT
    const val SKY_CYAN = GraphitePalette.ACCENT
    const val SUN_GOLD = GraphitePalette.ACCENT
    const val SUN_GLOW = GraphitePalette.CARD
    const val CORAL = GraphitePalette.DANGER
    const val CORAL_DEEP = GraphitePalette.DANGER
    const val SEA = GraphitePalette.ACCENT
    const val SEA_LIGHT = GraphitePalette.ACCENT

    enum class Hue(val start: Int, val end: Int) {
        SKY(GraphitePalette.CARD, GraphitePalette.CARD),
        SUN(GraphitePalette.CARD, GraphitePalette.CARD),
        CORAL(GraphitePalette.CARD, GraphitePalette.CARD),
        CLOUD(GraphitePalette.CARD, GraphitePalette.CARD),
        TEAL(GraphitePalette.CARD, GraphitePalette.CARD),
    }
}

/** Configures edge-to-edge transparent system bars with light glyphs on dark Graphite #0F1115. */
fun applyLightEdgeToEdge(activity: Activity) = applyGraphiteEdgeToEdge(activity)

/** Configures edge-to-edge transparent system bars with light icons for Graphite dark surfaces. */
fun applyGraphiteEdgeToEdge(activity: Activity) {
    val w = activity.window ?: return
    val decor = w.decorView
    @Suppress("DEPRECATION")
    w.statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    w.navigationBarColor = Color.TRANSPARENT
    w.isNavigationBarContrastEnforced = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 35) w.setDecorFitsSystemWindows(false)
        decor.post {
            try {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance(0, mask)
            } catch (_: Throwable) {
            }
        }
    }
}

/** Flat Graphite rule: zero elevation and zero colored shadows; cards are separated by 1dp borders. */
@Suppress("UNUSED_PARAMETER")
fun View.applySkyElevation(elevationDp: Float, spotTint: Int = 0) {
    elevation = 0f
}

private val graphiteDecel = DecelerateInterpolator(1.6f)

/** Calm, non-bouncy Graphite entry animation (fade + subtle upward glide), disabled for reduced motion. */
fun View.animateGraphiteEnter(index: Int = 0, offsetDp: Float = 10f) {
    animate().cancel()
    if (GraphitePalette.isReducedMotion(context)) {
        alpha = 1f
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        return
    }
    val offsetPx = offsetDp * resources.displayMetrics.density
    alpha = 0f
    translationY = offsetPx
    animate()
        .alpha(1f)
        .translationY(0f)
        .setStartDelay((index * 32L).coerceAtMost(GraphitePalette.MOTION_MS))
        .setDuration(GraphitePalette.MOTION_MS)
        .setInterpolator(graphiteDecel)
        .start()
}

/** Gentle Graphite settle-in for newly revealed step or status cards (no overshoot/bounce). */
fun View.animateGraphitePopIn() {
    animate().cancel()
    if (GraphitePalette.isReducedMotion(context)) {
        alpha = 1f
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        return
    }
    val offsetPx = 6f * resources.displayMetrics.density
    alpha = 0f
    translationY = offsetPx
    scaleX = 0.985f
    scaleY = 0.985f
    animate()
        .alpha(1f)
        .translationY(0f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(GraphitePalette.MOTION_MS)
        .setInterpolator(graphiteDecel)
        .start()
}

/** Triggers a smooth 160ms non-bouncy layout/fade transition inside this container when motion is allowed. */
fun ViewGroup.beginGraphiteTransition() {
    if (GraphitePalette.isReducedMotion(context)) return
    val t = AutoTransition().apply {
        duration = GraphitePalette.MOTION_MS
        interpolator = graphiteDecel
    }
    TransitionManager.beginDelayedTransition(this, t)
}

/** Subtle non-bouncy press-scale feedback for interactive cards and controls without blocking clicks. */
fun View.attachGraphitePressFeedback(pressedScale: Float = 0.985f) {
    setOnTouchListener { v, event ->
        if (GraphitePalette.isReducedMotion(v.context)) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.animate().cancel()
                v.animate()
                    .scaleX(pressedScale)
                    .scaleY(pressedScale)
                    .setDuration(90L)
                    .setInterpolator(graphiteDecel)
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate().cancel()
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(GraphitePalette.MOTION_MS)
                    .setInterpolator(graphiteDecel)
                    .start()
            }
        }
        false
    }
}

/** Flat Graphite card separated by a 1dp #262A32 border with 14dp corners. */
fun diveCardDrawable(
    d: Float,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
    strokeColor: Int = GraphitePalette.BORDER,
    fillColor: Int = GraphitePalette.CARD,
): GradientDrawable = GradientDrawable().apply {
    setColor(fillColor)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), strokeColor)
}

/** Flat Graphite input field with 1dp #262A32 border and 14dp corners. */
fun diveFieldDrawable(
    d: Float,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
    strokeColor: Int = GraphitePalette.BORDER,
): GradientDrawable = GradientDrawable().apply {
    setColor(GraphitePalette.BG)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), strokeColor)
}

/** Solid flat Graphite action surface (no gradients). */
fun diveGradientPill(
    d: Float,
    startColor: Int,
    @Suppress("UNUSED_PARAMETER") endColor: Int,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
    strokeColor: Int = 0,
): GradientDrawable = GradientDrawable().apply {
    setColor(startColor)
    cornerRadius = if (radiusDp > 20f) GraphitePalette.CORNER_RADIUS_DP * d else radiusDp * d
    if (strokeColor != 0) setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), strokeColor)
}

/** Quiet flat Graphite button with 1dp #262A32 border. */
fun diveQuietPill(d: Float, radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP): GradientDrawable =
    GradientDrawable().apply {
        setColor(GraphitePalette.CARD)
        cornerRadius = if (radiusDp > 20f) GraphitePalette.CORNER_RADIUS_DP * d else radiusDp * d
        setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), GraphitePalette.BORDER)
    }

/** Flat Graphite icon badge with 1dp #262A32 border. */
fun diveBadgeDrawable(
    d: Float,
    @Suppress("UNUSED_PARAMETER") hue: DivePalette.Hue,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
): GradientDrawable = GradientDrawable().apply {
    setColor(GraphitePalette.CARD)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), GraphitePalette.BORDER)
}

/** Flat Graphite #0F1115 full-bleed background (no sky gradient or blooms). */
class DiveSkyDrawable(@Suppress("UNUSED_PARAMETER") var calm: Boolean = true) : Drawable() {
    private val paint = Paint().apply { color = GraphitePalette.BG }

    fun setCalmMode(@Suppress("UNUSED_PARAMETER") next: Boolean) {
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        canvas.drawRect(b, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** Minimal rounded white cursor arrow vector painter matching the Graphite app icon. */
internal object DiveGliderPainter {
    private val path = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(canvas: Canvas, left: Float, top: Float, size: Float, @Suppress("UNUSED_PARAMETER") outlined: Boolean = true) {
        fun x(f: Float) = left + size * f
        fun y(f: Float) = top + size * f
        path.reset()
        path.moveTo(x(0.14f), y(0.12f))
        path.lineTo(x(0.86f), y(0.42f))
        path.lineTo(x(0.54f), y(0.54f))
        path.lineTo(x(0.42f), y(0.86f))
        path.close()
        strokePaint.color = GraphitePalette.BG
        strokePaint.strokeWidth = (size * 0.10f).coerceAtLeast(2f)
        canvas.drawPath(path, strokePaint)
        fillPaint.color = GraphitePalette.TEXT
        canvas.drawPath(path, fillPaint)
    }
}

/** Crisp minimal cursor emblem for the Graphite header. */
class DiveGliderView(context: Context) : View(context) {
    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        DiveGliderPainter.draw(canvas, (width - side) / 2f, (height - side) / 2f, side, outlined = true)
    }
}

/**
 * Minimal flat Graphite status mark replacing the old iridescent cloud.
 * Zero bobbing, zero overshoot bounce, zero gradients, 1dp border only.
 */
class DiveCloudView(context: Context) : View(context) {
    var live: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var alert: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val rect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GraphitePalette.TEXT
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
    }

    fun spin() {
        // Non-bouncy 160ms subtle scale feedback only; disabled when reduced motion is on.
        if (GraphitePalette.isReducedMotion(context)) return
        animate()
            .scaleX(0.94f)
            .scaleY(0.94f)
            .setDuration(GraphitePalette.MOTION_MS / 2)
            .withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(GraphitePalette.MOTION_MS / 2).start()
            }
            .start()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val borderPx = (GraphitePalette.BORDER_DP * d).coerceAtLeast(1f)
        val side = min(w, h) * 0.86f
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        val radius = min(side * 0.28f, GraphitePalette.CORNER_RADIUS_DP * d)
        rect.set(left, top, left + side, top + side)

        fillPaint.color = GraphitePalette.CARD
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        borderPaint.strokeWidth = borderPx
        borderPaint.color = when {
            alert -> GraphitePalette.DANGER
            live -> GraphitePalette.ACCENT
            else -> GraphitePalette.BORDER
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val cx = w / 2f
        val cy = h / 2f
        when {
            alert -> {
                symbolPaint.color = GraphitePalette.DANGER
                symbolPaint.style = Paint.Style.STROKE
                symbolPaint.strokeWidth = (side * 0.07f).coerceAtLeast(2f)
                canvas.drawLine(cx, cy - side * 0.18f, cx, cy + side * 0.06f, symbolPaint)
                symbolPaint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy + side * 0.17f, side * 0.045f, symbolPaint)
            }
            live -> {
                symbolPaint.color = GraphitePalette.ACCENT
                symbolPaint.style = Paint.Style.STROKE
                symbolPaint.strokeWidth = (side * 0.065f).coerceAtLeast(2f)
                val dx = side * 0.14f
                canvas.drawLine(cx - dx, cy - side * 0.10f, cx - dx, cy + side * 0.10f, symbolPaint)
                canvas.drawLine(cx, cy - side * 0.20f, cx, cy + side * 0.20f, symbolPaint)
                canvas.drawLine(cx + dx, cy - side * 0.12f, cx + dx, cy + side * 0.12f, symbolPaint)
            }
            else -> {
                val cursorSize = side * 0.56f
                DiveGliderPainter.draw(canvas, cx - cursorSize / 2f, cy - cursorSize / 2f, cursorSize, outlined = true)
            }
        }
    }
}
