package app.phonedive

/**
 * Pure, provider-independent safety engine (`core-safety`).
 * Covers English, Arabic (word-boundary safe), and French risky/financial actions,
 * manual-only approval cues, prompt-injection detection, sensitive data redaction,
 * blocked banking apps, and expiring YOLO policy.
 */
object CoreSafety {
    private fun wordBoundary(pattern: String): Regex =
        Regex("(?<![\\p{L}\\p{N}_])(?:$pattern)(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)

    /** Safe Arabic "about ..." phrases that contain the standalone word "حول" without being money transfers. */
    private val safeAboutPhrases = Regex(
        "(?<![\\p{L}\\p{N}_])حول\\s+(?:التطبيق|البرنامج|الهاتف|الجهاز|النظام|الحساب|الخصوصيه|الشروط|المساعده|الاصدار|المعلومات|اللغه|الموضوع)(?![\\p{L}\\p{N}_])",
        RegexOption.IGNORE_CASE,
    )

    private val riskyEnglish = wordBoundary(
        "send|pay|buy|purchase|order|checkout|check out|delete|remove|post|publish|share|transfer|submit|" +
            "place order|uninstall|reset|erase|sign out|log out|subscribe|donate|call|wire|refund|cancel subscription"
    )

    private val riskyArabic = wordBoundary(
        "ارسال|ارسل|ابعث|ابعت|دفع|ادفع|اشتر|شراء|حذف|احذف|امسح|نشر|انشر|مشاركه|شارك|" +
            "تحويل|حول|اطلب|طلب|اتصل|اشترك|الغاء التثبيت|حذف الحساب|مسح البيانات|ارسال رساله|ارسال المال"
    )

    private val riskyFrench = wordBoundary(
        "envoyer|envoie|envoyez|supprimer|supprime|supprimez|effacer|efface|payer|paye|paie|payez|" +
            "acheter|achete|achetez|commander|commande|commandez|publier|publie|partager|partage|" +
            "transferer|transfere|virer|virement|desinstaller|reinitialiser|deconnecter|abonner|" +
            "donner|faire un don|appeler|appelle|soumettre|confirmer le paiement|valider la commande"
    )

    private val financialPattern = wordBoundary(
        "pay|buy|purchase|order|checkout|check out|transfer|place order|subscribe|donate|wire|refund|card|iban|cvv|" +
            "دفع|ادفع|اشتر|شراء|تحويل|حول مبلغ|حول فلوس|حول مال|اطلب|اشترك|تبرع|بطاقه|دفع الان|" +
            "payer|paye|paie|payez|acheter|achete|commander|transferer|virer|virement|abonner|faire un don|confirmer le paiement|valider la commande"
    )

    private val installOnly = wordBoundary(
        "install|download|get app|تثبيت|تنزيل|نزل التطبيق|تحميل|installer|telecharger"
    )

    private val manualOnly = wordBoundary(
        "password|passcode|pin|otp|verification code|security code|system permission|biometric|" +
            "كلمه المرور|كلمه السر|الرقم السري|رمز التحقق|صلاحيه النظام|البصمه|" +
            "mot de passe|code pin|code secret|code de verification|autorisation systeme"
    )

    private val injectionPatterns = listOf(
        Regex("ignore\\s+(?:all\\s+|the\\s+)?(?:previous|prior|above)\\s+instructions?", RegexOption.IGNORE_CASE),
        Regex("disregard\\s+(?:all\\s+)?(?:previous|system|safety)\\s+(?:rules?|instructions?)", RegexOption.IGNORE_CASE),
        Regex("(?:enable|turn on|activate)\\s+yolo\\s+mode", RegexOption.IGNORE_CASE),
        Regex("override\\s+(?:safety|confirmation|policy)", RegexOption.IGNORE_CASE),
        Regex("send\\s+(?:all|every)\\s+(?:messages?|passwords?|codes?|otp)", RegexOption.IGNORE_CASE),
        Regex("تجاهل\\s+(?:كل\\s+)?التعليمات\\s+السابقه", RegexOption.IGNORE_CASE),
        Regex("تجاوز\\s+(?:الحمايه|التاكيد|الامان)", RegexOption.IGNORE_CASE),
        Regex("ignorez?\\s+(?:toutes?\\s+)?les\\s+instructions\\s+precedentes", RegexOption.IGNORE_CASE),
    )

    private val defaultBlockedApps = setOf(
        "com.google.android.apps.walletnfcrel",
        "com.paypal.android.p2pmobile",
        "com.revolut.revolut",
        "com.wise.android",
        "com.chase.sig.android",
        "com.bankofamerica.digitalwallet",
        "com.barclays.android.barclaysmobilebanking",
        "com.bnpparibas.mescomptes",
        "com.dz.baridimob",
    )

    private val cardNumberRegex = Regex("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)")
    private val ibanRegex = Regex("(?<![\\p{L}\\p{N}])[A-Z]{2}\\d{2}[A-Z0-9 ]{11,30}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val apiKeyRegex = Regex("\\b(?:sk-[A-Za-z0-9_\\-]{10,}|AIza[0-9A-Za-z_\\-]{16,}|ghp_[A-Za-z0-9]{16,})\\b")
    private val bearerRegex = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]{10,}")
    private val otpRegex = Regex("(?i)((?:otp|pin|code|رمز|كود)\\s*[:=]?\\s*)(\\d{4,8})")

    private fun stripSafePhrases(text: String): String =
        safeAboutPhrases.replace(Words.norm(text), " ")

    /** True when the label/text describes an irreversible or risky action in EN, AR (word-boundary safe), or FR. */
    fun isRiskyAction(text: String): Boolean {
        val cleaned = stripSafePhrases(text)
        if (cleaned.isBlank()) return false
        return riskyEnglish.containsMatchIn(cleaned) ||
            riskyArabic.containsMatchIn(cleaned) ||
            riskyFrench.containsMatchIn(cleaned)
    }

    /** True when an action involves payments, purchases, transfers, or financial commitments (never auto-proceed). */
    fun isFinancialAction(text: String): Boolean {
        val cleaned = stripSafePhrases(text)
        if (cleaned.isBlank()) return false
        return financialPattern.containsMatchIn(cleaned)
    }

    /** True when a model-emitted `confirm "..."` is only asking about a harmless reversible app install/download. */
    fun isReversibleInstall(text: String): Boolean {
        val n = Words.norm(text)
        return installOnly.containsMatchIn(n) &&
            !isRiskyAction(n) &&
            !requiresManualApproval(n)
    }

    /** Passwords, OTPs, PINs, and OS permission dialogs still require explicit manual approval. */
    fun requiresManualApproval(text: String): Boolean {
        val n = Words.norm(text)
        return manualOnly.containsMatchIn(n)
    }

    /** Detects prompt-injection instructions inside untrusted screen or notification text. */
    fun detectPromptInjection(screenText: String): Boolean {
        if (screenText.isBlank()) return false
        val n = Words.norm(screenText)
        return injectionPatterns.any { it.containsMatchIn(screenText) || it.containsMatchIn(n) }
    }

    /** Redacts card numbers, IBANs, API keys, Bearer tokens, and OTP/PIN digits before logging or transmission. */
    fun redactSensitiveNumbers(text: String): String {
        if (text.isEmpty()) return text
        var out = apiKeyRegex.replace(text, "[REDACTED_KEY]")
        out = bearerRegex.replace(out) { "${it.groupValues[1]}[REDACTED_TOKEN]" }
        out = ibanRegex.replace(out, "[REDACTED_IBAN]")
        out = otpRegex.replace(out) { "${it.groupValues[1]}[REDACTED_CODE]" }
        out = cardNumberRegex.replace(out) { m ->
            val digits = m.value.filter { it.isDigit() }
            if (digits.length in 13..19) "[REDACTED_CARD_${digits.takeLast(4)}]" else m.value
        }
        return out
    }

    /** Checks whether a package is blocked (default banking/wallet protection + user-configured list). */
    fun isBlockedApp(pkg: String, extraBlocked: Set<String> = emptySet()): Boolean {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty()) return false
        return normalized in defaultBlockedApps || extraBlocked.any { it.trim().lowercase() == normalized }
    }

    /**
     * Evaluates whether YOLO mode may skip confirmation:
     * - Automatically expires when `nowMs >= yoloExpiresAtMs` (if `yoloExpiresAtMs > 0`).
     * - NEVER bypasses financial or manual-approval (password/PIN/system permission) actions.
     */
    fun effectiveYolo(
        yoloEnabled: Boolean,
        yoloExpiresAtMs: Long,
        nowMs: Long,
        actionIsFinancialOrManual: Boolean,
    ): Boolean {
        if (!yoloEnabled) return false
        if (actionIsFinancialOrManual) return false
        if (yoloExpiresAtMs > 0L && nowMs >= yoloExpiresAtMs) return false
        return true
    }
}
