package app.phonedive

import androidx.annotation.RequiresApi
import java.util.Locale
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.view.HapticFeedbackConstants
import android.view.WindowInsets
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Sunlit Sky & Origami Control Hub combining Mobile Dive's airy gradients and glass craft
 * with PhoneDive's own App Icon sky-blue, sunlit gold, and coral-amber styling.
 */
class MainActivity : Activity() {
    internal lateinit var prefs: Prefs
    private lateinit var memory: Memory
    internal lateinit var chatGptAuth: ChatGptAuth
    private lateinit var skydiveAuth: SkydiveAuth
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var skyDrawable: DiveSkyDrawable
    private lateinit var homeHeadline: TextView
    private lateinit var homeModelLine: TextView
    private lateinit var homeResultText: TextView
    private lateinit var statusDot: View
    private lateinit var statusBadge: TextView
    private lateinit var headerLangBtn: TextView
    private lateinit var headerThemeBtn: ImageView
    private lateinit var themeModeBar: LinearLayout
    private lateinit var themeModeHint: TextView
    private lateinit var textScaleBar: LinearLayout
    private lateinit var choiceTimeoutBar: LinearLayout
    private lateinit var homePage: LinearLayout
    private lateinit var assistantPage: LinearLayout
    private lateinit var modelsPage: LinearLayout
    private lateinit var settingsPage: LinearLayout
    private lateinit var bottomNavBox: LinearLayout
    private lateinit var assistantStatusText: TextView
    private lateinit var assistantHistoryBox: LinearLayout
    private lateinit var localAiCard: LinearLayout
    private lateinit var diagnosticsBody: LinearLayout
    private lateinit var statusPill: LinearLayout
    private lateinit var suggestionRow: LinearLayout
    private lateinit var privacyLine: TextView
    private var practiceStarted = false
    private lateinit var setupBanner: LinearLayout
    private lateinit var updateBox: LinearLayout
    private lateinit var homeMain: LinearLayout
    private var showKeyEntry = false
    private var pendingRequest: String? = null
    private var showMoreAi = false
    private var checkingKey = false
    private lateinit var faultCardBox: LinearLayout
    private lateinit var readinessBox: LinearLayout
    private lateinit var pageScroll: ScrollView
    /** Android 13 and later. Older versions call [onBackPressed]. */
    @get:RequiresApi(33)
    private val settingsBackCallback by lazy { OnBackInvokedCallback { setActiveTab(AppTab.HOME) } }
    private var backCallbackRegistered = false
    private lateinit var shortcutTipBox: LinearLayout
    private lateinit var startButton: Button
    private lateinit var permList: LinearLayout
    private lateinit var optionalPermList: LinearLayout
    private lateinit var appLangBar: LinearLayout
    private lateinit var appLangHint: TextView
    private lateinit var providerChips: LinearLayout
    internal lateinit var providerConfig: LinearLayout
    private lateinit var micBar: LinearLayout
    private lateinit var micHint: TextView
    private lateinit var busyBar: LinearLayout
    private lateinit var busyHint: TextView
    private lateinit var langBar: LinearLayout
    private lateinit var langHint: TextView
    private lateinit var pauseBar: LinearLayout
    private lateinit var pauseHint: TextView
    private lateinit var ttsBar: LinearLayout
    private lateinit var ttsExtra: LinearLayout
    private lateinit var macrosContainer: LinearLayout
    private lateinit var notesContainer: LinearLayout
    private lateinit var advancedBody: LinearLayout
    private lateinit var advancedToggle: TextView
    private var activeTab: AppTab = AppTab.HOME
    private var inMultiWindow = false
    private var pendingStartAfterMicGrant = false
    private var micBlocked = false
    private var lastSetupBannerKey = ""
    private var lastFaultKey = ""
    private var lastUpdateKey = ""
    private var lastExpandedStepKey = ""

    internal val d get() = resources.displayMetrics.density
    internal fun dp(v: Float) = (v * d).toInt()

    // Dynamic Light / Dark Graphite Palette
    internal val bgPage get() = AppTheme.bg
    internal val bgCard get() = AppTheme.card
    internal val bgField get() = AppTheme.bg
    internal val strokeSubtle get() = AppTheme.border
    internal val textPrimary get() = AppTheme.text
    internal val textMuted get() = AppTheme.textSecondary
    private val textHint get() = AppTheme.textSecondary
    internal val accentBlue get() = AppTheme.accent
    internal val accentBlueDeep get() = AppTheme.accent
    internal val accentGreen get() = AppTheme.accent
    internal val accentRed get() = AppTheme.danger
    private val onAccent get() = AppTheme.onAccent
    internal val dialogTheme = android.R.style.Theme_DeviceDefault_Dialog_Alert

