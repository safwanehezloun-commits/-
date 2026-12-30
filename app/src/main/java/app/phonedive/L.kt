package app.phonedive

import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Log lines go to logcat and to files/phonedive.log. Some phones (vivo) drop an app's logcat lines
 * after a while, so the tests read the file: adb shell run-as app.phonedive cat files/phonedive.log
 * All messages are automatically redacted via [CoreSafety.redactSensitiveNumbers].
 */
object L {
    private val io = Executors.newSingleThreadExecutor()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var file: File? = null

    fun init(dir: File) { file = File(dir, "phonedive.log") }

    fun i(tag: String, msg: String) {
        val safe = CoreSafety.redactSensitiveNumbers(msg)
        Log.i(tag, safe)
        write("I", safe)
    }

    fun d(tag: String, msg: String) {
        val safe = CoreSafety.redactSensitiveNumbers(msg)
        Log.d(tag, safe)
        write("D", safe)
    }

    fun w(tag: String, msg: String) {
        val safe = CoreSafety.redactSensitiveNumbers(msg)
        Log.w(tag, safe)
        write("W", safe)
    }

    private fun write(level: String, msg: String) {
        val f = file ?: return
        val line = "${time.format(Date())} $level PhoneDive : $msg\n"
        io.execute {
            runCatching {
                if (f.length() > 2_000_000) f.writeText("")
                f.appendText(line)
            }
        }
    }
}
