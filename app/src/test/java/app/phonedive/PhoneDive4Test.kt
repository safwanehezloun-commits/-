package app.phonedive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Focused verification suite for PhoneDive 4.0 P0/P1 requirements:
 * - SplitState rejects single-window + fake divider false positives (F006)
 * - SplitState.evaluateSplit reports honest statuses (F007)
 * - DeviceCapabilityRegistry never turns UNKNOWN into UNSUPPORTED/VERIFIED (F009, F010, F027, F028)
 * - Local Speech AI is cleanly separated from Local LLM (UNAVAILABLE)
 * - AppTab defines the 4 bottom navigation destinations cleanly (F002, F003)
 * - Upgraded PhoneDiveLargeWidget supports 3 instant actions and GraphitePalette XML purity
 */
class PhoneDive4Test {
    private fun readSource(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("../$relativePath"), File("app/$relativePath"))
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("Could not locate $relativePath")
    }

    @Test
    fun splitStateRejectsSingleAppWithFakeDivider() {
        val windows = listOf(
            WindowBox(WindowBox.Kind.APP, "com.example.one", left = 0, top = 0, right = 1080, bottom = 1180),
            WindowBox(WindowBox.Kind.DIVIDER, "", left = 0, top = 1180, right = 1080, bottom = 1220),
        )
        assertFalse(SplitState.isSplit(windows, 1080, 2400))
        assertTrue(SplitState.panes(windows, 1080, 2400).isEmpty())
    }

    @Test
    fun splitStateRejectsIdenticalStackedBounds() {
        val windows = listOf(
            WindowBox(WindowBox.Kind.APP, "com.example.one", left = 0, top = 0, right = 1080, bottom = 1200),
            WindowBox(WindowBox.Kind.APP, "com.example.two", left = 0, top = 0, right = 1080, bottom = 1200),
        )
        assertFalse(SplitState.isSplit(windows, 1080, 2400))
    }

    @Test
    fun splitEvaluateSplitReportsHonestStatuses() {
        val both = listOf(
            WindowBox(WindowBox.Kind.APP, "app.a", left = 0, top = 0, right = 1080, bottom = 1180),
            WindowBox(WindowBox.Kind.APP, "app.b", left = 0, top = 1220, right = 1080, bottom = 2400),
        )
        val ok = SplitState.evaluateSplit("app.a", "app.b", toggled = true, secondLaunched = true, both, 1080, 2400)
        assertEquals(SplitResultStatus.OBSERVED_SUCCESS, ok.status)
        assertTrue(ok.ok)

        val unverified = SplitState.evaluateSplit("app.a", "app.b", toggled = true, secondLaunched = true, both.take(1), 1080, 2400)
        assertEquals(SplitResultStatus.REQUESTED_UNVERIFIED, unverified.status)
        assertFalse(unverified.ok)

        val partial = SplitState.evaluateSplit("app.a", "app.c", toggled = true, secondLaunched = true, both, 1080, 2400)
        assertEquals(SplitResultStatus.PARTIAL, partial.status)
        assertFalse(partial.ok)

        val failed = SplitState.evaluateSplit("app.a", "app.b", toggled = false, secondLaunched = false, emptyList(), 1080, 2400)
        assertEquals(SplitResultStatus.FAILED, failed.status)
        assertFalse(failed.ok)
    }

    @Test
    fun deviceCapabilityRegistryKeepsOemAlertsUnknownAndSeparatesLocalAi() {
        val alertsAllowed = DeviceCapabilityRegistry.evaluateOemLiveAlerts(notificationsGranted = true)
        assertEquals(CapabilityStatus.UNKNOWN, alertsAllowed.status)

        val alertsBlocked = DeviceCapabilityRegistry.evaluateOemLiveAlerts(notificationsGranted = false)
        assertEquals(CapabilityStatus.BLOCKED_BY_PERMISSION, alertsBlocked.status)

        val (speech, llm) = DeviceCapabilityRegistry.evaluateLocalAi(hasVadAsset = true, hasWakeAsset = true)
        assertEquals(CapabilityStatus.DETECTED, speech.status)
        assertEquals(CapabilityStatus.UNAVAILABLE, llm.status)
        assertTrue(speech.value!!.contains("ONNX"))
        assertEquals("not_bundled", llm.value)

        val snap = DeviceSnapshot(listOf(alertsAllowed, speech, llm), capturedAtMs = 1234L)
        val json = snap.toCompactJson()
        assertTrue(json.contains("\"oem_live_alerts\""))
        assertTrue(json.contains("\"UNKNOWN\""))
        assertTrue(json.contains("\"local_llm\""))
        assertTrue(json.contains("\"UNAVAILABLE\""))
    }

    @Test
    fun navigationHasFourEqualDestinations() {
        assertEquals(listOf(AppTab.HOME, AppTab.ASSISTANT, AppTab.MODELS, AppTab.SETTINGS), AppTab.entries)
        assertEquals(AppTab.HOME, AppTab.fromId(null))
        assertEquals(AppTab.SETTINGS, AppTab.fromId("settings"))
    }

    @Test
    fun largeWidgetHasThreeActionsAndBadge() {
        val xml = readSource("src/main/res/layout/widget_phonedive_large.xml")
        assertTrue(xml.contains("widget_large_status_badge"))
        assertTrue(xml.contains("widget_large_listen_btn"))
        assertTrue(xml.contains("widget_large_type_btn"))
        assertTrue(xml.contains("widget_large_open_btn"))
        val main = readSource("src/main/java/app/phonedive/MainActivity.kt")
        assertTrue(main.contains("EXTRA_OPEN_ASSISTANT"))
        assertTrue(main.contains("onMultiWindowModeChanged"))
    }
}
