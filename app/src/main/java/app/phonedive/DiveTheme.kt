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
 * Daylight light theme counterpart to [GraphitePalette].
 * Preserves the steel-blue accent hue and muted coral danger hue with WCAG AA (>= 4.5:1) contrast on all pairs.
 */
object LightPalette {
    const val BG = 0xFFF3F5F8.toInt()
    const val CARD = 0xFFFCFDFF.toInt()
    const val BORDER = 0xFFD0D7E2.toInt()
    const val TEXT = 0xFF11151C.toInt()
    const val TEXT_SECONDARY = 0xFF4C5566.toInt()
    const val ACCENT = 0xFF33558A.toInt()
    const val DANGER = 0xFFA63D38.toInt()
    const val ON_ACCENT = 0xFFFCFDFF.toInt()
}

/** Active runtime color tokens switching cleanly between Graphite Dark and Daylight Light themes. */
object AppTheme {
    @Volatile
    var isDark: Boolean = true

    val bg: Int get() = if (isDark) GraphitePalette.BG else LightPalette.BG
    val card: Int get() = if (isDark) GraphitePalette.CARD else LightPalette.CARD
    val border: Int get() = if (isDark) GraphitePalette.BORDER else LightPalette.BORDER
    val text: Int get() = if (isDark) GraphitePalette.TEXT else LightPalette.TEXT
    val textSecondary: Int get() = if (isDark) GraphitePalette.TEXT_SECONDARY else LightPalette.TEXT_SECONDARY
    val accent: Int get() = if (isDark) GraphitePalette.ACCENT else LightPalette.ACCENT
    val danger: Int get() = if (isDark) GraphitePalette.DANGER else LightPalette.DANGER
    val onAccent: Int get() = if (isDark) GraphitePalette.BG else LightPalette.ON_ACCENT

    fun sync(context: Context) {
        isDark = Prefs(context).darkMode
    }

    fun setDark(context: Context, dark: Boolean) {
        isDark = dark
        Prefs(context).darkMode = dark
    }
}

/**
 * Legacy token bridge mapped dynamically to [AppTheme] so every screen switches cleanly
 * between Graphite Dark and Daylight Light modes.
 */
object DivePalette {
    // Typography & surfaces
    val INK: Int get() = AppTheme.text
    val DETAIL: Int get() = AppTheme.textSecondary
    val MUTED: Int get() = AppTheme.textSecondary
    val HAIRLINE: Int get() = AppTheme.border

    // Flat canvas
    val SKY_TOP: Int get() = AppTheme.bg
    val SKY_CALM_TOP: Int get() = AppTheme.bg
    val SKY_SHEET: Int get() = AppTheme.bg
    val CARD_FILL: Int get() = AppTheme.card
    val FIELD_FILL: Int get() = AppTheme.bg

    // Single accent + danger-only
    val SKY_BLUE: Int get() = AppTheme.accent
    val SKY_START: Int get() = AppTheme.accent
    val SKY_DEEP: Int get() = AppTheme.accent
    val SKY_CYAN: Int get() = AppTheme.accent
    val SUN_GOLD: Int get() = AppTheme.accent
    val SUN_GLOW: Int get() = AppTheme.card
    val CORAL: Int get() = AppTheme.danger
    val CORAL_DEEP: Int get() = AppTheme.danger
    val SEA: Int get() = AppTheme.accent
    val SEA_LIGHT: Int get() = AppTheme.accent

    enum class Hue(val start: Int, val end: Int) {
        SKY(GraphitePalette.CARD, GraphitePalette.CARD),
        SUN(GraphitePalette.CARD, GraphitePalette.CARD),
        CORAL(GraphitePalette.CARD, GraphitePalette.CARD),
        CLOUD(GraphitePalette.CARD, GraphitePalette.CARD),
        TEAL(GraphitePalette.CARD, GraphitePalette.CARD),
    }
}

/** Configures edge-to-edge transparent system bars matching active [AppTheme.isDark]. */
fun applyLightEdgeToEdge(activity: Activity) = applyGraphiteEdgeToEdge(activity)