    override fun attachBaseContext(newBase: Context) {
        val lang = Prefs(newBase).appLanguage
        super.attachBaseContext(Strings.localizedContext(newBase, lang))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ACTIVE_TAB, activeTab.id)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) -> setActiveTab(AppTab.SETTINGS)
            intent.getBooleanExtra(EXTRA_OPEN_ASSISTANT, false) -> setActiveTab(AppTab.ASSISTANT)
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        inMultiWindow = isInMultiWindowMode
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLightEdgeToEdge(this)
        prefs = Prefs(this)
        memory = Memory(this)
        chatGptAuth = ChatGptAuth(prefs)
        skydiveAuth = SkydiveAuth(prefs)
        inMultiWindow = isInMultiWindowMode
        activeTab = savedInstanceState?.getString(STATE_ACTIVE_TAB)?.let { AppTab.fromId(it) }
            ?: when {
                intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true -> AppTab.SETTINGS
                intent?.getBooleanExtra(EXTRA_OPEN_ASSISTANT, false) == true -> AppTab.ASSISTANT
                else -> AppTab.HOME
            }

        val isRtl = Strings.isRtl(prefs.appLanguage)
        window.decorView.layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        skyDrawable = DiveSkyDrawable(calm = activeTab != AppTab.HOME)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        brandRow.addView(DiveGliderView(this), LinearLayout.LayoutParams(dp(26f), dp(26f)).apply { marginEnd = dp(8f) })
        brandRow.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 20f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            letterSpacing = -0.025f
            setTextColor(textPrimary)
            setTypeface(typeface, Typeface.BOLD)
        })
        header.addView(brandRow)

        statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9f), dp(5f), dp(10f), dp(5f))
            background = diveCardDrawable(d, 999f)
            applySkyElevation(3f)
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accentGreen) }
        }
        statusBadge = TextView(this).apply {
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            setPaddingRelative(dp(6f), 0, 0, 0)
        }
        statusPill.addView(statusDot, LinearLayout.LayoutParams(dp(7f), dp(7f)))
        statusPill.addView(statusBadge)
        header.addView(statusPill, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6f) })

        // Quick Language Switcher in header alongside Theme toggle
        headerLangBtn = TextView(this).apply {
            val isAr = prefs.appLanguage == Strings.LANG_AR
            text = getString(if (isAr) R.string.header_lang_to_en else R.string.header_lang_to_ar)
            contentDescription = getString(R.string.cd_header_language_toggle)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            textSize = 13f
            gravity = Gravity.CENTER
            minWidth = dp(48f)
            minHeight = dp(48f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(dp(10f), 0, dp(10f), 0)
            background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP)
            applySkyElevation(0f)
            attachGraphitePressFeedback(0.95f)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val next = if (prefs.appLanguage == Strings.LANG_AR) Strings.LANG_EN else Strings.LANG_AR
                switchAppLanguage(next)
            }
        }
        header.addView(headerLangBtn, LinearLayout.LayoutParams(-2, dp(48f)).apply { marginEnd = dp(6f) })

        // Full Dark / Light Mode Toggle in header
        headerThemeBtn = iconView(
            if (AppTheme.isDark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
            accentBlueDeep
        ).apply {
            contentDescription = getString(if (AppTheme.isDark) R.string.cd_switch_to_light else R.string.cd_switch_to_dark)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP)
            applySkyElevation(0f)
            attachGraphitePressFeedback(0.95f)
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setDarkMode(!AppTheme.isDark)
            }
        }
        header.addView(headerThemeBtn)
        header.setPadding(dp(20f), dp(12f), dp(20f), dp(8f))

        // ==================== TAB 1: HOME (STRICTLY NON-SCROLLABLE) ====================
        homePage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(20f), dp(8f), dp(20f), dp(12f))
        }

        updateBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        homePage.addView(updateBox, lp(bottom = 8))

        setupBanner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homePage.addView(setupBanner, lp(bottom = 10))

        homeMain = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }

        val centerSpacerTop = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) }
        homeMain.addView(centerSpacerTop)

        homeHeadline = TextView(this).apply {
            text = getString(R.string.hero_headline_ready)
            textSize = 26f
            letterSpacing = -0.025f
            gravity = Gravity.CENTER
            setTextColor(textPrimary)
            setTypeface(typeface, Typeface.BOLD)
        }
        homeMain.addView(homeHeadline, lp(bottom = 8))

        // Compact clickable selected-model line -> jumps straight to Models tab
        homeModelLine = TextView(this).apply {
            textSize = 13.5f
            gravity = Gravity.CENTER
            minHeight = dp(48f)
            setTextColor(accentBlue)
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            background = rounded(bgCard, 999f, stroke = strokeSubtle)
            attachGraphitePressFeedback(0.97f)
            setOnClickListener { setActiveTab(AppTab.MODELS) }
        }
        homeMain.addView(homeModelLine, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(20f) })

        // Single primary center Start / Stop / Enable button
        startButton = pillButton(getString(R.string.btn_start_diving), accentBlue, large = true) { handleStartOrStopTap() }
        homeMain.addView(startButton, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18f) })

        // Single command input + mic + send row (no duplicate dock!)
        val runWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(14f), dp(4f), dp(6f), dp(4f))
            background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle, bgField)
            applySkyElevation(0f)
        }
        val quickInput = EditText(this).apply {
            hint = getString(R.string.hint_quick_command)
            setHintTextColor(textHint)
            setTextColor(textPrimary)
            textSize = 14.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            setPaddingRelative(0, dp(10f), dp(6f), dp(10f))
        }
        val micQuickBtn = iconView(R.drawable.ic_mic, textPrimary).apply {
            contentDescription = getString(R.string.btn_mic_quick)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            attachGraphitePressFeedback(0.95f)
            setOnClickListener { handleStartOrStopTap() }
        }
        val runBtn = iconView(R.drawable.ic_send, onAccent).apply {
            contentDescription = getString(R.string.btn_run)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
            background = diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP)
            alpha = 0.4f
            setOnClickListener {
                val t = quickInput.text.toString().trim()
                if (t.isEmpty()) return@setOnClickListener
                val svc = AgentService.instance ?: run {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_enable_controls_first), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                quickInput.setText("")
                submitRequest(svc, t)
            }
        }
        quickInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { runBtn.alpha = if (s.isNullOrBlank()) 0.4f else 1f }
        })
        quickInput.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE) { runBtn.performClick(); true } else false
        }
        runWrap.addView(quickInput, LinearLayout.LayoutParams(0, -2, 1f))
        runWrap.addView(micQuickBtn, LinearLayout.LayoutParams(dp(48f), dp(48f)).apply { marginEnd = dp(4f) })
        runWrap.addView(runBtn, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        homeMain.addView(runWrap, lp(bottom = 10))

        // Single-line status/result preview
        homeResultText = TextView(this).apply {
            text = getString(R.string.home_result_idle)
            textSize = 12.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(textMuted)
        }
        homeMain.addView(homeResultText, lp(bottom = 8))

        // Compact actionable fault card (shown only on error)
        faultCardBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        homeMain.addView(faultCardBox, lp(bottom = 6))

        val centerSpacerBottom = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) }
        homeMain.addView(centerSpacerBottom)

        privacyLine = TextView(this).apply {
            textSize = 11.5f
            setTextColor(textMuted)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        homeMain.addView(privacyLine, lp(top = 4))
        homePage.addView(homeMain)

        // ==================== SCROLL CONTAINER FOR TABS 2, 3, 4 ====================
        val scrollRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(20f), dp(8f), dp(20f), dp(24f))
        }

        // ==================== TAB 2: ASSISTANT ====================
        assistantPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        assistantPage.addView(sectionLabel(getString(R.string.assistant_section_title)), lp(bottom = 8))
        val sessionCard = card()
        sessionCard.addView(rowLabel(getString(R.string.assistant_history_title)), lp(bottom = 6))
        assistantStatusText = mutedText(getString(R.string.assistant_history_empty))
        sessionCard.addView(assistantStatusText, lp(bottom = 10))
        assistantHistoryBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sessionCard.addView(assistantHistoryBox, lp(bottom = 10))
        sessionCard.addView(pillButton(getString(R.string.btn_clear_history), bgField) {
            AgentService.instance?.agent?.clearConversationHistory()
            Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
            renderAssistantTab()
        })
        assistantPage.addView(sessionCard, lp(bottom = 14))

        assistantPage.addView(sectionLabel(getString(R.string.assistant_quick_suggestions)), lp(bottom = 8))
        val sugCard = card()
        suggestionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sugCard.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(suggestionRow)
        })
        assistantPage.addView(sugCard, lp(bottom = 14))

        shortcutTipBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        assistantPage.addView(shortcutTipBox, lp(bottom = 10))
        scrollRoot.addView(assistantPage)

        // ==================== TAB 3: MODELS ====================
        modelsPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        modelsPage.addView(sectionLabel(getString(R.string.models_local_ai_title)), lp(bottom = 8))
        localAiCard = card()
        modelsPage.addView(localAiCard, lp(bottom = 16))

        modelsPage.addView(sectionLabel(getString(R.string.section_model)), lp(bottom = 8))
        val modelCard = card()
        providerChips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        providerConfig = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        modelCard.addView(providerChips)
        modelCard.addView(providerConfig)
        modelsPage.addView(modelCard, lp(bottom = 18))
        scrollRoot.addView(modelsPage)

        // ==================== TAB 4: SETTINGS ====================
        settingsPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        // ---- Appearance & Language ----
        settingsPage.addView(sectionLabel(getString(R.string.settings_section_appearance)), lp(bottom = 8))
        val appLangCard = card()
        appLangCard.addView(rowLabel(getString(R.string.label_app_language)), lp(bottom = 6))
        appLangBar = segmentedContainer()
        appLangCard.addView(appLangBar, lp(bottom = 6))
        appLangHint = mutedText("")
        appLangCard.addView(appLangHint, lp(bottom = 12))
        appLangCard.addView(divider(), lp(bottom = 12))
        appLangCard.addView(rowLabel(getString(R.string.label_appearance)), lp(bottom = 6))
        themeModeBar = segmentedContainer()
        appLangCard.addView(themeModeBar, lp(bottom = 6))
        themeModeHint = mutedText("")
        appLangCard.addView(themeModeHint, lp(bottom = 12))
        appLangCard.addView(divider(), lp(bottom = 12))
        appLangCard.addView(rowLabel(getString(R.string.label_text_scale)), lp(bottom = 6))
        textScaleBar = segmentedContainer()
        appLangCard.addView(textScaleBar, lp(bottom = 12))
        appLangCard.addView(divider(), lp(bottom = 12))
        appLangCard.addView(rowLabel(getString(R.string.label_choice_timeout)), lp(bottom = 6))
        choiceTimeoutBar = segmentedContainer()
        appLangCard.addView(choiceTimeoutBar)
        settingsPage.addView(appLangCard, lp(bottom = 18))

        // ---- Section 2: Voice & Input ----
        settingsPage.addView(sectionLabel(getString(R.string.section_voice)), lp(bottom = 8))
        val voiceCard = card()
        voiceCard.addView(rowLabel(getString(R.string.label_listening)), lp(bottom = 6))
        micBar = segmentedContainer()
        voiceCard.addView(micBar, lp(bottom = 6))
        micHint = mutedText("")
        voiceCard.addView(micHint, lp(bottom = 14))
        voiceCard.addView(rowLabel(getString(R.string.busy_label)), lp(bottom = 6))
        busyBar = segmentedContainer()
        voiceCard.addView(busyBar, lp(bottom = 6))
        busyHint = mutedText("")
        voiceCard.addView(busyHint, lp(bottom = 14))

        voiceCard.addView(rowLabel(getString(R.string.label_voice_language)), lp(bottom = 6))
        langBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        voiceCard.addView(langBar, lp(bottom = 6))
        langHint = mutedText("")
        voiceCard.addView(langHint, lp(bottom = 14))

        voiceCard.addView(rowLabel(getString(R.string.label_pause_sentence)), lp(bottom = 6))
        pauseBar = segmentedContainer()
        voiceCard.addView(pauseBar, lp(bottom = 6))
        pauseHint = mutedText("")
        voiceCard.addView(pauseHint, lp(bottom = 14))

        voiceCard.addView(rowLabel(getString(R.string.label_spoken_replies)), lp(bottom = 6))
        ttsBar = segmentedContainer()
        voiceCard.addView(ttsBar, lp(bottom = 6))
        ttsExtra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        voiceCard.addView(ttsExtra, lp(bottom = 8))

        voiceCard.addView(divider(), lp(top = 4, bottom = 6))
        voiceCard.addView(switchRow(getString(R.string.switch_volume_ptt), prefs.volumePtt) { prefs.volumePtt = it })
        voiceCard.addView(switchRow(getString(R.string.switch_quiet_after_actions), prefs.quietAfterActions) { prefs.quietAfterActions = it })
        voiceCard.addView(mutedText(getString(R.string.hint_quiet_after_actions)), lp(bottom = 8))
        if (Build.VERSION.SDK_INT >= 33) {
            voiceCard.addView(switchRow(getString(R.string.switch_native_aec), prefs.nativeAecEnabled) {
                prefs.nativeAecEnabled = it
                AgentService.instance?.applySettings()
            })
            voiceCard.addView(mutedText(getString(R.string.hint_native_aec)), lp(bottom = 8))
        }
        voiceCard.addView(switchRow(getString(R.string.switch_quiet_auto_end), prefs.quietAutoEnd) { prefs.quietAutoEnd = it })
        voiceCard.addView(mutedText(getString(R.string.hint_quiet_auto_end)), lp(bottom = 8))
        voiceCard.addView(switchRow(getString(R.string.switch_yolo_mode), prefs.yoloMode) {
            prefs.yoloMode = it
            AgentService.instance?.applySettings()
            refresh()
        })
        voiceCard.addView(mutedText(getString(R.string.hint_yolo_mode)), lp(bottom = 6))
        settingsPage.addView(voiceCard, lp(bottom = 18))

        // ---- Section 3: Access (Required + Keep Alive) ----
        settingsPage.addView(sectionLabel(getString(R.string.section_required_access)), lp(bottom = 8))
        val accessCard = card()
        permList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        accessCard.addView(permList)
        accessCard.addView(divider(), lp(top = 6, bottom = 4))
        accessCard.addView(setupLink(getString(R.string.btn_fix_realme_perms)) {
            openAppInfo()
        }.apply {
            minHeight = dp(48f)
            gravity = Gravity.CENTER_VERTICAL
        })
        settingsPage.addView(accessCard, lp(bottom = 14))

        settingsPage.addView(sectionLabel(getString(R.string.section_optional_shortcuts)), lp(bottom = 8))
        val optAccessCard = card()
        optionalPermList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        optAccessCard.addView(optionalPermList)
        settingsPage.addView(optAccessCard, lp(bottom = 18))

        // ---- Section 4: Routines & More ----
        advancedToggle = TextView(this).apply {
            text = getString(R.string.advanced_toggle_closed)
            textSize = 13.5f
            setTextColor(textMuted)
            setPadding(dp(4f), dp(6f), dp(4f), dp(10f))
        }
        settingsPage.addView(advancedToggle)

        advancedBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        advancedToggle.attachGraphitePressFeedback(0.988f)
        advancedToggle.setOnClickListener {
            val show = advancedBody.visibility != View.VISIBLE
            settingsPage.beginGraphiteTransition()
            advancedBody.visibility = if (show) View.VISIBLE else View.GONE
            advancedToggle.text = getString(if (show) R.string.advanced_toggle_open else R.string.advanced_toggle_closed)
            if (show) {
                for (i in 0 until advancedBody.childCount) {
                    advancedBody.getChildAt(i).animateGraphiteEnter(index = i, offsetDp = 10f)
                }
            }
        }

        // Capabilities card inside collapsible section
        val capCard = card()
        capCard.addView(switchRow(getString(R.string.cap_teleport), prefs.teleportEnabled) { prefs.teleportEnabled = it })
        capCard.addView(switchRow(getString(R.string.cap_som), prefs.setOfMarks) { prefs.setOfMarks = it })
        capCard.addView(switchRow(getString(R.string.cap_macro), prefs.macroReplayEnabled) { prefs.macroReplayEnabled = it })
        capCard.addView(switchRow(getString(R.string.cap_brain), prefs.phoneBrainEnabled) { prefs.phoneBrainEnabled = it })
        capCard.addView(switchRow(getString(R.string.cap_fast_capture), prefs.fastScreenCapture) { prefs.fastScreenCapture = it })
        capCard.addView(mutedText(getString(R.string.hint_fast_capture)), lp(bottom = 8))
        capCard.addView(setupLink(getString(R.string.test_repeat)) {
            setActiveTab(AppTab.HOME, sync = false)
            repeatTap = true
            refresh()
        }, lp(bottom = 2))
        capCard.addView(setupLink(getString(R.string.speedcheck_open)) {
            startActivity(Intent(this, SpeedCheckActivity::class.java))
        }, lp(bottom = 2))
        capCard.addView(setupLink(getString(R.string.setup_help)) { showHelpDialog() }, lp(bottom = 8))
        val langField = cleanInput(getString(R.string.hint_speech_languages), prefs.languages)
        langField.setOnFocusChangeListener { _, has ->
            if (!has) prefs.languages = langField.text.toString().replace(" ", "").ifEmpty { "en-US,ar-JO" }
        }
        capCard.addView(langField, lp(top = 8))
        advancedBody.addView(capCard, lp(bottom = 14))

        // Teach-by-Showing card
        val routineCard = card()
        routineCard.addView(rowLabel(getString(R.string.label_routines)), lp(bottom = 8))
        val recRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val macroName = cleanInput(getString(R.string.hint_name), "")
        val recBtn = TextView(this).apply {
            text = getString(R.string.btn_record); textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(onAccent)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = rounded(accentRed, GraphitePalette.CORNER_RADIUS_DP)
            setOnClickListener {
                val svc = AgentService.instance ?: run {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_enable_controls_first), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val name = macroName.text.toString().trim().ifEmpty { getString(R.string.routine_default_name, memory.allMacros().size + 1) }
                macroName.setText("")
                svc.startRecordingMacro(name)
                moveTaskToBack(true)
            }
        }
        recRow.addView(macroName, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f) })
        recRow.addView(recBtn)
        routineCard.addView(recRow, lp(bottom = 8))
        macrosContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        routineCard.addView(macrosContainer)
        advancedBody.addView(routineCard, lp(bottom = 14))

        // Per-App Notes card
        val noteCard = card()
        noteCard.addView(rowLabel(getString(R.string.label_app_notes)), lp(bottom = 8))
        val noteApp = cleanInput(getString(R.string.hint_app_or_global), "global")
        val noteText = cleanInput(getString(R.string.hint_note), "")
        noteCard.addView(noteApp, lp(bottom = 6))
        val saveNoteRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val saveNoteBtn = TextView(this).apply {
            text = getString(R.string.btn_add); textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(onAccent)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = rounded(accentBlue, GraphitePalette.CORNER_RADIUS_DP)
            setOnClickListener {
                memory.setAppNote(noteApp.text.toString(), noteText.text.toString())
                noteText.setText("")
                renderMemory()
            }
        }
        saveNoteRow.addView(noteText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f) })
        saveNoteRow.addView(saveNoteBtn)
        noteCard.addView(saveNoteRow, lp(bottom = 8))
        notesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        noteCard.addView(notesContainer, lp(bottom = 10))
        val clearHistoryBtn = pillButton(getString(R.string.btn_clear_history), bgField) {
            AgentService.instance?.agent?.clearConversationHistory()
            Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
        }
        noteCard.addView(clearHistoryBtn, lp(top = 4))
        advancedBody.addView(noteCard)

        settingsPage.addView(advancedBody)

        // ---- Diagnostics & Device Capabilities (Realme readiness lives here, NOT on Home!) ----
        settingsPage.addView(sectionLabel(getString(R.string.diag_section_title)), lp(top = 14, bottom = 8))
        readinessBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        settingsPage.addView(readinessBox, lp(bottom = 12))
        val diagCard = card()
        diagnosticsBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        diagCard.addView(diagnosticsBody, lp(bottom = 8))
        diagCard.addView(pillButton(getString(R.string.diag_refresh), bgField) { renderDiagnosticsCard() })
        settingsPage.addView(diagCard, lp(bottom = 16))

        // ---- About ----
        settingsPage.addView(sectionLabel(getString(R.string.settings_section_about)), lp(bottom = 8))
        val aboutCard = card()
        aboutCard.addView(TextView(this).apply {
            text = getString(R.string.settings_about_version_fmt, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
        }, lp(bottom = 6))
        aboutCard.addView(setupLink(getString(R.string.update_check, BuildConfig.VERSION_NAME)) { checkForUpdate(asked = true) })
        settingsPage.addView(aboutCard, lp(bottom = 12))
        scrollRoot.addView(settingsPage)

        pageScroll = ScrollView(this).apply {
            isFillViewport = true
            visibility = View.GONE
            addView(scrollRoot)
        }
        bottomNavBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = skyDrawable
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(homePage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(pageScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bottomNavBox, LinearLayout.LayoutParams(-1, -2))
        }
        frame.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            v.setPadding(0, bars.top, 0, maxOf(bars.bottom, keyboard))
            insets
        }
        setContentView(frame)
        setActiveTab(activeTab, sync = false)
    }

    internal fun setActiveTab(tab: AppTab, sync: Boolean = true) {
        val changed = activeTab != tab
        activeTab = tab
        val onHome = tab == AppTab.HOME
        skyDrawable.setCalmMode(!onHome)
        homePage.visibility = if (onHome) View.VISIBLE else View.GONE
        pageScroll.visibility = if (onHome) View.GONE else View.VISIBLE
        assistantPage.visibility = if (tab == AppTab.ASSISTANT) View.VISIBLE else View.GONE
        modelsPage.visibility = if (tab == AppTab.MODELS) View.VISIBLE else View.GONE
        settingsPage.visibility = if (tab == AppTab.SETTINGS) View.VISIBLE else View.GONE
        renderBottomNav()
        if (Build.VERSION.SDK_INT >= 33) {
            if (!onHome && !backCallbackRegistered) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    settingsBackCallback,
                )
                backCallbackRegistered = true
            } else if (onHome && backCallbackRegistered) {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(settingsBackCallback)
                backCallbackRegistered = false
            }
        }
        if (sync) {
            refresh()
            if (!onHome && changed) pageScroll.post { pageScroll.scrollTo(0, 0) }
        }
    }

    private fun renderBottomNav() {
        bottomNavBox.removeAllViews()
        bottomNavBox.addView(buildBottomNavBar(activeTab) { setActiveTab(it) })
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (activeTab != AppTab.HOME) {
            setActiveTab(AppTab.HOME)
        } else {
            super.onBackPressed()
        }
    }

    private fun handleStartOrStopTap() {
        val svc = AgentService.instance ?: run {
            openAccessibilitySettings()
            return
        }
        if (svc.sessionOn) {
            svc.endSession("hub")
            refresh()
            return
        }
        if (!prefs.hasActiveCredentials) {
            refresh()
            return
        }
        val wantVoice = prefs.micMode != "type"
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (wantVoice && !hasMic) {
            pendingStartAfterMicGrant = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC_AND_START)
            return
        }
        launchSessionWithOptionalProjection(svc, wantVoice)
    }

    private fun submitRequest(svc: AgentService, text: String) {
        if (!svc.sessionOn) {
            pendingRequest = text
            launchSessionWithOptionalProjection(svc, false)
        } else {
            moveTaskToBack(true)
            svc.agent.handle(text)
        }
    }

    private fun deliverPending(svc: AgentService) {
        val text = pendingRequest ?: return
        pendingRequest = null
        if (svc.sessionOn) svc.agent.handle(text)
    }

    /** Asks for the whole screen only. With one shared app, PhoneDive would see nothing in other apps. */
    private fun wholeScreenRequest(mgr: android.media.projection.MediaProjectionManager): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mgr.createScreenCaptureIntent(
                android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay(),
            )
        } else {
            mgr.createScreenCaptureIntent()
        }

    private fun launchSessionWithOptionalProjection(svc: AgentService, wantVoice: Boolean) {
        val wantProjection = ((prefs.provider == "skydive" && prefs.skydiveSignedIn) || prefs.fastScreenCapture) &&
            !svc.projectionStream.isActive && svc.pendingProjectionIntent == null
        if (wantProjection) {
            val mgr = getSystemService(android.media.projection.MediaProjectionManager::class.java)
            val request = pendingRequest
            pendingRequest = null
            if (!shareRequest.begin(prefs.provider, wantVoice, request)) return
            if (mgr == null || runCatching {
                    startActivityForResult(wholeScreenRequest(mgr), REQ_MEDIA_PROJECTION)
                }.isFailure) {
                shareRequest.finish(prefs.provider, false, false)
                Toast.makeText(this, R.string.share_failed, Toast.LENGTH_LONG).show()
            }
            return
        }
        svc.startSession(listenNow = wantVoice)
        moveTaskToBack(true)
        deliverPending(svc)
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MEDIA_PROJECTION) {
            val request = shareRequest.finish(prefs.provider, resultCode == RESULT_OK, data != null)
            val svc = AgentService.instance
            if (request == null || data == null || svc == null || svc.sessionOn || !prefs.hasActiveCredentials) {
                Toast.makeText(this, R.string.share_cancelled, Toast.LENGTH_LONG).show()
                return
            }
            pendingRequest = request.text
            svc.startSession(listenNow = request.voice && prefs.micMode != "type", projectionIntent = data)
            moveTaskToBack(true)
            deliverPending(svc)
            refresh()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC_AND_START && pendingStartAfterMicGrant) {
            pendingStartAfterMicGrant = false
            val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!granted) { refresh(); return }
            AgentService.instance?.let { svc ->
                launchSessionWithOptionalProjection(svc, prefs.micMode != "type")
            }
        }
        if (requestCode == REQ_SETUP_MIC &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        ) {
            // Android does not show the dialog again after a permanent refusal.
            micBlocked = true
        }
        refresh()
    }

    /** Opens the Accessibility settings. The service brings PhoneDive back when the user turns it on. */
    private fun openAccessibilitySettings() {
        prefs.accessSetupAt = System.currentTimeMillis()
        // These extras make the Settings app scroll to the PhoneDive entry and highlight it.
        val entry = "$packageName/${AgentService::class.java.name}"
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", entry)
            putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", entry) })
        })
    }

    private fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun isBatteryUnrestricted(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestUnrestrictedBattery() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        try {
            startActivity(direct)
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
        }
    }

    override fun onResume() {
        super.onResume()
        AgentService.onStateChanged = { runOnUiThread { refresh() } }
        memory.load()
        continueRestriction()
        refresh()
        checkForUpdate()
    }

    override fun onPause() {
        AgentService.onStateChanged = null
        super.onPause()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallbackRegistered) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(settingsBackCallback)
            backCallbackRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    internal fun refresh() {
        val access = AgentService.instance != null
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val on = AgentService.instance?.sessionOn == true

        (statusDot.background as GradientDrawable).setColor(when {
            on -> accentGreen
            !setupRequired(access, mic) -> accentBlue
            else -> accentRed
        })
        statusBadge.text = getString(when {
            on -> R.string.status_active
            !setupRequired(access, mic) -> R.string.status_ready
            else -> R.string.status_setup
        })
        statusPill.visibility = if (on || setupRequired(access, mic)) View.VISIBLE else View.GONE

        homeHeadline.text = getString(when {
            !access -> R.string.btn_enable_controls
            on -> R.string.hero_headline_active
            else -> R.string.hero_headline_ready
        })
        homeModelLine.text = getString(R.string.home_model_line_fmt, Assistants.currentName(prefs))

        startButton.text = getString(when {
            !access -> R.string.btn_enable_controls
            on -> R.string.btn_stop_session
            else -> R.string.btn_start_diving
        })
        startButton.background = when {
            !access -> diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle, bgCard)
            on -> diveGradientPill(d, accentRed, accentRed, GraphitePalette.CORNER_RADIUS_DP)
            else -> diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP)
        }
        startButton.setTextColor(if (!access) textPrimary else onAccent)
        startButton.applySkyElevation(0f)

        val lastFault = AgentService.lastFault
        homeResultText.text = when {
            lastFault != null -> lastFault.detail
            on -> getString(R.string.home_result_active)
            else -> getString(R.string.home_result_idle)
        }
        homeResultText.setTextColor(if (lastFault != null) accentRed else textMuted)

        renderSetupBanner(access, mic)
        renderUpdateCard()
        val homeReady = on || !setupRequired(access, mic)
        homeMain.visibility = if (homeReady) View.VISIBLE else View.GONE
        renderFaultCard()
        renderAssistantTab()
        renderLocalAiCard()
        renderReadinessCard(access, mic)
        renderDiagnosticsCard()
        renderShortcutTip(access, mic)
        renderSuggestions()
        privacyLine.text = getString(R.string.privacy_short_fmt, Assistants.provider(prefs.provider).title)
        renderAppLanguageControls()
        renderProviders()
        renderVoiceControls()
        renderPermissions()
        renderMemory()
        renderBottomNav()
        PhoneDiveWidget.updateAll(this)
        PhoneDiveLargeWidget.updateAll(this)
    }

    private fun renderAssistantTab() {
        val svc = AgentService.instance
        val active = svc?.sessionOn == true
        assistantStatusText.text = when {
            active -> getString(R.string.home_result_active)
            else -> getString(R.string.assistant_history_empty)
        }
        assistantHistoryBox.removeAllViews()
        val summary = svc?.agent?.lastTaskSummary?.takeIf { it.isNotBlank() }
        if (summary != null) {
            assistantHistoryBox.addView(TextView(this).apply {
                text = summary
                textSize = 13f
                setTextColor(textPrimary)
                setPadding(0, dp(2f), 0, dp(6f))
            })
        }
    }

    private fun renderLocalAiCard() {
        localAiCard.removeAllViews()
        val hasVad = runCatching { assets.list("vad")?.any { it.endsWith(".onnx") } == true }.getOrDefault(false)
        val hasWake = runCatching { assets.list("wakeword")?.any { it.endsWith(".onnx") } == true }.getOrDefault(false)
        val (speech, llm) = DeviceCapabilityRegistry.evaluateLocalAi(hasVad, hasWake)
        localAiCard.addView(TextView(this).apply {
            text = getString(R.string.models_local_speech_fmt, speech.value ?: "none", speech.status.name)
            textSize = 13f
            setTextColor(textPrimary)
        }, lp(bottom = 4))
        localAiCard.addView(TextView(this).apply {
            text = getString(R.string.models_local_llm_fmt, llm.value ?: "not_bundled", llm.status.name)
            textSize = 13f
            setTextColor(textMuted)
        }, lp(bottom = 4))
        localAiCard.addView(mutedText(llm.limitations))
    }

    private fun renderDiagnosticsCard() {
        diagnosticsBody.removeAllViews()
        val snap = DeviceCapabilityRegistry.collect(
            ctx = this,
            accessibilityConnected = AgentService.instance != null,
            inMultiWindow = inMultiWindow,
        )
        snap.entries.forEach { entry ->
            diagnosticsBody.addView(TextView(this).apply {
                text = "${entry.key}: ${entry.value ?: entry.status.name} [${entry.status.name}]"
                textSize = 12f
                setTextColor(if (entry.status == CapabilityStatus.VERIFIED) textPrimary else textMuted)
                setPadding(0, dp(3f), 0, dp(3f))
            })
        }
    }

    private fun renderReadinessCard(access: Boolean, mic: Boolean) {
        readinessBox.removeAllViews()
        val status = RealmeReadiness.Status(
            accessibility = access,
            mic = mic,
            batteryUnrestricted = isBatteryUnrestricted(),
            notifications = notificationsEnabled(),
        )
        readinessBox.addView(buildRealmeReadinessCard(
            status = status,
            onAccessibility = { openAccessibilitySettings() },
            onMic = {
                if (mic || micBlocked) openAppInfo()
                else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_SETUP_MIC)
            },
            onBattery = { requestUnrestrictedBattery() },
            onAlerts = { openAppInfo() },
        ))
    }

    private fun switchAppLanguage(code: String) {
        if (prefs.appLanguage == code) return
        prefs.appLanguage = code
        PhoneDiveWidget.updateAll(this)
        PhoneDiveLargeWidget.updateAll(this)
        TileService.requestListeningState(this, ComponentName(this, StartTile::class.java))
        AgentService.instance?.applySettings()
        recreate()
    }

    private fun setDarkMode(dark: Boolean) {
        if (AppTheme.isDark == dark && prefs.darkMode == dark) return
        AppTheme.setDark(this, dark)
        recreate()
    }

    private fun renderAppLanguageControls() {
        appLangBar.removeAllViews()
        listOf(
            Strings.LANG_EN to getString(R.string.lang_english),
            Strings.LANG_AR to getString(R.string.lang_arabic),
        ).forEach { (code, label) ->
            appLangBar.addView(segmentBtn(label, prefs.appLanguage == code) {
                switchAppLanguage(code)
            })
        }
        appLangHint.text = getString(
            if (prefs.appLanguage == Strings.LANG_AR) R.string.hint_app_language_ar else R.string.hint_app_language_en
        )

        themeModeBar.removeAllViews()
        listOf(
            true to getString(R.string.theme_dark),
            false to getString(R.string.theme_light),
        ).forEach { (dark, label) ->
            themeModeBar.addView(segmentBtn(label, AppTheme.isDark == dark) {
                setDarkMode(dark)
            })
        }
        themeModeHint.text = getString(
            if (AppTheme.isDark) R.string.hint_theme_dark else R.string.hint_theme_light
        )

        textScaleBar.removeAllViews()
        listOf(
            "normal" to getString(R.string.text_scale_normal),
            "large" to getString(R.string.text_scale_large),
            "xlarge" to getString(R.string.text_scale_xlarge),
        ).forEach { (scale, label) ->
            textScaleBar.addView(segmentBtn(label, prefs.textScale == scale) {
                prefs.textScale = scale
                renderAppLanguageControls()
            })
        }

        choiceTimeoutBar.removeAllViews()
        listOf(
            30 to getString(R.string.timeout_30s),
            45 to getString(R.string.timeout_45s),
            90 to getString(R.string.timeout_90s),
        ).forEach { (sec, label) ->
            choiceTimeoutBar.addView(segmentBtn(label, prefs.askTimeoutSec == sec) {
                prefs.askTimeoutSec = sec
                renderAppLanguageControls()
            })
        }
    }

    private enum class SetupStep(val titleRes: Int) {
        TEST(R.string.test_title),
        MIC(R.string.setup_step_mic),
        AI(R.string.setup_step_ai),
        BLOCK(R.string.setup_step_block),
        ACCESS(R.string.setup_step_access),
    }

    /** The user asked for the tap test in the settings. It is not a required step. */
    private var repeatTap = false

    /** The required steps in order. Type Only mode needs no microphone. */
    private fun setupSteps(access: Boolean, mic: Boolean): List<Pair<SetupStep, Boolean>> = buildList {
        if (RestrictedSettings.mayBlock(this@MainActivity)) add(SetupStep.BLOCK to (access || prefs.restrictedStage >= 2))
        add(SetupStep.ACCESS to access)
        if (repeatTap) add(SetupStep.TEST to false)
        add(SetupStep.AI to prefs.hasActiveCredentials)
        if (prefs.micMode != "type") add(SetupStep.MIC to mic)
    }

    private fun setupRequired(access: Boolean, mic: Boolean) = setupSteps(access, mic).any { !it.second }

    /** The setup shows one step at a time. The battery step is optional and comes last. */
    private fun renderSetupBanner(access: Boolean, mic: Boolean) {
        val steps = setupSteps(access, mic)
        val current = steps.indexOfFirst { !it.second }
        if (current < 0) {
            setupBanner.removeAllViews()
            if (!prefs.finishedPractice) {
                lastSetupBannerKey = ""
                lastExpandedStepKey = ""
                setupBanner.visibility = View.GONE
                return
            }
            if (isBatteryUnrestricted() || prefs.dismissedBatteryTip) {
                lastSetupBannerKey = ""
                lastExpandedStepKey = ""
                setupBanner.visibility = View.GONE
            } else {
                val batteryKey = "battery_tip"
                val shouldAnimate = lastSetupBannerKey != batteryKey
                lastSetupBannerKey = batteryKey
                lastExpandedStepKey = ""
                if (shouldAnimate) setupBanner.beginGraphiteTransition()
                setupBanner.visibility = View.VISIBLE
                val tipCard = batteryTipCard()
                setupBanner.addView(tipCard)
                if (shouldAnimate) tipCard.animateGraphitePopIn()
            }
            return
        }
        if (mic) micBlocked = false
        val stepKey = "step_${steps[current].first.name}_${current}_${steps.size}"
        val expandKey = "${stepKey}_${showKeyEntry}_${showMoreAi}_${micBlocked}"
        val bannerChanged = lastSetupBannerKey != stepKey
        val expandedChanged = lastExpandedStepKey != expandKey
        val animateCard = lastSetupBannerKey.isEmpty()
        lastSetupBannerKey = stepKey
        lastExpandedStepKey = expandKey

        if (bannerChanged || expandedChanged) setupBanner.beginGraphiteTransition()
        setupBanner.removeAllViews()
        setupBanner.visibility = View.VISIBLE
        val box = card()
        val setupHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        setupHead.addView(DiveCloudView(this), LinearLayout.LayoutParams(dp(64f), dp(64f)).apply { marginEnd = dp(12f) })
        val setupTitles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        setupTitles.addView(TextView(this).apply {
            text = getString(R.string.setup_title); textSize = 19f; setTextColor(textPrimary); setTypeface(typeface, Typeface.BOLD)
        })
        setupTitles.addView(TextView(this).apply {
            text = getString(R.string.setup_step_of, current + 1, steps.size); textSize = 12.5f; setTextColor(textMuted)
            setTypeface(typeface, Typeface.BOLD)
        }, lp(top = 2))
        setupHead.addView(setupTitles)
        box.addView(setupHead, lp(bottom = 12))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        steps.forEachIndexed { i, (_, done) ->
            val seg = View(this).apply {
                background = when {
                    done -> rounded(accentGreen, 999f)
                    i == current -> diveGradientPill(d, DivePalette.SKY_START, DivePalette.SKY_DEEP)
                    else -> rounded(strokeSubtle, 999f)
                }
            }
            bar.addView(seg, LinearLayout.LayoutParams(0, dp(5f), 1f).apply { if (i < steps.size - 1) marginEnd = dp(6f) })
            if (bannerChanged && i == current && !GraphitePalette.isReducedMotion(this)) {
                seg.pivotX = 0f
                seg.scaleX = 0.2f
                seg.animate().scaleX(1f).setDuration(GraphitePalette.MOTION_MS).start()
            }
        }
        box.addView(bar, lp(bottom = 12))
        steps.forEachIndexed { i, (step, done) ->
            if (i == current) {
                val activeView = currentStepView(step, animateEntries = bannerChanged || expandedChanged)
                box.addView(activeView, lp(bottom = 8))
                if (bannerChanged) activeView.animateGraphitePopIn()
            } else {
                val rowView = TextView(this).apply {
                    text = (if (done) "✓  " else "○  ") + getString(step.titleRes)
                    textSize = 14f
                    setTextColor(if (done) accentGreen else textMuted)
                    setPadding(dp(2f), dp(6f), dp(2f), dp(6f))
                }
                box.addView(rowView, lp(bottom = 4))
                if (bannerChanged) rowView.animateGraphiteEnter(index = i, offsetDp = 8f)
            }
        }
        setupBanner.addView(box)
        if (animateCard) box.animateGraphitePopIn()
    }

    private fun currentStepView(step: SetupStep, animateEntries: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15f), dp(14f), dp(15f), dp(14f))
        background = diveFieldDrawable(d, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle)
        addView(TextView(this@MainActivity).apply {
            text = getString(step.titleRes); textSize = 16f; setTextColor(textPrimary); setTypeface(typeface, Typeface.BOLD)
        }, lp(bottom = 4))
        when (step) {
            SetupStep.TEST -> {
                addView(setupDetail(getString(R.string.test_note)), lp(bottom = 10))
                val target = Button(this@MainActivity).apply {
                    text = getString(R.string.test_target); isAllCaps = false; textSize = 14.5f
                    setTextColor(accentBlueDeep); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                    background = diveQuietPill(d, 16f)
                    setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
                }
                var touchedAt: Long? = null
                target.setOnClickListener { touchedAt = android.os.SystemClock.uptimeMillis() }
                addView(target)
                val run = pillButton(getString(R.string.test_title), accentBlue) {}
                run.setOnClickListener {
                    val svc = AgentService.instance ?: return@setOnClickListener
                    val rect = android.graphics.Rect()
                    if (!hasWindowFocus() || !target.getGlobalVisibleRect(rect) ||
                        rect.height() != target.height || rect.width() != target.width) {
                        Toast.makeText(this@MainActivity, R.string.test_visible, Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val origin = IntArray(2).also { target.getLocationOnScreen(it) }
                    val x = origin[0] + target.width / 2f
                    val y = origin[1] + target.height / 2f
                    run.isEnabled = false
                    touchedAt = null
                    val began = android.os.SystemClock.uptimeMillis()
                    scope.launch {
                        val sent = kotlinx.coroutines.withTimeoutOrNull(2500L) {
                            svc.executor.testTap(x, y)
                        } == true
                        kotlinx.coroutines.delay(200)
                        val stable = target.isAttachedToWindow && hasWindowFocus() &&
                            origin.contentEquals(IntArray(2).also { target.getLocationOnScreen(it) })
                        val elapsed = (touchedAt ?: android.os.SystemClock.uptimeMillis()) - began
                        val ok = sent && touchedAt != null && elapsed in 0..2500 && stable && svc === AgentService.instance
                        L.i("PhoneDive", "PD_METRIC test_tap_ms=$elapsed ok=${if (ok) 1 else 0}")
                        Toast.makeText(this@MainActivity, if (ok) R.string.test_passed else R.string.test_uncertain, Toast.LENGTH_LONG).show()
                        run.isEnabled = true
                        if (ok) {
                            prefs.verifiedTapMs = elapsed
                            prefs.tapChecked = true
                            repeatTap = false
                            refresh()
                        }
                    }
                }
                addView(run, lp(top = 8))
                addView(setupLink(getString(R.string.btn_not_now)) { repeatTap = false; refresh() })
            }
            SetupStep.MIC -> {
                addView(setupDetail(getString(if (micBlocked) R.string.setup_mic_blocked_desc else R.string.setup_mic_desc)), lp(bottom = 10))
                addView(pillButton(getString(if (micBlocked) R.string.btn_open_app_settings else R.string.btn_allow_mic), accentBlue) {
                    if (micBlocked) openAppInfo()
                    else requestPermissions(
                        arrayOf(Manifest.permission.RECORD_AUDIO), REQ_SETUP_MIC
                    )
                })
                addView(setupLink(getString(R.string.link_type_instead)) { prefs.micMode = "type"; refresh() }, lp(top = 6))
            }
            SetupStep.AI -> {
                addView(setupDetail(getString(R.string.setup_ai_desc)), lp(bottom = 10))
                addView(aiChoice("skydive", "ChatGPT", getString(R.string.setup_ai_chatgpt_about)) {
                    signInForSetup(R.string.skydive_opening, "skydive") { skydiveAuth.signIn(this@MainActivity) }
                }, lp(bottom = 8))
                addView(aiChoice("gemini_live", "Google Gemini", getString(R.string.setup_ai_gemini_about), getString(R.string.setup_ai_free)) {
                    showKeyEntry = !showKeyEntry
                    refresh()
                }, lp(bottom = 8))
                if (showKeyEntry) {
                    val keyLink = setupLink(getString(R.string.link_get_free_gemini_key)) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                    }
                    addView(keyLink)
                    val keyField = cleanInput(getString(R.string.hint_paste_gemini_key), "", secret = true)
                    val saveRow = keySaveRow(keyField, getString(R.string.btn_save)) {
                        keyField.text.toString().trim().takeIf { it.isNotEmpty() }?.let { saveSetupKey(it) }
                    }
                    addView(saveRow, lp(top = 4, bottom = 8))
                    if (animateEntries) {
                        keyLink.animateGraphiteEnter(index = 0, offsetDp = 6f)
                        saveRow.animateGraphiteEnter(index = 1, offsetDp = 8f)
                    }
                }
                if (showMoreAi) {
                    val moreChoice = aiChoice("chatgpt", getString(R.string.setup_ai_single), getString(R.string.setup_ai_single_about)) {
                        signInForSetup(R.string.toast_opening_chatgpt, "chatgpt") { chatGptAuth.signIn(this@MainActivity) }
                    }
                    addView(moreChoice)
                    if (animateEntries) moreChoice.animateGraphiteEnter(index = 0, offsetDp = 8f)
                } else {
                    addView(setupLink(getString(R.string.setup_ai_more)) { showMoreAi = true; refresh() })
                }
            }
            SetupStep.BLOCK -> addBlockStep(animateEntries)
            SetupStep.ACCESS -> {
                addView(setupDetail(getString(R.string.setup_access_desc) + samsungHint()), lp(bottom = 10))
                addView(pillButton(getString(R.string.btn_open_accessibility), accentBlue) { openAccessibilitySettings() }, lp(bottom = 12))
                addGuidePicture(
                    if (usesVivoPictures()) R.drawable.guide_vivo_switch else R.drawable.guide_switch,
                    R.string.setup_access_desc,
                    animateIndex = if (animateEntries) 1 else null,
                )
                addView(setupDetail(getString(R.string.setup_picture_note)).apply { textSize = 11.5f })
                if (RestrictedSettings.mayBlock(this@MainActivity)) {
                    addView(setupLink(getString(R.string.setup_block_again)) { prefs.restrictedStage = 0; refresh() }, lp(top = 6))
                }
            }
        }
    }

    /** A wrong key would show only later, as a failed first session. */
    private fun saveSetupKey(key: String) {
        if (checkingKey) return
        checkingKey = true
        scope.launch {
            val refused = Http.geminiRefuses(key)
            checkingKey = false
            if (refused) {
                Toast.makeText(this@MainActivity, R.string.setup_key_refused, Toast.LENGTH_LONG).show()
                return@launch
            }
            prefs.geminiKey = key
            if (!prefs.hasActiveCredentials) prefs.provider = "gemini_live"
            refresh()
        }
    }

    private fun signInForSetup(openingRes: Int, provider: String, signIn: suspend () -> Unit) {
        scope.launch {
            Toast.makeText(this@MainActivity, getString(openingRes), Toast.LENGTH_SHORT).show()
            runCatching { signIn() }
                .onSuccess { prefs.provider = provider; refresh() }
                .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
        }
    }

    /** One AI to pick. The whole row is the button. */
    private fun aiChoice(provider: String, name: String, about: String, badge: String? = null, onClick: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(13f), dp(14f), dp(13f))
            background = rounded(bgField, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle)
            addView(iconView(Assistants.provider(provider).icon, accentBlue), LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(12f) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = name; textSize = 15f; setTextColor(textPrimary); setTypeface(typeface, Typeface.BOLD)
                    })
                    if (badge != null) addView(TextView(this@MainActivity).apply {
                        text = badge; textSize = 11f; setTextColor(onAccent); setTypeface(typeface, Typeface.BOLD)
                        setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
                        background = rounded(accentBlue, GraphitePalette.CORNER_RADIUS_DP)
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) })
                })
                addView(TextView(this@MainActivity).apply { text = about; textSize = 12.5f; setTextColor(textMuted) }, lp(top = 2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            isClickable = true
            isFocusable = true
            attachGraphitePressFeedback()
            setOnClickListener { onClick() }
        }

    private fun samsungHint() =
        if (AccessGuide.current().isSamsung) "\n\n" + getString(R.string.setup_samsung_hint) else ""

    /**
     * Android restricts the Accessibility switch of an app from a website. App info shows the menu that removes the
     * restriction only after the user has tapped the restricted switch once, so the tap comes first. When the user
     * comes back from that tap, [continueRestriction] opens App info.
     */
    private fun LinearLayout.addBlockStep(animateEntries: Boolean = false) {
        addView(setupDetail(getString(R.string.setup_block_desc)), lp(bottom = 10))
        addView(TextView(this@MainActivity).apply {
            text = getString(R.string.setup_block_steps, RestrictedSettings.menuLabel(this@MainActivity))
            textSize = 14.5f; setLineSpacing(dp(4f).toFloat(), 1f); setTextColor(textPrimary)
        }, lp(bottom = 12))
        addView(pillButton(getString(R.string.setup_step_block), accentBlue) {
            prefs.restrictedStage = 1
            Toast.makeText(this@MainActivity, R.string.setup_block_toast_tap, Toast.LENGTH_LONG).show()
            openAccessibilitySettings()
        }, lp(bottom = 12))
        val vivo = usesVivoPictures()
        addGuidePicture(
            if (vivo) R.drawable.guide_vivo_tap else R.drawable.guide_block_tap,
            R.string.setup_block_toast_tap,
            animateIndex = if (animateEntries) 1 else null,
        )
        addGuidePicture(
            if (vivo) R.drawable.guide_vivo_allow else R.drawable.guide_block_allow,
            R.string.setup_step_block,
            animateIndex = if (animateEntries) 2 else null,
        )
        addView(setupDetail(getString(R.string.setup_picture_note)).apply { textSize = 11.5f })
        addView(setupLink(getString(R.string.setup_block_skip_tap)) { openRestrictionMenu() }, lp(top = 6))
    }

    private fun continueRestriction() {
        if (prefs.restrictedStage == 1 && AgentService.instance == null) openRestrictionMenu()
    }

    private fun openRestrictionMenu() {
        prefs.restrictedStage = 2
        Toast.makeText(this, getString(R.string.setup_block_toast_menu, RestrictedSettings.menuLabel(this)), Toast.LENGTH_LONG).show()
        openAppInfo()
    }

    /** The vivo pictures are in English. */
    private fun usesVivoPictures() =
        android.os.Build.MANUFACTURER.equals("vivo", ignoreCase = true) && prefs.appLanguage == Strings.LANG_EN

    /** A marked screenshot of the Settings screen that the user sees next. */
    private fun LinearLayout.addGuidePicture(picture: Int, description: Int, animateIndex: Int? = null) {
        val img = ImageView(this@MainActivity).apply {
            setImageResource(picture)
            adjustViewBounds = true
            contentDescription = getString(description)
            background = rounded(bgCard, GraphitePalette.CORNER_RADIUS_DP)
            foreground = rounded(Color.TRANSPARENT, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle)
            clipToOutline = true
        }
        addView(img, lp(bottom = 8))
        if (animateIndex != null) img.animateGraphiteEnter(index = animateIndex, offsetDp = 10f)
    }

    /** Asks GitHub for the newest version at most twice a day, or at once when the user asks. */
    private fun checkForUpdate(asked: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!asked && now - prefs.updateCheckedAt < Updates.CHECK_EVERY_MS) return
        scope.launch {
            val latest = Updates.latest()
            if (latest != null) {
                prefs.updateCheckedAt = now
                prefs.latestVersion = latest
                if (asked) prefs.laterVersion = ""
                renderUpdateCard()
            }
            if (asked) Toast.makeText(this@MainActivity, getString(when {
                latest == null -> R.string.update_no_answer
                Updates.isNewer(latest, BuildConfig.VERSION_NAME) -> R.string.update_title
                else -> R.string.update_none
            }, latest), Toast.LENGTH_LONG).show()
        }
    }

    private fun renderUpdateCard() {
        updateBox.removeAllViews()
        val latest = prefs.latestVersion
        val show = Updates.isNewer(latest, BuildConfig.VERSION_NAME) && prefs.laterVersion != latest &&
            AgentService.instance?.sessionOn != true
        if (!show) {
            lastUpdateKey = ""
            updateBox.visibility = View.GONE
            return
        }
        val shouldAnimate = lastUpdateKey != latest
        lastUpdateKey = latest
        updateBox.visibility = View.VISIBLE
        val updateCard = card().apply {
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.update_title, latest); textSize = 16f
                setTextColor(textPrimary); setTypeface(typeface, Typeface.BOLD)
            }, lp(bottom = 4))
            addView(setupDetail(getString(R.string.update_desc)), lp(bottom = 10))
            addView(pillButton(getString(R.string.update_button), accentBlue) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.APK_URL)))
            })
            addView(setupLink(getString(R.string.btn_not_now)) { prefs.laterVersion = latest; renderUpdateCard() }, lp(top = 6))
        }
        updateBox.addView(updateCard, lp(bottom = 14))
        if (shouldAnimate) updateCard.animateGraphitePopIn()
    }

    private fun batteryTipCard() = card().apply {
        addView(TextView(this@MainActivity).apply {
            text = getString(R.string.battery_tip_title); textSize = 15f
            setTextColor(textPrimary); setTypeface(typeface, Typeface.BOLD)
        }, lp(bottom = 4))
        addView(setupDetail(getString(R.string.battery_tip_desc)), lp(bottom = 10))
        addView(pillButton(getString(R.string.btn_allow), accentBlue) { requestUnrestrictedBattery() })
        addView(setupLink(getString(R.string.btn_not_now)) { prefs.dismissedBatteryTip = true; refresh() }, lp(top = 6))
    }

    private fun setupDetail(s: String) = TextView(this).apply {
        text = s; textSize = 13.5f; setTextColor(textMuted); setLineSpacing(dp(2f).toFloat(), 1f)
    }

    private fun setupLink(s: String, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 13.5f; gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD); setTextColor(accentBlueDeep)
        setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
        setOnClickListener { onClick() }
    }

    private fun renderShortcutTip(access: Boolean, mic: Boolean) {
        shortcutTipBox.removeAllViews()
        val batteryCardShows = !isBatteryUnrestricted() && !prefs.dismissedBatteryTip
        if (!access || !mic || !prefs.hasActiveCredentials || prefs.dismissedShortcutTip || batteryCardShows) {
            shortcutTipBox.visibility = View.GONE
            return
        }
        shortcutTipBox.visibility = View.VISIBLE
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(TextView(this).apply {
            text = getString(R.string.tile_tip)
            textSize = 13.5f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accentBlueDeep)
            setPadding(dp(8f), 0, dp(4f), 0)
            setOnClickListener { addQuickSettingsTile() }
        })
        row.addView(iconView(R.drawable.ic_close, textHint).apply {
            contentDescription = getString(R.string.btn_not_now)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            setOnClickListener { prefs.dismissedShortcutTip = true; refresh() }
        }, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        shortcutTipBox.addView(row, lp(top = 6))
    }

    /** Android asks the user, then adds the tile. The tip goes away when the tile is there. */
    private fun addQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, R.string.shortcut_tip_desc, Toast.LENGTH_LONG).show()
            return
        }
        val bar = getSystemService(StatusBarManager::class.java) ?: return
        bar.requestAddTileService(
            ComponentName(this, StartTile::class.java),
            getString(R.string.app_name),
            Icon.createWithResource(this, R.drawable.ic_mic),
            mainExecutor,
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                prefs.dismissedShortcutTip = true
                refresh()
            } else if (result >= StatusBarManager.TILE_ADD_REQUEST_ERROR_MISMATCHED_PACKAGE) {
                Toast.makeText(this, R.string.shortcut_tip_desc, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showHelpDialog() {
        AlertDialog.Builder(this, dialogTheme).setTitle(R.string.setup_help).setMessage(R.string.setup_help_body)
            .setPositiveButton(R.string.btn_open_app_settings) { _, _ -> openAppInfo() }
            .setNeutralButton(R.string.help_preview) { _, _ ->
                val report = "PhoneDive " + BuildConfig.VERSION_NAME + " · Android API " + android.os.Build.VERSION.SDK_INT +
                    "\nControls: " + (AgentService.instance != null) +
                    "\nMicrophone permission: " + (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) +
                    "\nType only: " + (prefs.micMode == "type") + "\nTap verified: " + prefs.tapChecked +
                    (AgentService.lastFault?.let { "\nLast code: ${it.label}" } ?: "") +
                    if (prefs.verifiedTapMs >= 0) "\nPD_METRIC test_tap_ms=" + prefs.verifiedTapMs + " ok=1" else ""
                AlertDialog.Builder(this, dialogTheme).setTitle(R.string.help_preview).setMessage(report)
                    .setPositiveButton(R.string.help_copy) { _, _ ->
                        getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("PhoneDive", report))
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** One row of requests to tap. The practice task comes first until the user tried it. */
    private fun renderSuggestions() {
        suggestionRow.removeAllViews()
        if (!prefs.finishedPractice) {
            val label = getString(if (practiceStarted) R.string.practice_next else R.string.practice_first)
            suggestionRow.addView(suggestion(label, R.drawable.ic_calculate) {
                if (practiceStarted) prefs.finishedPractice = true else practiceStarted = true
            })
        }
        suggestionRow.addView(suggestion(getString(R.string.starter_battery), R.drawable.ic_battery))
        suggestionRow.addView(suggestion(getString(R.string.starter_open_youtube), R.drawable.ic_play))
        suggestionRow.addView(suggestion(getString(R.string.starter_open_whatsapp), R.drawable.ic_chat))
        suggestionRow.addView(suggestion(getString(R.string.starter_open_settings), R.drawable.ic_settings))
    }

    private fun suggestion(prompt: String, icon: Int, onSent: () -> Unit = {}) = chip(prompt, icon, menu = false) {
        AgentService.instance?.let { svc ->
            onSent()
            submitRequest(svc, prompt)
            renderSuggestions()
        } ?: openAccessibilitySettings()
    }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) } }

    // ---- Home chips: the current choice is also the control for it ----

    private fun chip(label: String, icon: Int, menu: Boolean = true, primary: Boolean = false, onClick: (View) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48f)
        setPaddingRelative(dp(if (primary) 16f else 13f), 0, dp(if (menu) 9f else 15f), 0)
        background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, if (primary) accentBlue else strokeSubtle, bgCard)
        applySkyElevation(0f)
        val iconSize = dp(if (primary) 20f else 17f)
        addView(iconView(icon, if (primary) accentBlueDeep else textMuted), LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = dp(8f) })
        contentDescription = label
        addView(TextView(this@MainActivity).apply {
            text = label
            textSize = if (primary) 15.5f else 13.5f
            maxLines = 1
            maxWidth = dp(if (primary) 220f else if (menu) 104f else 190f)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(textPrimary)
            setTypeface(typeface, Typeface.BOLD)
        })
        if (menu) addView(iconView(R.drawable.ic_expand, textMuted), LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginStart = dp(2f) })
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onClick(this)
        }
    }

    private fun showModelSheet() {
        ModelSheet(
            this, prefs, scope, chatGptAuth, skydiveAuth,
            onChanged = { refresh() },
            onAllOpenRouterModels = { showOpenRouterModelPicker(isBackup = false) },
            onMoreSettings = { setActiveTab(AppTab.MODELS) },
        ).show()
    }

    private fun renderFaultCard() {
        faultCardBox.removeAllViews()
        val fault = AgentService.lastFault
        if (fault == null) {
            lastFaultKey = ""
            faultCardBox.visibility = View.GONE
            return
        }
        val faultKey = "${fault.code}:${fault.provider}:${fault.detail}"
        val shouldAnimateFault = lastFaultKey != faultKey
        lastFaultKey = faultKey
        faultCardBox.visibility = View.VISIBLE
        val cardBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, accentRed, bgCard)
            applySkyElevation(0f)
        }
        val titleRes = when (fault.code) {
            60 -> R.string.fault_pd60_title
            61 -> R.string.fault_pd61_title
            62 -> R.string.fault_pd62_title
            63 -> R.string.fault_pd63_title
            65 -> R.string.fault_pd65_title
            else -> R.string.fault_pd64_title
        }
        val stepsRes = when (fault.code) {
            60 -> R.string.fault_pd60_steps
            61 -> R.string.fault_pd61_steps
            62 -> R.string.fault_pd62_steps
            63 -> R.string.fault_pd63_steps
            65 -> R.string.fault_pd65_steps
            else -> R.string.fault_pd64_steps
        }
        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerRow.addView(TextView(this).apply {
            text = getString(titleRes, fault.provider)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "✕"
            textSize = 13f
            setTextColor(textMuted)
            setPadding(dp(8f), dp(2f), dp(2f), dp(2f))
            setOnClickListener { AgentService.clearFault(); refresh() }
        })
        cardBox.addView(headerRow, lp(bottom = 4))
        cardBox.addView(TextView(this).apply {
            text = fault.detail
            textSize = 12f
            setTextColor(textPrimary)
        }, lp(bottom = 4))
        cardBox.addView(mutedText(getString(stepsRes)), lp(bottom = 10))
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val (actionText, actionClick) = when (fault.fix) {
            SessionFault.Fix.SWITCH_ASSISTANT -> getString(R.string.fault_action_switch_assistant) to {
                AgentService.clearFault()
                refresh()
                showModelSheet()
            }
            SessionFault.Fix.TYPE_ONLY -> getString(R.string.link_type_instead) to {
                prefs.micMode = "type"
                AgentService.clearFault()
                AgentService.instance?.applySettings()
                refresh()
            }
            SessionFault.Fix.CHECK_CONTROLS -> getString(R.string.btn_enable_controls) to {
                AgentService.clearFault()
                openAccessibilitySettings()
            }
            SessionFault.Fix.RETRY -> getString(R.string.fault_action_try_again) to {
                AgentService.clearFault()
                handleStartOrStopTap()
            }
        }
        btnRow.addView(TextView(this).apply {
            text = actionText
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(onAccent)
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            background = diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP)
            setOnClickListener { actionClick() }
        })
        cardBox.addView(btnRow)
        faultCardBox.addView(cardBox)
        if (shouldAnimateFault) cardBox.animateGraphitePopIn()
    }

    // ---- Contextual Provider Selector (Shows ONLY selected provider's settings!) ----

    internal fun renderProviders() {
        providerChips.removeAllViews()
        val items = listOf(
            Triple("skydive", "Skydive", getString(if (prefs.skydiveSignedIn) R.string.provider_tag_connected else R.string.provider_tag_skydive_webrtc)),
            Triple("gemini_live", "Gemini Live", getString(R.string.provider_tag_free_voice_vision)),
            Triple("openai_realtime", "OpenAI Realtime", getString(if (prefs.openaiKey != null) R.string.provider_tag_voice_vision else R.string.provider_tag_api_key)),
            Triple("openrouter", "OpenRouter", getString(if (prefs.openrouterKey != null) R.string.provider_tag_ready else R.string.provider_tag_100_models)),
            Triple("chatgpt", "ChatGPT", getString(if (prefs.chatGptSignedIn) R.string.provider_tag_connected else R.string.provider_tag_your_plan)),
            Triple("deepseek", "DeepSeek Flash", getString(if (prefs.deepseekKey != null) R.string.provider_tag_ready else R.string.provider_tag_api_key)),
            Triple("gemini_flash", "Gemini 3.8 Flash", getString(R.string.provider_tag_free_api)),
            Triple("claude", "Claude", getString(R.string.provider_tag_local_bridge)),
        )
        for ((id, title, tag) in items) {
            val active = prefs.provider == id
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                background = rounded(
                    if (active) bgField else Color.TRANSPARENT,
                    GraphitePalette.CORNER_RADIUS_DP,
                    if (active) accentBlue else 0
                )
                setOnClickListener {
                    prefs.provider = id
                    if ((id == "skydive" || id == "gemini_live" || id == "openai_realtime") && prefs.micMode == "smart") {
                        prefs.micMode = "live"
                    }
                    AgentService.instance?.applySettings()
                    refresh()
                }
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (active) accentBlue else strokeSubtle)
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(9f), dp(9f)).apply { marginEnd = dp(10f) })
            row.addView(TextView(this).apply {
                text = title
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START // a Latin name in an Arabic row
                textSize = 14.5f
                setTextColor(textPrimary)
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(this).apply {
                text = tag
                textSize = 12f
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) accentBlueDeep else textMuted)
            })
            providerChips.addView(row, lp(bottom = 4))
        }

        // Contextual config panel for ONLY the chosen provider.
        providerConfig.removeAllViews()
        providerConfig.addView(divider(), lp(bottom = 10))
        when (prefs.provider) {
            "skydive" -> {
                val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val signBtn = pillButton(
                    getString(if (prefs.skydiveSignedIn) R.string.skydive_reconnect else R.string.skydive_sign_in),
                    accentGreen,
                ) {
                    scope.launch {
                        Toast.makeText(this@MainActivity, getString(R.string.skydive_opening), Toast.LENGTH_SHORT).show()
                        runCatching { skydiveAuth.signIn(this@MainActivity) }
                            .onSuccess {
                                Toast.makeText(this@MainActivity, getString(R.string.skydive_signed_in), Toast.LENGTH_SHORT).show()
                                AgentService.instance?.applySettings()
                                refresh()
                            }
                            .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
                    }
                }
                btnRow.addView(signBtn, LinearLayout.LayoutParams(0, -2, 1f))
                if (prefs.skydiveSignedIn) {
                    btnRow.addView(pillButton(getString(R.string.btn_sign_out), accentRed) {
                        skydiveAuth.signOut()
                        AgentService.instance?.applySettings()
                        refresh()
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) })
                }
                providerConfig.addView(btnRow, lp(bottom = 8))
                providerConfig.addView(mutedText(getString(R.string.skydive_note)))
            }
            "openai_realtime" -> {
                val models = listOf("gpt-realtime-2.1", "gpt-realtime-2.1-mini", "gpt-realtime-2")
                val bar = segmentedContainer()
                (models + prefs.openaiRealtimeModel).distinct().forEach { m ->
                    bar.addView(segmentBtn(m.removePrefix("gpt-"), prefs.openaiRealtimeModel == m) {
                        prefs.openaiRealtimeModel = m
                        AgentService.instance?.applySettings()
                        refresh()
                    })
                }
                providerConfig.addView(bar, lp(bottom = 6))
                providerConfig.addView(mutedText(getString(R.string.openai_rt_desc)), lp(bottom = 10))
                val key = cleanInput(getString(if (prefs.openaiKey != null) R.string.hint_key_saved_update else R.string.hint_openai_key), "", secret = true)
                providerConfig.addView(keySaveRow(key, getString(R.string.btn_save)) {
                    key.text.toString().trim().takeIf { it.isNotEmpty() }?.let {
                        prefs.openaiKey = it; key.setText(""); key.hint = getString(R.string.hint_key_saved)
                        AgentService.instance?.applySettings()
                        Toast.makeText(this, getString(R.string.toast_openai_key_saved), Toast.LENGTH_SHORT).show()
                        renderProviders()
                    }
                })
            }
            "openrouter" -> {
                val savedKey = prefs.openrouterKey
                val hint = if (!savedKey.isNullOrBlank()) {
                    getString(R.string.hint_key_saved_last4_fmt, savedKey.takeLast(4))
                } else {
                    getString(R.string.hint_openrouter_key)
                }
                val keyField = cleanInput(hint, "", secret = true)
                providerConfig.addView(keySaveRow(keyField, getString(R.string.btn_save)) {
                    keyField.text.toString().trim().takeIf { it.isNotEmpty() }?.let {
                        prefs.openrouterKey = it
                        keyField.setText("")
                        AgentService.instance?.applySettings()
                        Toast.makeText(this, getString(R.string.toast_openrouter_key_saved), Toast.LENGTH_SHORT).show()
                        renderProviders()
                    }
                }, lp(bottom = 6))
                val keyActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                keyActions.addView(TextView(this).apply {
                    text = getString(R.string.link_get_openrouter_key)
                    textSize = 12.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(accentBlueDeep)
                    setPadding(0, dp(4f), dp(12f), dp(6f))
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/keys"))) }
                })
                if (!savedKey.isNullOrBlank()) {
                    keyActions.addView(TextView(this).apply {
                        text = getString(R.string.btn_remove)
                        textSize = 12.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(accentRed)
                        setPadding(dp(8f), dp(4f), 0, dp(6f))
                        setOnClickListener {
                            prefs.openrouterKey = null
                            Toast.makeText(this@MainActivity, getString(R.string.toast_key_removed), Toast.LENGTH_SHORT).show()
                            renderProviders()
                        }
                    })
                }
                providerConfig.addView(keyActions, lp(bottom = 6))
                addOpenRouterModelPickers()
                addThinkingPicker()
            }
            "chatgpt" -> {
                val btn = pillButton(
                    getString(if (prefs.chatGptSignedIn) R.string.btn_sign_out else R.string.btn_signin_chatgpt),
                    if (prefs.chatGptSignedIn) strokeSubtle else accentBlue
                ) {
                    if (prefs.chatGptSignedIn) {
                        scope.launch { chatGptAuth.signOut(); refresh() }
                    } else {
                        scope.launch {
                            Toast.makeText(this@MainActivity, getString(R.string.toast_opening_chatgpt), Toast.LENGTH_SHORT).show()
                            runCatching { chatGptAuth.signIn(this@MainActivity) }
                                .onSuccess { refresh() }
                                .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
                        }
                    }
                }
                providerConfig.addView(btn, lp(bottom = 8))
                addChatGptModelPickers()
                addThinkingPicker()
                providerConfig.addView(mutedText(getString(R.string.skydive_desktop)).apply {
                    setOnClickListener {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://help.openai.com/en/articles/20001745-using-skydive-on-mac-and-windows")))
                    }
                })
            }
            "gemini_live", "gemini_flash" -> {
                if (prefs.provider == "gemini_live") {
                    val models = listOf("gemini-live-1", "gemini-4-live")
                    val bar = segmentedContainer()
                    (models + prefs.geminiLiveModel).distinct().forEach { m ->
                        bar.addView(segmentBtn(m, prefs.geminiLiveModel == m) {
                            prefs.geminiLiveModel = m
                            AgentService.instance?.applySettings()
                            refresh()
                        })
                    }
                    providerConfig.addView(bar, lp(bottom = 6))
                    providerConfig.addView(mutedText(getString(R.string.live_reasoning)))
                    val reasoning = segmentedContainer()
                    listOf("MINIMAL" to R.string.live_minimal, "LOW" to R.string.live_low, "MEDIUM" to R.string.live_medium).forEach { (level, label) ->
                        reasoning.addView(segmentBtn(getString(label), prefs.geminiLiveReasoning == level) {
                            prefs.geminiLiveReasoning = level
                            AgentService.instance?.applySettings()
                            renderProviders()
                        })
                    }
                    providerConfig.addView(reasoning, lp(bottom = 6))
                    providerConfig.addView(mutedText(getString(when (prefs.geminiLiveModel) {
                        "gemini-live-1" -> R.string.gemini_live_model_1_desc
                        "gemini-4-live" -> R.string.gemini_live_model_4_desc
                        else -> R.string.gemini_live_model_custom_desc
                    })), lp(bottom = 10))
                }
                val key = cleanInput(getString(if (prefs.geminiKey != null) R.string.hint_key_saved_update else R.string.hint_gemini_key), "", secret = true)
                providerConfig.addView(keySaveRow(key, getString(R.string.btn_save)) {
                    key.text.toString().trim().takeIf { it.isNotEmpty() }?.let {
                        prefs.geminiKey = it; key.setText(""); key.hint = getString(R.string.hint_key_saved)
                        Toast.makeText(this, getString(R.string.toast_gemini_key_saved), Toast.LENGTH_SHORT).show()
                    }
                })
                if (prefs.provider == "gemini_flash") addThinkingPicker()
            }
            "deepseek" -> {
                val key = cleanInput(getString(if (prefs.deepseekKey != null) R.string.hint_key_saved_update else R.string.hint_deepseek_key), "", secret = true)
                providerConfig.addView(keySaveRow(key, getString(R.string.btn_save)) {
                    key.text.toString().trim().takeIf { it.isNotEmpty() }?.let {
                        prefs.deepseekKey = it; key.setText(""); key.hint = getString(R.string.hint_key_saved)
                        Toast.makeText(this, getString(R.string.toast_deepseek_key_saved), Toast.LENGTH_SHORT).show()
                    }
                })
                addThinkingPicker()
            }
            "claude" -> {
                val m = cleanInput(getString(R.string.hint_claude_model), prefs.claudeModel)
                val e = cleanInput(getString(R.string.hint_claude_effort), prefs.claudeEffort)
                val u = cleanInput(getString(R.string.hint_bridge_url), prefs.bridgeUrl)
                val savedToken = prefs.bridgeToken
                val tokenHint = getString(if (!savedToken.isNullOrBlank()) R.string.hint_bridge_token_saved else R.string.hint_bridge_token)
                val tok = cleanInput(tokenHint, "", secret = true)
                providerConfig.addView(m, lp(bottom = 6))
                providerConfig.addView(e, lp(bottom = 6))
                providerConfig.addView(keySaveRow(u, getString(R.string.btn_save)) {
                    prefs.claudeModel = m.text.toString().trim().ifEmpty { "sonnet" }
                    prefs.claudeEffort = e.text.toString().trim().ifEmpty { "low" }
                    prefs.bridgeUrl = u.text.toString().trim().ifEmpty { "http://127.0.0.1:8765" }
                    Toast.makeText(this, getString(R.string.toast_saved), Toast.LENGTH_SHORT).show()
                }, lp(bottom = 8))
                providerConfig.addView(keySaveRow(tok, getString(R.string.btn_save)) {
                    val value = tok.text.toString().trim()
                    if (value.isNotEmpty()) {
                        prefs.bridgeToken = value
                        tok.setText("")
                        Toast.makeText(this, getString(R.string.toast_bridge_token_saved), Toast.LENGTH_SHORT).show()
                        renderProviders()
                    }
                }, lp(bottom = 6))
                if (!savedToken.isNullOrBlank()) {
                    providerConfig.addView(TextView(this).apply {
                        text = getString(R.string.btn_remove)
                        textSize = 12.5f
                        minHeight = dp(48f)
                        gravity = Gravity.CENTER_VERTICAL
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(accentRed)
                        setPadding(0, dp(4f), dp(12f), dp(4f))
                        setOnClickListener {
                            prefs.bridgeToken = null
                            Toast.makeText(this@MainActivity, getString(R.string.toast_bridge_token_removed), Toast.LENGTH_SHORT).show()
                            renderProviders()
                        }
                    })
                } else {
                    providerConfig.addView(mutedText(getString(R.string.hint_bridge_token_missing)), lp(bottom = 4))
                }
            }
        }
        // Global Automatic Backup Failover selector (for all turn-based providers)
        if (prefs.provider != "skydive" && prefs.provider != "gemini_live" && prefs.provider != "openai_realtime") {
            addBackupProviderPicker()
        }
    }

    // ---- Segmented Voice & TTS Controls ----

    private fun renderVoiceControls() {
        micBar.removeAllViews()
        listOf(
            "smart" to getString(R.string.mic_smart),
            "wake" to getString(R.string.mic_wake),
            "live" to getString(R.string.mic_live),
            "type" to getString(R.string.mic_type),
        ).forEach { (id, label) ->
            micBar.addView(segmentBtn(label, prefs.micMode == id) {
                prefs.micMode = id
                AgentService.instance?.applySettings()
                refresh()
            })
        }
        micHint.text = getString(when (prefs.micMode) {
            "wake" -> R.string.mic_hint_wake
            "live" -> R.string.mic_hint_live
            "type" -> R.string.mic_hint_type
            else -> R.string.mic_hint_smart
        })

        busyBar.removeAllViews()
        listOf("steer" to getString(R.string.busy_steer), "queue" to getString(R.string.busy_queue)).forEach { (id, label) ->
            busyBar.addView(segmentBtn(label, prefs.whileBusy == id) {
                prefs.whileBusy = id
                renderVoiceControls()
            })
        }
        busyHint.text = getString(if (prefs.whileBusy == "queue") R.string.busy_queue_hint else R.string.busy_steer_hint)

        langBar.removeAllViews()
        val autoLabel = getString(R.string.lang_auto)
        val currentLangCode = prefs.languageMode
        val currentLangDisplay = VoiceLanguages.displayName(currentLangCode, autoLabel)
        langBar.addView(pickerField(currentLangDisplay) {
            val presets = VoiceLanguages.presets
            val labels = presets.map { opt ->
                when {
                    opt.code == VoiceLanguages.AUTO_CODE -> autoLabel
                    opt.nativeName.equals(opt.englishName, ignoreCase = true) -> opt.nativeName
                    else -> "${opt.nativeName} (${opt.englishName})"
                }
            } + getString(R.string.option_other_language)
            val checked = presets.indexOfFirst { it.code == currentLangCode }
            AlertDialog.Builder(this, dialogTheme)
                .setTitle(getString(R.string.dialog_voice_language_title))
                .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                    d.dismiss()
                    if (which < presets.size) {
                        prefs.languageMode = presets[which].code
                        AgentService.instance?.applySettings()
                        refresh()
                    } else {
                        askCustomVoiceLanguage()
                    }
                }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .show()
        })
        langHint.text = if (currentLangCode == VoiceLanguages.AUTO_CODE) {
            getString(R.string.lang_hint_auto)
        } else {
            getString(R.string.lang_hint_locked_fmt, currentLangDisplay)
        }

        pauseBar.removeAllViews()
        val pauses = listOf(800, 1200, 1800, 2500)
        (pauses + prefs.pauseMs).distinct().sorted().forEach { ms ->
            pauseBar.addView(segmentBtn(getString(R.string.pause_seconds_fmt, ms / 1000f), prefs.pauseMs == ms) {
                prefs.pauseMs = ms
                renderVoiceControls()
            })
        }
        pauseHint.text = getString(when {
            prefs.geminiKey.isNullOrBlank() -> R.string.pause_hint_no_key
            AgentService.instance?.voice?.engineName == "android" -> R.string.pause_hint_android_fallback
            else -> R.string.pause_hint_gemini
        })

        ttsBar.removeAllViews()
        listOf(
            "off" to getString(R.string.tts_off),
            "gemini_tts" to getString(R.string.tts_gemini),
            "system" to getString(R.string.tts_system),
        ).forEach { (id, label) ->
            ttsBar.addView(segmentBtn(label, prefs.ttsMode == id) {
                prefs.ttsMode = id
                renderVoiceControls()
            })
        }
        ttsExtra.removeAllViews()
        if (prefs.ttsMode == "system") {
            ttsExtra.addView(TextView(this).apply {
                text = getString(R.string.link_offline_voice)
                textSize = 12.5f
                setTextColor(accentBlueDeep)
                setPaddingRelative(dp(2f), dp(4f), 0, dp(4f))
                setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://k2-fsa.github.io/sherpa/onnx/tts/apk-engine.html")))
                }
            })
        }
    }

    // ---- Compact Permission Rows ----

    private fun renderPermissions() {
        permList.removeAllViews()
        optionalPermList.removeAllViews()
        val access = AgentService.instance != null
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val battery = isBatteryUnrestricted()
        val assist = getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        val notif = PhoneBrain.isEnabled(this)

        permList.addView(accessRow(getString(R.string.perm_accessibility), access) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        permList.addView(divider())
        permList.addView(accessRow(getString(R.string.perm_microphone), mic) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        })
        permList.addView(divider())
        permList.addView(accessRow(getString(R.string.perm_battery), battery) {
            requestUnrestrictedBattery()
        })

        optionalPermList.addView(accessRow(getString(R.string.allow_screens), prefs.screenshotConsent) {
            if (prefs.screenshotConsent) {
                prefs.screenshotConsent = false
                AgentService.instance?.takeIf { it.sessionOn && prefs.provider == "skydive" }?.endSession("permission revoked")
                refresh()
            } else {
                AlertDialog.Builder(this, dialogTheme).setTitle(R.string.allow_screens).setMessage(R.string.allow_screens_hint)
                    .setPositiveButton(R.string.btn_allow) { _, _ -> prefs.screenshotConsent = true; refresh() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        })
        optionalPermList.addView(divider())
        optionalPermList.addView(accessRow(getString(R.string.perm_assistant), assist) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), 42)
            } else startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        })
        optionalPermList.addView(divider())
        optionalPermList.addView(accessRow(getString(R.string.perm_notifications), notif) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
    }

    private fun renderMemory() {
        macrosContainer.removeAllViews()
        val macros = memory.allMacros()
        if (macros.isEmpty()) macrosContainer.addView(mutedText(getString(R.string.empty_routines)))
        else macros.take(8).forEach { m ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4f), 0, dp(4f)) }
            r.addView(TextView(this).apply {
                text = "${m.name} (${m.steps.size})"; textSize = 13f; setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            r.addView(TextView(this).apply {
                text = "✕"; textSize = 13f; setTextColor(accentRed); setPaddingRelative(dp(8f), dp(2f), dp(4f), dp(2f))
                setOnClickListener { memory.deleteMacro(m.name); renderMemory() }
            })
            macrosContainer.addView(r)
        }

        notesContainer.removeAllViews()
        val notes = memory.allAppNotes()
        if (notes.isEmpty()) notesContainer.addView(mutedText(getString(R.string.empty_notes)))
        else notes.forEach { (k, v) ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4f), 0, dp(4f)) }
            r.addView(TextView(this).apply {
                text = "$k: $v"; textSize = 13f; setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            r.addView(TextView(this).apply {
                text = "✕"; textSize = 13f; setTextColor(accentRed); setPaddingRelative(dp(8f), dp(2f), dp(4f), dp(2f))
                setOnClickListener { memory.setAppNote(k, ""); renderMemory() }
            })
            notesContainer.addView(r)
        }
    }

    // ---- Sunlit Frosted UI Building Blocks ----

    internal fun rounded(color: Int, radiusDp: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(1f), stroke)
    }

    private fun iconBadge(glyph: String, hue: DivePalette.Hue, sizeDp: Float = 34f) = TextView(this).apply {
        text = glyph
        textSize = (sizeDp * 0.44f).coerceIn(12f, 16f)
        gravity = Gravity.CENTER
        setTextColor(textPrimary)
        background = diveBadgeDrawable(d, hue, sizeDp * 0.32f)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        background = diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP)
        applySkyElevation(0f)
    }

    private fun sectionLabel(s: String) = TextView(this).apply {
        text = s; textSize = 12.5f; letterSpacing = 0.03f; setTextColor(textMuted)
        setTypeface(typeface, Typeface.BOLD); setPaddingRelative(dp(6f), 0, 0, 0)
    }

    /** Adaptive reasoning selector for turn-based models. */
    private fun addThinkingPicker() {
        providerConfig.addView(rowLabel(getString(R.string.label_thinking)), lp(top = 10, bottom = 6))
        val bar = segmentedContainer()
        val options = listOf(
            "auto" to getString(R.string.thinking_auto),
            "off" to getString(R.string.thinking_off),
            "low" to getString(R.string.thinking_low),
        )
        for ((value, label) in options) {
            bar.addView(segmentBtn(label, prefs.thinkingMode == value) {
                prefs.thinkingMode = value
                renderProviders()
            })
        }
        providerConfig.addView(bar, lp(bottom = 4))
        providerConfig.addView(mutedText(getString(when (prefs.thinkingMode) {
            "off" -> R.string.thinking_hint_off
            "low" -> R.string.thinking_hint_low
            else -> R.string.thinking_hint_auto
        })), lp(bottom = 6))
    }

    internal fun pickerField(value: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(13f), dp(11f), dp(13f), dp(11f))
        background = diveFieldDrawable(d, 14f)
        setOnClickListener { onClick() }
        addView(TextView(this@MainActivity).apply {
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            text = value; textSize = 14f; setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        addView(TextView(this@MainActivity).apply { text = "▾"; textSize = 14f; setTextColor(textMuted) })
    }

    internal fun rowLabel(s: String) = TextView(this).apply {
        text = s; textSize = 13f; setTextColor(textMuted); setTypeface(typeface, Typeface.BOLD)
    }

    internal fun mutedText(s: String) = TextView(this).apply {
        text = s; textSize = 12f; setTextColor(textHint)
    }

    internal fun divider() = View(this).apply {
        setBackgroundColor(strokeSubtle)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1f))
    }

    internal fun segmentedContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        background = rounded(bgField, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle)
    }

    internal fun segmentBtn(label: String, active: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label; textSize = 13f; gravity = Gravity.CENTER
        minHeight = dp(48f)
        setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (active) onAccent else textPrimary)
        setPadding(0, dp(8f), 0, dp(8f))
        background = if (active) diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP) else null
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        attachGraphitePressFeedback(0.975f)
        setOnClickListener { onClick() }
    }

    private fun accessRow(title: String, enabled: Boolean, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2f), dp(11f), dp(2f), dp(11f))
        attachGraphitePressFeedback(0.988f)
        setOnClickListener { onClick() }
        addView(TextView(this@MainActivity).apply {
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                text = title; textSize = 14f; setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        addView(TextView(this@MainActivity).apply {
            text = getString(if (enabled) R.string.status_on else R.string.btn_enable)
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (enabled) accentGreen else accentBlueDeep)
        })
    }

    private fun switchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2f), dp(6f), dp(2f), dp(6f))
        addView(TextView(this@MainActivity).apply {
            text = title; textSize = 14f; setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        addView(Switch(this@MainActivity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
    }

    internal fun cleanInput(hint: String, value: String, secret: Boolean = false) = EditText(this).apply {
        this.hint = hint; setText(value); isSingleLine = true
        setHintTextColor(textHint); setTextColor(textPrimary); textSize = 14f
        setPadding(dp(13f), dp(10f), dp(13f), dp(10f))
        background = diveFieldDrawable(d, 14f)
        if (secret) maskSecret()
    }

    private fun keySaveRow(field: EditText, btnLabel: String, onSave: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(field, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8f) })
        addView(TextView(this@MainActivity).apply {
            text = btnLabel; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(onAccent)
            minHeight = dp(48f); gravity = Gravity.CENTER
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            background = diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP)
            setOnClickListener { onSave() }
        })
    }

    private fun pillButton(label: String, color: Int, large: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        val isAccentFill = color == accentBlue || color == accentRed || color == accentGreen
        text = label; isAllCaps = false; textSize = if (large) 16.5f else 15f
        setTextColor(if (isAccentFill) onAccent else textPrimary)
        setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        minHeight = dp(if (large) 56f else 48f)
        background = when (color) {
            accentBlue, accentGreen -> diveGradientPill(d, accentBlue, accentBlue, GraphitePalette.CORNER_RADIUS_DP)
            accentRed -> diveGradientPill(d, accentRed, accentRed, GraphitePalette.CORNER_RADIUS_DP)
            else -> diveCardDrawable(d, GraphitePalette.CORNER_RADIUS_DP, strokeSubtle, color)
        }
        applySkyElevation(0f)
        setPadding(dp(20f), dp(if (large) 14f else 12f), dp(20f), dp(if (large) 14f else 12f))
        attachGraphitePressFeedback(0.98f)
        setOnClickListener { onClick() }
    }

    internal fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top.toFloat()); bottomMargin = dp(bottom.toFloat()) }

    private val shareRequest = ShareRequest()

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
        const val EXTRA_OPEN_ASSISTANT = "open_assistant"
        private const val REQ_MIC_AND_START = 101
        private const val REQ_SETUP_MIC = 102
        private const val REQ_MEDIA_PROJECTION = 103
        private const val STATE_ACTIVE_TAB = "active_tab"
    }
}
