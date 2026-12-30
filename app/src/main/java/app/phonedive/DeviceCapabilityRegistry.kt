package app.phonedive

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Typed capability honesty states (PhoneDive 4.0 — F009, F010, F027, F028).
 * Critical invariant: UNKNOWN must NEVER be flattened into UNAVAILABLE/UNSUPPORTED.
 */
enum class CapabilityStatus {
    VERIFIED,
    DETECTED,
    AVAILABLE_NOT_TESTED,
    UNAVAILABLE,
    BLOCKED_BY_PERMISSION,
    UNKNOWN,
}

data class CapabilityEntry<T>(
    val key: String,
    val value: T?,
    val status: CapabilityStatus,
    val source: String,
    val observedAtMs: Long,
    val confidence: String,
    val limitations: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("value", value ?: JSONObject.NULL)
        put("status", status.name)
        put("source", source)
        put("observedAtMs", observedAtMs)
        put("confidence", confidence)
        if (limitations.isNotBlank()) put("limitations", limitations)
    }
}

/**
 * Pure JVM-testable device & capability snapshot produced by [DeviceCapabilityRegistry].
 * Separates local speech AI (Silero VAD / wakeword ONNX) from local chat LLM (not bundled).
 */
data class DeviceSnapshot(
    val entries: List<CapabilityEntry<*>>,
    val capturedAtMs: Long,
) {
    fun entry(key: String): CapabilityEntry<*>? = entries.firstOrNull { it.key == key }

    fun toCompactJson(): String = JSONObject().apply {
        put("capturedAtMs", capturedAtMs)
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        put("capabilities", arr)
    }.toString()

    fun toSummaryText(): String {
        val parts = ArrayList<String>()
        fun add(label: String, key: String) {
            val e = entry(key) ?: return
            val v = e.value?.toString()?.takeIf { it.isNotBlank() } ?: e.status.name
            parts += "$label: $v [${e.status.name}]"
        }
        add("Device", "device_model")
        add("OS", "android_api")
        add("CPU", "cpu_cores")
        add("RAM", "memory_mb")
        add("Storage", "storage_free_gb")
        add("Multi-Window", "multi_window_state")
        add("Local Speech AI", "local_speech_ai")
        add("Local LLM", "local_llm")
        add("Live Alerts OEM", "oem_live_alerts")
        return parts.joinToString(" | ")
    }
}

/**
 * Single source of truth for real Android device facts and honest capability checks.
 * Collects only genuine Android API values — zero guessed hardware or OEM flags.
 */
object DeviceCapabilityRegistry {

    fun evaluateOemLiveAlerts(notificationsGranted: Boolean): CapabilityEntry<String> = CapabilityEntry(
        key = "oem_live_alerts",
        value = if (notificationsGranted) "notification_allowed_oem_unverified" else "notifications_blocked",
        status = if (notificationsGranted) CapabilityStatus.UNKNOWN else CapabilityStatus.BLOCKED_BY_PERMISSION,
        source = "NotificationManager (no public OEM Live Alerts API)",
        observedAtMs = System.currentTimeMillis(),
        confidence = "low",
        limitations = "Standard notification permission never confirms OEM Live Alerts / island capsule support.",
    )

    fun evaluateLocalAi(hasVadAsset: Boolean, hasWakeAsset: Boolean): Pair<CapabilityEntry<String>, CapabilityEntry<String>> {
        val now = System.currentTimeMillis()
        val speechVal = when {
            hasVadAsset && hasWakeAsset -> "Silero VAD + WakeWord ONNX"
            hasVadAsset -> "Silero VAD ONNX"
            hasWakeAsset -> "WakeWord ONNX"
            else -> "none"
        }
        val speech = CapabilityEntry(
            key = "local_speech_ai",
            value = speechVal,
            status = if (hasVadAsset || hasWakeAsset) CapabilityStatus.DETECTED else CapabilityStatus.UNAVAILABLE,
            source = "APK assets/vad & assets/wakeword",
            observedAtMs = now,
            confidence = "high",
            limitations = "On-device audio detection only; not a conversational LLM.",
        )
        val llm = CapabilityEntry(
            key = "local_llm",
            value = "not_bundled",
            status = CapabilityStatus.UNAVAILABLE,
            source = "PhoneDive package manifest & assets",
            observedAtMs = now,
            confidence = "high",
            limitations = "No local chat/reasoning LLM weights are bundled or configured; cloud/bridge provider required.",
        )
        return speech to llm
    }