/** Configures edge-to-edge transparent system bars with light or dark icons based on [AppTheme.isDark]. */
fun applyGraphiteEdgeToEdge(activity: Activity) {
    AppTheme.sync(activity)
    val w = activity.window ?: return
    val decor = w.decorView
    decor.setBackgroundColor(AppTheme.bg)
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
                val appearance = if (AppTheme.isDark) 0 else mask
                w.insetsController?.setSystemBarsAppearance(appearance, mask)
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

/** Flat card separated by a 1dp border with 14dp corners. */
fun diveCardDrawable(
    d: Float,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
    strokeColor: Int = AppTheme.border,
    fillColor: Int = AppTheme.card,
): GradientDrawable = GradientDrawable().apply {
    setColor(fillColor)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), strokeColor)
}

/** Flat input field with 1dp border and 14dp corners. */
fun diveFieldDrawable(
    d: Float,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
    strokeColor: Int = AppTheme.border,
): GradientDrawable = GradientDrawable().apply {
    setColor(AppTheme.bg)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), strokeColor)
}

/** Solid flat action surface (no gradients). */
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

/** Quiet flat button with 1dp border. */
fun diveQuietPill(d: Float, radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP): GradientDrawable =
    GradientDrawable().apply {
        setColor(AppTheme.card)
        cornerRadius = if (radiusDp > 20f) GraphitePalette.CORNER_RADIUS_DP * d else radiusDp * d
        setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), AppTheme.border)
    }

/** Flat icon badge with 1dp border. */
fun diveBadgeDrawable(
    d: Float,
    @Suppress("UNUSED_PARAMETER") hue: DivePalette.Hue,
    radiusDp: Float = GraphitePalette.CORNER_RADIUS_DP,
): GradientDrawable = GradientDrawable().apply {
    setColor(AppTheme.card)
    cornerRadius = min(radiusDp, GraphitePalette.CORNER_RADIUS_DP) * d
    setStroke((GraphitePalette.BORDER_DP * d).toInt().coerceAtLeast(1), AppTheme.border)
}

/** Flat full-bleed background reflecting active [AppTheme.bg]. */
class DiveSkyDrawable(@Suppress("UNUSED_PARAMETER") var calm: Boolean = true) : Drawable() {
    private val paint = Paint()

    fun setCalmMode(@Suppress("UNUSED_PARAMETER") next: Boolean) {
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        paint.color = AppTheme.bg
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

/** Minimal rounded cursor arrow vector painter matching the PhoneDive app icon. */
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
        strokePaint.color = AppTheme.bg
        strokePaint.strokeWidth = (size * 0.10f).coerceAtLeast(2f)
        canvas.drawPath(path, strokePaint)
        fillPaint.color = AppTheme.text
        canvas.drawPath(path, fillPaint)
    }
}

/** Crisp minimal cursor emblem for the header. */
class DiveGliderView(context: Context) : View(context) {
    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        DiveGliderPainter.draw(canvas, (width - side) / 2f, (height - side) / 2f, side, outlined = true)
    }
}

/**
 * Minimal flat status mark reflecting [AppTheme].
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
        color = AppTheme.text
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

        fillPaint.color = AppTheme.card
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        borderPaint.strokeWidth = borderPx
        borderPaint.color = when {
            alert -> AppTheme.danger
            live -> AppTheme.accent
            else -> AppTheme.border
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val cx = w / 2f
        val cy = h / 2f
        when {
            alert -> {
                symbolPaint.color = AppTheme.danger
                symbolPaint.style = Paint.Style.STROKE
                symbolPaint.strokeWidth = (side * 0.07f).coerceAtLeast(2f)
                canvas.drawLine(cx, cy - side * 0.18f, cx, cy + side * 0.06f, symbolPaint)
                symbolPaint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy + side * 0.17f, side * 0.045f, symbolPaint)
            }
            live -> {
                symbolPaint.color = AppTheme.accent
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
