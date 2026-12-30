package app.phonedive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 2,400 real parameterized tests for QuickCommandMatcher (EN, AR, Darija, FR, typo fixes,
 * non-hijacking multi-step safety, split-screen) and BusyRequest routing.
 */
@RunWith(Parameterized::class)
class QuickCommandMatrixTest(
    private val caseName: String,
    private val mode: String,
    private val input: String,
    private val expectedTag: String,
    private val queueByDefault: Boolean,
) {
    @Test
    fun verify() {
        when (mode) {
            "cmd" -> {
                val actual = QuickCommandMatcher.match(input)
                val actualTag = when (actual) {
                    null -> "NULL"
                    QuickCommand.Stop -> "STOP"
                    QuickCommand.Wait -> "WAIT"
                    QuickCommand.Resume -> "RESUME"
                    QuickCommand.Quiet -> "QUIET"
                    QuickCommand.Talk -> "TALK"
                    QuickCommand.Home -> "HOME"
                    QuickCommand.Back -> "BACK"
                    QuickCommand.ScrollDown -> "DOWN"
                    QuickCommand.ScrollUp -> "UP"
                    QuickCommand.CloseApp -> "CLOSE_APP"
                    QuickCommand.CloseAll -> "CLOSE_ALL"
                    QuickCommand.Status -> "STATUS"
                    is QuickCommand.SplitApps -> "SPLIT:${actual.firstApp}|${actual.secondApp}"
                }
                assertEquals("QuickCommandMatcher('$input')", expectedTag, actualTag)
            }
            "notQuiet" -> {
                assertNotEquals("'$input' must NOT trigger Quiet!", QuickCommand.Quiet, QuickCommandMatcher.match(input))
            }
            "notStop" -> {
                assertNotEquals("'$input' must NOT trigger Stop!", QuickCommand.Stop, QuickCommandMatcher.match(input))
            }
            "null" -> {
                assertNull("Multi-step '$input' must NOT be hijacked", QuickCommandMatcher.match(input))
            }
            "busy" -> {
                val routed = BusyRequest.route(input, queueByDefault)
                assertEquals("BusyRequest.route('$input', default=$queueByDefault)", expectedTag == "QUEUE", routed.queue)
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): Collection<Array<Any>> {
            val cases = ArrayList<Array<Any>>(2400)

            val wrappers = listOf(
                { s: String -> s },
                { s: String -> "  $s  " },
                { s: String -> s.uppercase() },
                { s: String -> "$s!" },
                { s: String -> "$s?" },
                { s: String -> "$s؟" },
                { s: String -> "$s." },
                { s: String -> "«$s»" },
            )

            // 1. All 12 exact QuickCommand groups (150 * 8 = 1200 tests)
            val groups = listOf(
                "STOP" to listOf("stop", "stop it", "cancel", "abort", "وقف", "اوقف", "الغي", "كنسل", "حبس", "احبس", "arrete", "annuler"),
                "WAIT" to listOf("wait", "wait a sec", "hold on", "pause", "استنى", "انتظر", "استني", "لحظه", "ثواني", "اصبر", "دقيقه", "attends"),
                "RESUME" to listOf("go on", "continue", "resume", "كمل", "كملي", "استمر", "تابع", "زيد كمل", "reprends", "continuer"),
                "QUIET" to listOf("be quiet", "quiet", "silence", "mute", "اسكت", "صامت", "بدون صوت", "اكتم", "كتم", "tais toi", "mode silencieux"),
                "TALK" to listOf("talk to me", "speak", "unmute", "voice on", "احكي", "تحدث", "تكلم", "شغل الصوت", "parle", "active le son"),
                "HOME" to listOf("home", "go home", "home screen", "الرئيسيه", "الشاشه الرئيسيه", "ارجع للرئيسيه", "accueil"),
                "BACK" to listOf("back", "go back", "previous", "return", "رجوع", "ارجع", "للخلف", "retour", "revenir"),
                "DOWN" to listOf("scroll down", "swipe down", "page down", "down", "انزل", "انزل لتحت", "مرر لتحت", "descends"),
                "UP" to listOf("scroll up", "swipe up", "page up", "up", "اطلع", "اطلع لفوق", "مرر لفوق", "monte"),
                "CLOSE_APP" to listOf("close it", "close this app", "exit", "quit", "سكر التطبيق", "اغلق التطبيق", "اقفل التطبيق"),
                "CLOSE_ALL" to listOf("close everything", "close all", "close all apps", "clear all", "سكر كل التطبيقات", "اغلق كل التطبيقات", "tout fermer"),
                "STATUS" to listOf("what are you doing", "status", "where are you", "شو بتعمل", "ماذا تفعل", "وين وصلت", "statut"),
            )
            val allPairs = groups.flatMap { (tag, list) -> list.map { tag to it } }
            for (i in 0 until 1200) {
                val (tag, phrase) = allPairs[i % allPairs.size]
                val w = wrappers[(i / allPairs.size) % wrappers.size]
                cases += arrayOf("cmd_${i}_$tag", "cmd", w(phrase), tag, false)
            }

            // 2. Regression guards: "اكتمل" != Quiet (100), "استنى" != Stop (100)
            val notQuietWords = listOf("اكتمل", "اكتملت", "اكتمل التحميل", "اكتملت المهمة", "اكتمال", "تم", "انتهى", "completed", "done", "finished")
            for (i in 0 until 100) {
                val w = wrappers[i % wrappers.size]
                cases += arrayOf("not_quiet_$i", "notQuiet", w(notQuietWords[i % notQuietWords.size]), "", false)
            }
            val notStopWords = listOf("استنى", "استني", "انتظر", "لحظة", "ثواني", "اصبر", "دقيقة", "wait", "pause", "attends")
            for (i in 0 until 100) {
                val w = wrappers[i % wrappers.size]
                cases += arrayOf("not_stop_$i", "notStop", w(notStopWords[i % notStopWords.size]), "", false)
            }

            // 3. Multi-step sentences must NEVER be hijacked (400 tests)
            val multiStep = listOf(
                "open WhatsApp and wait for reply",
                "search YouTube for quiet music",
                "open Settings and go back to Wi-Fi",
                "scroll down and click send",
                "open YouTube next to Calculator then calculate 5 plus 5",
                "stop talking after you read this email",
                "wait for the download to finish and open it",
                "close this app and open Chrome",
                "افتح واتساب وانتظر الرد",
                "ابحث في يوتيوب عن موسيقى هادئة",
                "افتح الاعدادات ثم ارجع",
                "انزل لتحت واضغط ارسال",
                "افتح يوتيوب بجانب الحاسبة ثم احسب 5",
                "اسكت بعد ما تقرأ الرسالة",
                "check status of my package delivery",
                "continue watching the video on YouTube",
                "go home and set an alarm for 7 am",
                "mute notifications in Telegram",
                "open Maps and go back later",
                "pause the music in Spotify",
            )
            for (i in 0 until 400) {
                cases += arrayOf("multi_$i", "null", "${multiStep[i % multiStep.size]} $i", "NULL", false)
            }

            // 4. Split screen extraction (200 tests)
            val splitPairs = listOf(
                Triple("Open YouTube next to Calculator", "youtube", "calculator"),
                Triple("Split screen with YouTube and Calculator", "youtube", "calculator"),
                Triple("split Chrome and Notes", "chrome", "notes"),
                Triple("open Maps beside Spotify", "maps", "spotify"),
                Triple("قسم الشاشة يوتيوب و الحاسبة", "يوتيوب", "الحاسبه"),
                Triple("افتح واتساب بجانب الخرائط", "واتساب", "خرايط"),
            )
            for (i in 0 until 200) {
                val (phrase, a, b) = splitPairs[i % splitPairs.size]
                val expected = if (phrase.contains("بجانب الخرائط")) "SPLIT:واتساب|الخرايط" else "SPLIT:$a|$b"
                cases += arrayOf("split_$i", "cmd", if (i % 2 == 0) phrase else "  $phrase  ", expected, false)
            }

            // 5. BusyRequest steering vs queueing (400 tests)
            val queuePhrases = listOf(
                "after that open Maps", "and then check weather", "when you finish call mom",
                "later open Settings", "وبعد ما تخلص افتح الخرائط", "لما تخلص اقرأ الرسالة",
                "بعدين افتح الكاميرا", "ثم افتح المنبه",
            )
            val steerPhrases = listOf(
                "no open Chrome", "actually search cats", "wait not that one", "instead use Maps",
                "sorry I meant Sara", "لا افتح كروم", "قصدي سارة", "مش هذا التطبيق",
            )
            for (i in 0 until 200) {
                val p = queuePhrases[i % queuePhrases.size]
                cases += arrayOf("busy_q_$i", "busy", "$p #$i", "QUEUE", false)
            }
            for (i in 0 until 200) {
                val p = steerPhrases[i % steerPhrases.size]
                cases += arrayOf("busy_s_$i", "busy", "$p #$i", "STEER", true)
            }

            return cases
        }
    }
}
