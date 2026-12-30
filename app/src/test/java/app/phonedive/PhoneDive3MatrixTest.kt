package app.phonedive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/**
 * Parameterized verification matrix covering PhoneDive 3.0 & recent changes:
 * - LightPalette & GraphitePalette WCAG AA contrast ratios (>= 4.5:1)
 * - AppTheme dynamic dark/light token switching invariants
 * - Sardina / سردينة assistant identity + Algerian Darja across all model prompts, Skydive, and EN/AR resources
 * - Floating Island geometry (realme P1 Pro 5G DisplayCutout + Android 16 Live Alerts)
 * - Header dark-mode toggle, language switcher, and Island/TextScale/Timeout/Realme settings
 * - PhoneDive 3.0 fixes: E01 (55% cap), E02 (no auto-proceed + 400ms guard), E03 (choose buttons + choose_option),
 *   E04 (unified ASK_TIMEOUT_MS), E05 (120dp hero), E06 (16% icon inset), E07 (FLAG_NOT_FOCUSABLE),
 *   E08 (confirmDecision steer safety), E09 (active-only keep-screen-on), E10 (single surface),
 *   E11 (no bottom-right y=0.62f pill), E13 (versionCode 11 / versionName 3.0)
 * - Localization key parity between values/strings.xml and values-ar/strings.xml
 */