    fun collect(
        ctx: Context,
        accessibilityConnected: Boolean = AgentService.instance != null,
        inMultiWindow: Boolean = false,
        visibleSplitCount: Int = 0,
    ): DeviceSnapshot {
        val now = System.currentTimeMillis()
        val entries = ArrayList<CapabilityEntry<*>>()

        // Device & OS identity
        val modelStr = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})".trim()
        entries += CapabilityEntry("device_model", modelStr, CapabilityStatus.VERIFIED, "android.os.Build", now, "high")
        entries += CapabilityEntry(
            "android_api",
            "API ${Build.VERSION.SDK_INT} / patch ${Build.VERSION.SECURITY_PATCH}",
            CapabilityStatus.VERIFIED,
            "android.os.Build.VERSION",
            now,
            "high",
        )

        // CPU & ABIs
        val cores = Runtime.getRuntime().availableProcessors()
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        entries += CapabilityEntry("cpu_cores", "$cores cores ($abis)", CapabilityStatus.VERIFIED, "Runtime & Build.SUPPORTED_ABIS", now, "high")

        // Memory
        val am = ctx.getSystemService(ActivityManager::class.java)
        if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val totalMb = mi.totalMem / (1024L * 1024L)
            val availMb = mi.availMem / (1024L * 1024L)
            entries += CapabilityEntry(
                "memory_mb",
                "${availMb}MB free / ${totalMb}MB total (lowMemory=${mi.lowMemory})",
                CapabilityStatus.VERIFIED,
                "ActivityManager.MemoryInfo",
                now,
                "high",
            )
        } else {
            entries += CapabilityEntry<String>("memory_mb", null, CapabilityStatus.UNKNOWN, "ActivityManager", now, "low")
        }

        // Storage
        runCatching {
            val st = StatFs(Environment.getDataDirectory().path)
            val freeGb = st.availableBytes / (1024.0 * 1024.0 * 1024.0)
            val totalGb = st.totalBytes / (1024.0 * 1024.0 * 1024.0)
            entries += CapabilityEntry(
                "storage_free_gb",
                "${"%.1f".format(Locale.US, freeGb)} GB free / ${"%.0f".format(Locale.US, totalGb)} GB",
                CapabilityStatus.VERIFIED,
                "StatFs(data)",
                now,
                "high",
            )
        }.onFailure {
            entries += CapabilityEntry<String>("storage_free_gb", null, CapabilityStatus.UNKNOWN, "StatFs(data)", now, "low")
        }

        // Display & refresh rate
        runCatching {
            val wm = ctx.getSystemService(WindowManager::class.java)
            val dm = ctx.resources.displayMetrics
            val hz = wm?.defaultDisplay?.refreshRate ?: 0f
            val hzLabel = if (hz > 0f) " @ ${"%.0f".format(Locale.US, hz)}Hz" else ""
            entries += CapabilityEntry(
                "display",
                "${dm.widthPixels}x${dm.heightPixels}$hzLabel",
                CapabilityStatus.DETECTED,
                "DisplayMetrics/Display",
                now,
                "high",
            )
        }

        // Battery & thermal
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val bIntent = runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val status = bIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pm = ctx.getSystemService(PowerManager::class.java)
        val powerSave = pm?.isPowerSaveMode == true
        val thermal = runCatching { pm?.currentThermalStatus ?: -1 }.getOrDefault(-1)
        entries += CapabilityEntry(
            "battery",
            "${if (pct >= 0) "$pct%" else "unknown"}${if (charging) " charging" else ""}, powerSave=$powerSave, thermal=$thermal",
            if (pct >= 0) CapabilityStatus.VERIFIED else CapabilityStatus.UNKNOWN,
            "BatteryManager & PowerManager",
            now,
            if (pct >= 0) "high" else "low",
        )

        // Permissions
        val micGranted = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notifGranted = runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
        }.getOrDefault(false)
        val batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true

        entries += CapabilityEntry(
            "accessibility_service",
            if (accessibilityConnected) "connected" else "disabled",
            if (accessibilityConnected) CapabilityStatus.VERIFIED else CapabilityStatus.BLOCKED_BY_PERMISSION,
            "AgentService.instance",
            now,
            "high",
        )
        entries += CapabilityEntry(
            "microphone_permission",
            if (micGranted) "granted" else "denied",
            if (micGranted) CapabilityStatus.VERIFIED else CapabilityStatus.BLOCKED_BY_PERMISSION,
            "Context.checkSelfPermission",
            now,
            "high",
        )
        entries += CapabilityEntry(
            "battery_unrestricted",
            if (batteryUnrestricted) "unrestricted" else "optimized",
            if (batteryUnrestricted) CapabilityStatus.VERIFIED else CapabilityStatus.AVAILABLE_NOT_TESTED,
            "PowerManager.isIgnoringBatteryOptimizations",
            now,
            "high",
        )
        entries += CapabilityEntry(
            "notification_permission",
            if (notifGranted) "granted" else "blocked",
            if (notifGranted) CapabilityStatus.VERIFIED else CapabilityStatus.BLOCKED_BY_PERMISSION,
            "NotificationManager.areNotificationsEnabled",
            now,
            "high",
        )

        // OEM Live Alerts strictly separated from notification permission (never claimed supported)
        entries += evaluateOemLiveAlerts(notifGranted)

        // Multi-window / split-screen state
        val mwValue = when {
            visibleSplitCount >= 2 -> "split_observed ($visibleSplitCount windows)"
            inMultiWindow -> "activity_in_multi_window"
            else -> "single_window"
        }
        entries += CapabilityEntry(
            "multi_window_state",
            mwValue,
            if (visibleSplitCount >= 2 || inMultiWindow) CapabilityStatus.VERIFIED else CapabilityStatus.DETECTED,
            "Activity.isInMultiWindowMode & SplitState",
            now,
            "high",
            limitations = "OEM split-screen launch varies; success is only reported when >=2 distinct app windows are observed.",
        )

        // Honest Local Speech AI vs Local LLM separation
        val hasVad = runCatching { ctx.assets.list("vad")?.any { it.endsWith(".onnx") } == true }.getOrDefault(false)
        val hasWake = runCatching { ctx.assets.list("wakeword")?.any { it.endsWith(".onnx") } == true }.getOrDefault(false)
        val (speech, llm) = evaluateLocalAi(hasVad, hasWake)
        entries += speech
        entries += llm

        return DeviceSnapshot(entries = entries, capturedAtMs = now)
    }
}
