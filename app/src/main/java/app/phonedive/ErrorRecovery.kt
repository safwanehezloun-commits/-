package app.phonedive

/** Pure JVM-testable error classifier deciding the primary recovery button on Overlay.showErrorCard. */
object ErrorRecovery {
    enum class ActionKind { RETRY, FIX_SETTINGS, FIX_PERMISSIONS }

    fun classify(error: String): ActionKind {
        val e = error.lowercase()
        val isPerm = e.contains("permission") || e.contains("accessibility") ||
            e.contains("microphone") || e.contains("open mic") || e.contains("could not open mic") ||
            e.contains("أذونات") || e.contains("صلاحية") || e.contains("الميكرو")
        if (isPerm) return ActionKind.FIX_PERMISSIONS

        val isSettings = e.contains("api key") || e.contains("add your") || e.contains("add a ") ||
            e.contains("sign in") || e.contains("signin") || e.contains("unauthorized") ||
            e.contains("401") || e.contains("403") || e.contains("invalid key") ||
            e.contains("bridge") || e.contains("مفتاح") || e.contains("تسجيل الدخول")
        if (isSettings) return ActionKind.FIX_SETTINGS

        return ActionKind.RETRY
    }
}