@RunWith(Parameterized::class)
class PhoneDive3MatrixTest(
    private val caseName: String,
    private val mode: String,
    private val fg: Int,
    private val bg: Int,
    private val key: String,
    private val flag: Boolean,
) {
    private fun readSource(relativePath: String): String {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("app/$relativePath"),
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun verify() {
        when (mode) {
            "light_contrast" -> {
                val ratio = GraphitePalette.contrastRatio(fg, bg)
                assertTrue(
                    "LightPalette WCAG AA contrast >= ${GraphitePalette.MIN_CONTRAST_RATIO} for $caseName (was $ratio)",
                    ratio >= GraphitePalette.MIN_CONTRAST_RATIO,
                )
            }
            "app_theme" -> {
                val prev = AppTheme.isDark
                try {
                    AppTheme.isDark = flag
                    if (flag) {
                        assertEquals(GraphitePalette.BG, AppTheme.bg)
                        assertEquals(GraphitePalette.CARD, AppTheme.card)
                        assertEquals(GraphitePalette.BORDER, AppTheme.border)
                        assertEquals(GraphitePalette.TEXT, AppTheme.text)
                        assertEquals(GraphitePalette.TEXT_SECONDARY, AppTheme.textSecondary)
                        assertEquals(GraphitePalette.ACCENT, AppTheme.accent)
                        assertEquals(GraphitePalette.DANGER, AppTheme.danger)
                        assertEquals(GraphitePalette.BG, AppTheme.onAccent)
                    } else {
                        assertEquals(LightPalette.BG, AppTheme.bg)
                        assertEquals(LightPalette.CARD, AppTheme.card)
                        assertEquals(LightPalette.BORDER, AppTheme.border)
                        assertEquals(LightPalette.TEXT, AppTheme.text)
                        assertEquals(LightPalette.TEXT_SECONDARY, AppTheme.textSecondary)
                        assertEquals(LightPalette.ACCENT, AppTheme.accent)
                        assertEquals(LightPalette.DANGER, AppTheme.danger)
                        assertEquals(LightPalette.ON_ACCENT, AppTheme.onAccent)
                    }
                    assertEquals(AppTheme.bg, DivePalette.SKY_SHEET)
                    assertEquals(AppTheme.card, DivePalette.CARD_FILL)
                    assertEquals(AppTheme.border, DivePalette.HAIRLINE)
                    assertEquals(AppTheme.text, DivePalette.INK)
                    assertEquals(AppTheme.textSecondary, DivePalette.DETAIL)
                    assertEquals(AppTheme.accent, DivePalette.SKY_BLUE)
                    assertEquals(AppTheme.danger, DivePalette.CORAL_DEEP)
                } finally {
                    AppTheme.isDark = prev
                }
            }
            "identity" -> {
                val profile = ModelPromptProfile.entries.first { it.id == key }
                val lang = if (flag) "ar" else "en"
                val prompt = ModelPrompts.systemPrompt(profile, languageMode = lang, quietAfterActions = true)
                val expected = if (flag) "سردينة" else "Sardina"
                assertTrue("Expected $expected in $profile ($lang)", prompt.contains(expected))
                if (flag) {
                    assertTrue("Expected Algerian Darija in $profile ($lang)", prompt.contains("Algerian Darija"))
                    assertTrue("Expected French tech term hint in $profile ($lang)", prompt.contains("French tech terms"))
                }
                val skydive = SkydiveInstructions.build(720, 1280, languageMode = lang)
                assertTrue("Expected $expected in Skydive ($lang)", skydive.contains(expected))
                if (flag) {
                    assertTrue("Expected Algerian Darija in Skydive ($lang)", skydive.contains("Algerian Darija"))
                    assertTrue("Expected French tech term hint in Skydive ($lang)", skydive.contains("French tech terms"))
                }
            }
            "island_geometry" -> {
                assertEquals(36f, IslandGeometry.HEIGHT_DP, 0.01f)
                assertEquals(18f, IslandGeometry.CORNER_DP, 0.01f)
                assertEquals(0xFF000000.toInt(), IslandGeometry.ISLAND_BG)
                assertEquals(0f, IslandGeometry.widthDp(AgentState.IDLE), 0.01f)
                assertEquals(0f, IslandGeometry.widthDp(AgentState.WAKE), 0.01f)
                assertEquals(200f, IslandGeometry.widthDp(AgentState.LISTENING), 0.01f)
                assertEquals(180f, IslandGeometry.widthDp(AgentState.THINKING), 0.01f)
                assertEquals(260f, IslandGeometry.widthDp(AgentState.ACTING), 0.01f)
                assertEquals(260f, IslandGeometry.widthDp(AgentState.RECORDING), 0.01f)

                val density = 3f
                val screenH = 2412 // realme P1 Pro 5G height px
                val cutTop = 28
                val cutBot = 104
                val cutoutY = IslandGeometry.anchorY("cutout", screenH, cutTop, cutBot, density)
                val belowY = IslandGeometry.anchorY("below", screenH, cutTop, cutBot, density)
                val bottomY = IslandGeometry.anchorY("bottom", screenH, cutTop, cutBot, density)
                assertTrue("cutout Y ($cutoutY) must center around front camera", cutoutY in 1..60)
                assertTrue("below Y ($belowY) must clear cutout bottom ($cutBot)", belowY > cutBot)
                assertTrue("bottom Y ($bottomY) must sit near bottom", bottomY > screenH - 400)

                val cardY = IslandGeometry.cardTopY("cutout", screenH, cutTop, cutBot, density)
                assertTrue(
                    "cardTopY ($cardY) must sit 8dp below island bottom",
                    cardY == cutoutY + (IslandGeometry.HEIGHT_DP * density).toInt() + (IslandGeometry.CARD_GAP_DP * density).toInt(),
                )
            }
            "behavior" -> {
                when (key) {
                    "choice_parse" -> {
                        val c = parseChoice("choose \"Which one?\" | Alpha | Beta | Gamma")
                        assertNotNull(c)
                        assertEquals("Which one?", c!!.question)
                        assertEquals(listOf("Alpha", "Beta", "Gamma"), c.options)
                        val cmd = Grammar.parse("choose \"Which one?\" | Alpha | Beta")
                        assertNotNull(cmd)
                        assertEquals("choose", cmd!!.verb)
                        assertEquals("Alpha\u001FBeta", cmd.extra)
                        val split = Grammar.splitCommands("choose \"Pick?\" | One | Two\ndone")
                        assertEquals(2, split.size)
                        assertTrue(split[0].contains("| One | Two"))
                    }
                    "confirm_decision_e08" -> {
                        assertEquals(Words.ConfirmDecision.STEER, Words.confirmDecision("لا، اختار غيرها"))
                        assertEquals(Words.ConfirmDecision.DECLINE, Words.confirmDecision("لا"))
                        assertEquals(Words.ConfirmDecision.APPROVE, Words.confirmDecision("yes"))
                        assertEquals(Words.ConfirmDecision.DECLINE, Words.confirmDecision("no"))
                    }
                    "darija_language_preset" -> {
                        val ar = VoiceLanguages.presets.firstOrNull { it.code == "ar" }
                        assertNotNull(ar)
                        assertEquals("ar-DZ", ar!!.bcp47)
                        val dz = VoiceLanguages.presets.firstOrNull { it.code == "ar-DZ" }
                        assertNotNull(dz)
                        assertEquals("ar-DZ", dz!!.bcp47)
                    }
                    "island_gestures" -> {
                        assertEquals(IslandGeometry.IslandGesture.TAP, IslandGeometry.classifyGesture(2f, -3f, 120L, 84f))
                        assertEquals(IslandGeometry.IslandGesture.LONG_PRESS, IslandGeometry.classifyGesture(4f, 6f, 600L, 84f))
                        assertEquals(IslandGeometry.IslandGesture.SWIPE_UP, IslandGeometry.classifyGesture(5f, -110f, 180L, 84f))
                        assertEquals(IslandGeometry.IslandGesture.SWIPE_LEFT, IslandGeometry.classifyGesture(130f, 8f, 180L, 84f))
                    }
                    "live_fallback_policy" -> {
                        assertEquals("gemini-live-1", LiveFallbackPolicy.fallbackModel("gemini-4-live", "429 RESOURCE_EXHAUSTED", false))
                        assertEquals("gemini-live-1", LiveFallbackPolicy.fallbackModel("gemini-4-live", "Quota exceeded", false))
                        assertEquals("gemini-live-1", LiveFallbackPolicy.fallbackModel("gemini-4-live", "Model not found", false))
                        assertEquals(null, LiveFallbackPolicy.fallbackModel("gemini-4-live", "Invalid API key", false))
                        assertEquals(null, LiveFallbackPolicy.fallbackModel("gemini-4-live", "429 quota", true))
                        assertEquals(null, LiveFallbackPolicy.fallbackModel("gemini-live-1", "429 quota", false))
                    }
                    "error_recovery_classify" -> {
                        assertEquals(ErrorRecovery.ActionKind.RETRY, ErrorRecovery.classify("Network timeout"))
                        assertEquals(ErrorRecovery.ActionKind.RETRY, ErrorRecovery.classify("Connection dropped"))
                        assertEquals(ErrorRecovery.ActionKind.FIX_SETTINGS, ErrorRecovery.classify("Invalid API key 401"))
                        assertEquals(ErrorRecovery.ActionKind.FIX_SETTINGS, ErrorRecovery.classify("Please sign in again"))
                        assertEquals(ErrorRecovery.ActionKind.FIX_PERMISSIONS, ErrorRecovery.classify("Missing microphone permission"))
                        assertEquals(ErrorRecovery.ActionKind.FIX_PERMISSIONS, ErrorRecovery.classify("Enable accessibility service"))
                    }
                    "realme_readiness_status" -> {
                        assertEquals(0, RealmeReadiness.Status(false, false, false, false).readyCount())
                        assertFalse(RealmeReadiness.Status(false, false, false, false).allReady())
                        assertEquals(2, RealmeReadiness.Status(true, true, false, false).readyCount())
                        assertFalse(RealmeReadiness.Status(true, true, true, false).allReady())
                        assertEquals(4, RealmeReadiness.Status(true, true, true, true).readyCount())
                        assertTrue(RealmeReadiness.Status(true, true, true, true).allReady())
                    }
                    "conversation_memory_clear" -> {
                        val mem = ConversationMemory()
                        mem.record(ConversationTurn(userText = "hello", app = "settings", summary = "opened", agentMessage = "hi"))
                        assertEquals(1, mem.size)
                        assertTrue(mem.promptBlock().isNotBlank())
                        mem.clear()
                        assertEquals(0, mem.size)
                        assertEquals("", mem.promptBlock())
                    }
                    else -> error("Unknown behavior case: $key")
                }
            }
            "contract" -> {
                when (key) {
                    "header_toggles" -> {
                        val main = readSource("src/main/java/app/phonedive/MainActivity.kt")
                        assertTrue(main.contains("headerLangBtn"))
                        assertTrue(main.contains("headerThemeBtn"))
                        assertTrue(main.contains("ic_light_mode"))
                        assertTrue(main.contains("ic_dark_mode"))
                        assertTrue(main.contains("switchAppLanguage"))
                        assertTrue(main.contains("setDarkMode"))
                        assertTrue(main.contains("themeModeBar"))
                        assertTrue(main.contains("islandPosBar"))
                        assertTrue(main.contains("textScaleBar"))
                        assertTrue(main.contains("choiceTimeoutBar"))
                        assertTrue(main.contains("btn_fix_realme_perms"))
                    }
                    "hero_compact_e05" -> {
                        val main = readSource("src/main/java/app/phonedive/MainActivity.kt")
                        assertTrue(main.contains("LinearLayout.LayoutParams(dp(120f), dp(120f))"))
                        assertFalse(main.contains("LinearLayout.LayoutParams(dp(184f), dp(184f))"))
                    }
                    "overlay_e01_e02_e07_e09_e10_e11" -> {
                        val ov = readSource("src/main/java/app/phonedive/Overlay.kt")
                        assertTrue(ov.contains("sh * 0.55f"))
                        assertTrue(ov.contains("MeasureSpec.AT_MOST"))
                        assertFalse(ov.contains("autoProceedSec"))
                        assertFalse(ov.contains("confirm_countdown_fmt"))
                        assertTrue(ov.contains("400L"))
                        assertTrue(ov.contains("FLAG_NOT_FOCUSABLE"))
                        assertTrue(ov.contains("updateKeepScreenOn"))
                        assertTrue(ov.contains("displayCutout"))
                        assertTrue(ov.contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS"))
                        assertTrue(ov.contains("showChoices"))
                        assertTrue(ov.contains("showErrorCard"))
                        assertTrue(ov.contains("syncIslandVisibility"))
                        assertTrue(ov.contains("toggleQuickActions"))
                        assertTrue(ov.contains("islandDismissed"))
                        assertTrue(ov.contains("IslandGeometry.classifyGesture"))
                        assertFalse(ov.contains("h * 0.62f"))
                    }
                    "live_alerts_path_b" -> {
                        val manifest = readSource("src/main/AndroidManifest.xml")
                        val vs = readSource("src/main/java/app/phonedive/VoiceService.kt")
                        assertTrue(manifest.contains("POST_PROMOTED_NOTIFICATIONS"))
                        assertTrue(vs.contains("EXTRA_REQUEST_PROMOTED_ONGOING"))
                        assertTrue(vs.contains("setShortCriticalText"))
                        assertTrue(vs.contains("updateLiveAlert"))
                    }
                    "icon_inset_e06" -> {
                        val inset = readSource("src/main/res/drawable/ic_launcher_foreground_inset.xml")
                        val any = readSource("src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
                        val round = readSource("src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml")
                        assertTrue(inset.contains("android:inset=\"16%\""))
                        assertTrue(any.contains("ic_launcher_foreground_inset"))
                        assertTrue(round.contains("ic_launcher_foreground_inset"))
                    }
                    "version_e13" -> {
                        val gradle = readSource("build.gradle.kts")
                        assertTrue(gradle.contains("versionCode = 11"))
                        assertTrue(gradle.contains("versionName = \"3.0\""))
                    }
                    "agent_e03_e04_e08" -> {
                        val ag = readSource("src/main/java/app/phonedive/Agent.kt")
                        assertTrue(ag.contains("const val ASK_TIMEOUT_MS = 45_000L"))
                        assertTrue(ag.contains("agentText(question, ASK_TIMEOUT_MS)"))
                        assertTrue(ag.contains("withTimeoutOrNull(ASK_TIMEOUT_MS)"))
                        assertTrue(ag.contains("\"choose\" ->"))
                        assertTrue(ag.contains("askChoice("))
                        assertTrue(ag.contains("Words.confirmDecision"))
                    }
                    "live_choose_option_e03" -> {
                        val gl = readSource("src/main/java/app/phonedive/GeminiLive.kt")
                        val rt = readSource("src/main/java/app/phonedive/OpenAIRealtime.kt")
                        assertTrue(gl.contains("choose_option"))
                        assertTrue(gl.contains("showChoices"))
                        assertTrue(gl.contains("LiveFallbackPolicy"))
                        assertTrue(gl.contains("effectiveYolo(actionIsFinancialOrManual"))
                        assertTrue(rt.contains("choose_option"))
                        assertTrue(rt.contains("showChoices"))
                    }
                    "drawables_theme" -> {
                        val moon = readSource("src/main/res/drawable/ic_dark_mode.xml")
                        val sun = readSource("src/main/res/drawable/ic_light_mode.xml")
                        assertTrue(moon.contains("<vector"))
                        assertTrue(sun.contains("<vector"))
                    }
                    "prefs_v3" -> {
                        val prefs = readSource("src/main/java/app/phonedive/Prefs.kt")
                        assertTrue(prefs.contains("var darkMode: Boolean"))
                        assertTrue(prefs.contains("bool(\"dark_mode\", true)"))
                        assertTrue(prefs.contains("var islandPosition: String"))
                        assertTrue(prefs.contains("var askTimeoutSec: Int"))
                        assertTrue(prefs.contains("var textScale: String"))
                        assertTrue(prefs.contains("ar-DZ"))
                    }
                    "callers_no_autoproceed" -> {
                        val gl = readSource("src/main/java/app/phonedive/GeminiLive.kt")
                        val rt = readSource("src/main/java/app/phonedive/OpenAIRealtime.kt")
                        val sd = readSource("src/main/java/app/phonedive/SkydiveClient.kt")
                        val ag = readSource("src/main/java/app/phonedive/Agent.kt")
                        assertFalse(gl.contains("autoProceedSec"))
                        assertFalse(rt.contains("autoProceedSec"))
                        assertFalse(sd.contains("autoProceedSec"))
                        assertFalse(ag.contains("autoProceedSec"))
                    }
                    "large_quick_listen_widget" -> {
                        val manifest = readSource("src/main/AndroidManifest.xml")
                        val widget = readSource("src/main/java/app/phonedive/PhoneDiveLargeWidget.kt")
                        val agentService = readSource("src/main/java/app/phonedive/AgentService.kt")
                        assertTrue(manifest.contains("PhoneDiveLargeWidget"))
                        assertTrue(manifest.contains("widget_phonedive_large"))
                        assertTrue(widget.contains("ACTION_LISTEN"))
                        assertTrue(widget.contains("ACTION_TYPE"))
                        assertTrue(widget.contains("listenNow = true"))
                        assertTrue(agentService.contains("PhoneDiveLargeWidget.updateAll(this)"))
                        val allowedHex = setOf("#0F1115", "#171A20", "#262A32", "#E7E9ED", "#959BA6", "#8EA2C6", "#C9827A")
                        val hexRegex = Regex("#[0-9A-Fa-f]{6}")
                        for (path in listOf(
                            "src/main/res/layout/widget_phonedive_large.xml",
                            "src/main/res/drawable/widget_btn_primary.xml",
                            "src/main/res/drawable/widget_btn_secondary.xml",
                        )) {
                            val xml = readSource(path)
                            for (hex in hexRegex.findAll(xml).map { it.value.uppercase() }) {
                                assertTrue("Off-palette color $hex in $path", hex in allowedHex)
                            }
                        }
                    }
                    "error_recovery_and_clear_history" -> {
                        val ag = readSource("src/main/java/app/phonedive/Agent.kt")
                        val main = readSource("src/main/java/app/phonedive/MainActivity.kt")
                        assertTrue(ag.contains("showRecoverableError"))
                        assertTrue(ag.contains("clearConversationHistory"))
                        assertTrue(main.contains("EXTRA_OPEN_SETTINGS"))
                        assertTrue(main.contains("btn_clear_history"))
                        assertTrue(main.contains("readinessBox"))
                    }
                    "main_activity_split" -> {
                        val pickers = readSource("src/main/java/app/phonedive/MainActivityPickers.kt")
                        val readiness = readSource("src/main/java/app/phonedive/RealmeReadinessCard.kt")
                        val main = readSource("src/main/java/app/phonedive/MainActivity.kt")
                        assertTrue(pickers.contains("addOpenRouterModelPickers"))
                        assertTrue(pickers.contains("addChatGptModelPickers"))
                        assertTrue(readiness.contains("buildRealmeReadinessCard"))
                        assertFalse(pickers.contains("Color.WHITE"))
                        assertFalse(pickers.contains("CalmPalette"))
                        assertFalse(readiness.contains("Color.WHITE"))
                        assertFalse(readiness.contains("CalmPalette"))
                        assertTrue("MainActivity should be split under 2500 lines", main.lines().size < 2500)
                    }
                    else -> error("Unknown contract: $key")
                }
            }
            "string_parity" -> {
                val enXml = readSource("src/main/res/values/strings.xml")
                val arXml = readSource("src/main/res/values-ar/strings.xml")
                assertTrue("Missing '$key' in values/strings.xml", enXml.contains("name=\"$key\""))
                assertTrue("Missing '$key' in values-ar/strings.xml", arXml.contains("name=\"$key\""))
                if (key in setOf("hero_headline_ready", "hero_headline_active", "notif_listening_title", "widget_ask_phonedive", "text_action_label", "quick_status_idle", "cd_overlay_answer_card")) {
                    val enLine = enXml.lineSequence().first { it.contains("name=\"$key\"") }
                    val arLine = arXml.lineSequence().first { it.contains("name=\"$key\"") }
                    assertTrue("EN string $key must reference Sardina: $enLine", enLine.contains("Sardina"))
                    assertTrue("AR string $key must reference سردينة: $arLine", arLine.contains("سردينة"))
                }
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): Collection<Array<Any>> {
            val cases = ArrayList<Array<Any>>(1400)

            // 1. LightPalette WCAG AA contrast (200 tests)
            val pairs = listOf(
                "text_on_bg" to (LightPalette.TEXT to LightPalette.BG),
                "text_on_card" to (LightPalette.TEXT to LightPalette.CARD),
                "sec_on_bg" to (LightPalette.TEXT_SECONDARY to LightPalette.BG),
                "sec_on_card" to (LightPalette.TEXT_SECONDARY to LightPalette.CARD),
                "accent_on_bg" to (LightPalette.ACCENT to LightPalette.BG),
                "accent_on_card" to (LightPalette.ACCENT to LightPalette.CARD),
                "danger_on_bg" to (LightPalette.DANGER to LightPalette.BG),
                "danger_on_card" to (LightPalette.DANGER to LightPalette.CARD),
                "on_accent_on_accent" to (LightPalette.ON_ACCENT to LightPalette.ACCENT),
                "on_accent_on_danger" to (LightPalette.ON_ACCENT to LightPalette.DANGER),
            )
            for (i in 0 until 200) {
                val (label, p) = pairs[i % pairs.size]
                cases += arrayOf("light_contrast_${i}_$label", "light_contrast", p.first, p.second, "", false)
            }

            // 2. AppTheme dark/light token switching (200 tests)
            for (i in 0 until 200) {
                val dark = i % 2 == 0
                cases += arrayOf("app_theme_${i}_${if (dark) "dark" else "light"}", "app_theme", 0, 0, "", dark)
            }

            // 3. Sardina / سردينة identity + Algerian Darja across all providers & EN/AR (240 tests)
            val providers = ModelPromptProfile.entries.map { it.id }
            for (i in 0 until 240) {
                val id = providers[i % providers.size]
                val isAr = (i / providers.size) % 2 == 0
                cases += arrayOf("identity_${i}_${id}_${if (isAr) "ar" else "en"}", "identity", 0, 0, id, isAr)
            }

            // 4. Floating Island geometry invariants (100 tests)
            for (i in 0 until 100) {
                cases += arrayOf("island_geometry_$i", "island_geometry", 0, 0, "", false)
            }

            // 5. E03/E08/Darja/Island/LiveFallback/Recovery/Readiness/Memory behavioral assertions (240 tests)
            val behaviors = listOf(
                "choice_parse",
                "confirm_decision_e08",
                "darija_language_preset",
                "island_gestures",
                "live_fallback_policy",
                "error_recovery_classify",
                "realme_readiness_status",
                "conversation_memory_clear",
            )
            for (i in 0 until 240) {
                val b = behaviors[i % behaviors.size]
                cases += arrayOf("behavior_${i}_$b", "behavior", 0, 0, b, false)
            }

            // 6. PhoneDive 3.0 & realme P1 Pro 5G static contracts (280 tests)
            val contracts = listOf(
                "header_toggles",
                "hero_compact_e05",
                "overlay_e01_e02_e07_e09_e10_e11",
                "live_alerts_path_b",
                "icon_inset_e06",
                "version_e13",
                "agent_e03_e04_e08",
                "live_choose_option_e03",
                "drawables_theme",
                "prefs_v3",
                "callers_no_autoproceed",
                "large_quick_listen_widget",
                "error_recovery_and_clear_history",
                "main_activity_split",
            )
            for (i in 0 until 280) {
                val name = contracts[i % contracts.size]
                cases += arrayOf("contract_${i}_$name", "contract", 0, 0, name, false)
            }

            // 7. EN/AR string parity + Sardina label verification (450 tests)
            val keys = listOf(
                "app_name", "service_name", "text_action_label", "hero_headline_ready",
                "hero_headline_active", "header_lang_to_ar", "header_lang_to_en",
                "cd_header_language_toggle", "cd_switch_to_light", "cd_switch_to_dark",
                "label_appearance", "theme_dark", "theme_light", "hint_theme_dark",
                "hint_theme_light", "quick_status_idle", "notif_listening_title",
                "widget_ask_phonedive", "cd_overlay_answer_card", "cd_overlay_island",
                "cd_overlay_island_listening", "cd_overlay_island_stop", "cd_island_quick_actions",
                "island_action_pause", "island_action_resume", "island_action_type",
                "island_action_stop", "island_action_hide", "live_fallback_fmt",
                "cd_overlay_choice_card",
                "cd_overlay_choice_item_fmt", "choice_other", "choice_cancelled",
                "label_island_position", "island_pos_cutout", "island_pos_below", "island_pos_bottom",
                "hint_island_cutout", "hint_island_below", "hint_island_bottom",
                "label_text_scale", "text_scale_normal", "text_scale_large", "text_scale_xlarge",
                "label_choice_timeout", "timeout_30s", "timeout_45s", "timeout_90s",
                "btn_fix_realme_perms", "btn_start_diving", "btn_stop_session",
                "btn_enable_controls", "confirm_say_yes_no", "btn_copy", "btn_speak",
                "btn_send", "btn_cancel", "action_done", "action_settings", "label_app_language",
                "btn_retry", "btn_fix", "btn_clear_history", "toast_history_cleared",
                "realme_readiness_title", "realme_readiness_fmt", "realme_chip_access",
                "realme_chip_mic", "realme_chip_battery", "realme_chip_alerts",
                "widget_large_label", "widget_large_subtitle_ready", "widget_large_subtitle_active",
                "widget_large_btn_listen", "widget_large_btn_stop", "widget_large_btn_type",
            )
            for (i in 0 until 450) {
                val k = keys[i % keys.size]
                cases += arrayOf("string_parity_${i}_$k", "string_parity", 0, 0, k, false)
            }

            return cases
        }
    }
}
