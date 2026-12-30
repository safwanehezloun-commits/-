package app.phonedive

/** Text helpers for English, Arabic (MSA, Levantine, Algerian Darija), and French speech. */
object Words {
    private val tashkeel = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val bidiControls = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val punctuation = Regex("[\\p{Punct}،؟؛«»“”…،؛—–]")
    private val whitespace = Regex("\\s+")

    /** Lowercase, no punctuation, one space, and one spelling for each Arabic letter form. */
    fun norm(text: String): String = text.lowercase()
        .replace(bidiControls, "")
        .replace(tashkeel, "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
        .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3').replace('٤', '4')
        .replace('٥', '5').replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
        .replace('é', 'e').replace('è', 'e').replace('ê', 'e').replace('ë', 'e')
        .replace('à', 'a').replace('â', 'a').replace('ç', 'c')
        .replace('î', 'i').replace('ï', 'i').replace('ô', 'o').replace('ù', 'u').replace('û', 'u')
        .replace(punctuation, " ")
        .split(whitespace).filter { it.isNotEmpty() }.joinToString(" ")

    fun hasArabic(text: String) = text.any { it in '\u0600'..'\u06FF' }

    // Note: "استنى" is strictly a Pause/Wait command, NEVER in stop (prevents cancelling tasks when pausing).
    private val stop = setOf(
        "stop", "stop stop", "stop it", "cancel", "abort", "never mind", "nevermind",
        "وقف", "اوقف", "بس", "خلص", "خلاص", "الغي", "كنسل", "وقف وقف", "ستوب",
        // Algerian Darija
        "حبس", "احبس", "حبس حبس", "وقف درك", "حبس درك",
        // French
        "arrete", "annule", "annuler", "stopper",
    ).map(::norm).toSet()

    /** The whole utterance is a stop command. "بس افتح" (but open) or "استنى" (wait/pause) is not. */
    fun isStop(text: String) = norm(text) in stop

    private val pause = setOf(
        "wait", "wait a sec", "wait a second", "wait a minute", "wait a moment",
        "hold on", "hold on a sec", "hold on a second", "one second", "one sec",
        "hang on", "pause", "pause it", "give me a second",
        "استنى", "استني", "انتظر", "لحظه", "ثواني", "ثانيه", "توقف مؤقت",
        // Algerian Darija
        "اصبر", "اصبري", "دقيقه", "استنى شويه", "اصبر شويه",
        // French
        "attends", "attendez", "un instant", "une seconde",
    ).map(::norm).toSet()

    fun isPause(text: String) = norm(text) in pause

    private val yes = setOf(
        "yes", "yeah", "yep", "yup", "ok", "okay", "sure", "do it", "go", "go ahead", "confirm",
        "approve", "install", "send", "send it", "yes please", "proceed",
        "اه", "ايوه", "ايوا", "نعم", "اكيد", "تمام", "ماشي", "يلا", "موافق",
        "ابعث", "ابعت", "ارسل", "اوكي", "طبعا", "ثبت", "ثبتها", "نزل", "نزلها",
        // Algerian Darija
        "واه", "ايه", "مليح", "صح", "صحيح", "داكور",
        // French
        "oui", "ouais", "d accord", "daccord", "ok vas y", "confirme", "confirmer", "vas y",
    ).map(::norm).toSet()

    private val no = setOf(
        "no", "nope", "nah", "don't", "dont", "don t", "do not", "never", "cancel", "stop", "abort", "skip",
        "nevermind", "never mind", "no thanks", "not now", "reject", "decline",
        "لا", "لاء", "بلاش", "الغي", "الغاء", "كنسل", "الغيها", "كنسلها", "وقف", "اترك", "اتركها",
        "مش موافق", "ماشي موافق", "غير موافق", "غير صحيح", "غير متاكد",
        "ما توافق", "لا توافق", "لا ترسل", "لا تحذف", "لا تدفع",
        // Algerian Darija
        "لالا", "ماكانش", "ماشي مليح", "ماشي هاكا", "ماشي درك", "حبس", "احبس", "خليه", "خليها",
        // French
        "non", "pas maintenant", "annule", "annuler", "refuser", "non merci",
    ).map(::norm).toSet()

    /** Tokens that unambiguously negate a phrase anywhere in the reply. */
    private val hardNegators = setOf(
        "no", "nope", "nah", "not", "don", "dont", "doesn", "didn", "won", "cant", "cannot", "never",
        "cancel", "stop", "abort", "skip", "reject", "decline", "refuse",
        "لا", "لاء", "لالا", "مش", "ما", "موش", "مو", "بلاش", "الغي", "الغاء", "كنسل",
        "الغيها", "كنسلها", "وقف", "اترك", "اتركها", "حبس", "احبس", "بدون",
        "non", "pas", "jamais", "aucun", "annule", "annuler", "refuse", "refuser", "arrete",
    ).map(::norm).toSet()

    /**
     * Strict yes/no classifier:
     * - Returns `false` if the normalized text is in `no`, contains any negator token,
     *   or uses Algerian Darija negation `"ماشي <word>"` (e.g. `"ماشي موافق"`).
     * - Returns `true` ONLY when the ENTIRE normalized reply is in the explicit `yes` set.
     * - Otherwise returns `null` (ambiguous / new instruction — ask again).
     */
    fun yesNo(text: String): Boolean? {
        val t = norm(text)
        if (t.isEmpty()) return null
        val words = t.split(' ')
        if (t in no) return false
        if (words.any { it in hardNegators }) return false
        // In Algerian Darija, standalone "ماشي" can mean "ok", but "ماشي <word>" means "not <word>".
        if (words.size >= 2 && "ماشي" in words) return false
        if (t in yes) return true
        return null
    }

    private val strictYes = setOf(
        "yes", "yeah", "yep", "ok", "okay", "sure", "confirm", "go ahead", "do it",
        "yes please", "send", "send it", "delete", "delete it", "proceed",
        "نعم", "اه", "ايوه", "ايوا", "اكيد", "تمام", "ماشي", "موافق", "اوكي", "يلا",
        "نعم نعم", "اه اه", "ابعث", "ابعت", "ابعثها", "ابعتها", "ارسل", "ارسلها",
        "احذف", "احذفها", "امسح", "امسحها", "حذف", "ارسال", "كمل",
        "واه", "ايه", "داكور", "oui", "confirme", "confirmer",
    ).map(::norm).toSet()

    /** Strict spoken confirmation for Live mode (negative always wins; requires exact explicit approval phrase). */
    fun strictSpokenConfirm(text: String): Boolean? {
        val t = norm(text)
        if (t.isEmpty()) return null
        val yn = yesNo(t)
        if (yn == false) return false
        if (t in strictYes) return true
        return null
    }

    private val resume = setOf(
        "continue", "go on", "resume", "keep going", "carry on",
        "كمل", "كملي", "كمل كمل", "يلا كمل", "استمر", "تابع",
        // Algerian Darija & French
        "زيد كمل", "عاود كمل", "reprends", "reprendre", "continuer",
    ).map(::norm).toSet()

    fun isResume(text: String) = norm(text) in resume

    /** Outcome of classifying a spoken/typed reply to a confirmation card (E08). */
    enum class ConfirmDecision { APPROVE, DECLINE, STEER }

    private val steerHints = setOf(
        "بدل", "غير", "غيرها", "غيرو", "اختار", "اختر", "اخرى", "ثانيه", "ثاني",
        "بدلها", "خلي", "شوف", "افتح", "ابحث", "زيد", "نقص", "رجع", "واش", "شحال", "كم", "علاش",
        "instead", "other", "another", "different", "change", "pick", "choose", "switch",
        "replace", "edit", "modify", "what", "how", "why", "check", "open",
        "autre", "change", "changer", "choisis", "choisir", "plutot", "combien", "regarde",
    ).map(::norm).toSet()

    /**
     * E08 safe confirmation reply classifier:
     * - Exact explicit approval -> [ConfirmDecision.APPROVE]
     * - Short/plain refusal (e.g. "لا", "لا ترسل", "ماشي موافق", "no", "non") -> [ConfirmDecision.DECLINE]
     * - Longer phrase starting with a refusal that gives a new direction (e.g. "لا، اختار غيرها")
     *   -> [ConfirmDecision.STEER] (NEVER executes the pending action!)
     */
    fun confirmDecision(text: String): ConfirmDecision {
        val t = norm(text)
        if (t.isEmpty()) return ConfirmDecision.STEER
        val words = t.split(' ')
        if (t in no) return ConfirmDecision.DECLINE
        val hasSteerHint = words.any { it in steerHints }
        val hasNeg = words.any { it in hardNegators }
        if (hasNeg && words.size >= 3 && hasSteerHint) return ConfirmDecision.STEER
        return when (yesNo(t)) {
            true -> ConfirmDecision.APPROVE
            false -> ConfirmDecision.DECLINE
            null -> ConfirmDecision.STEER
        }
    }
}
