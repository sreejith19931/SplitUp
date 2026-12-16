package com.finance.splitup.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own log buffer: the last 300 lines stay in memory so a bug report
 * can carry them. Every call still reaches logcat. A crash that closes the app
 * writes the same lines plus the stack trace to a file, so the next launch can
 * offer the crash.
 *
 * This buffer is never sent anywhere by the app. The bug report screen reads it,
 * removes private data, and the user decides where it goes.
 */
object AppLog {

    /** How many lines a bug report carries. */
    const val MAX_LINES = 300

    /** File written when the process dies from an uncaught exception. */
    const val CRASH_FILE = "last_crash.txt"

    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var crashHandlerInstalled = false

    fun d(tag: String?, msg: String?): Int = write("D", tag, msg, null)

    fun i(tag: String?, msg: String?): Int = write("I", tag, msg, null)

    fun w(tag: String?, msg: String?): Int = write("W", tag, msg, null)

    fun w(tag: String?, msg: String?, tr: Throwable?): Int = write("W", tag, msg, tr)

    fun e(tag: String?, msg: String?): Int = write("E", tag, msg, null)

    fun e(tag: String?, msg: String?, tr: Throwable?): Int = write("E", tag, msg, tr)

    /** The newest [max] lines, oldest first. */
    fun tail(max: Int = MAX_LINES): List<String> = synchronized(lines) {
        lines.toList().takeLast(max.coerceAtLeast(0))
    }

    fun tailText(max: Int = MAX_LINES): String = tail(max).joinToString("\n")

    fun clear() {
        synchronized(lines) { lines.clear() }
    }

    /** Write the last log lines and the stack trace, then let the app die. */
    fun installCrashHandler(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val report = buildString {
                    appendLine("SplitUp crash at ${Date()}")
                    appendLine("${thread.name}: ${throwable.javaClass.name}: ${throwable.message}")
                    throwable.stackTrace.forEach { appendLine("    at $it") }
                    appendLine("--- last $MAX_LINES log lines ---")
                    tail(MAX_LINES).forEach { appendLine(it) }
                }
                File(appContext.filesDir, CRASH_FILE).writeText(report)
            } catch (_: Throwable) {
                // A crash handler that throws would hide the real crash.
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** The crash file from the last fatal exception, or null when there is none. */
    fun readCrashFile(context: Context): String? = try {
        val file = File(context.filesDir, CRASH_FILE)
        if (file.isFile && file.length() > 0) file.readText() else null
    } catch (_: Throwable) {
        null
    }

    /**
     * Removes the stored crash report after it was shown or shared, so a later
     * bug report carries current logs instead of the same old crash forever.
     */
    fun clearCrashFile(context: Context): Boolean = try {
        clearCrashFileIn(context.filesDir)
    } catch (_: Throwable) {
        false
    }

    /** Testable core of [clearCrashFile]. */
    fun clearCrashFileIn(dir: File): Boolean = try {
        val file = File(dir, CRASH_FILE)
        !file.exists() || file.delete()
    } catch (_: Throwable) {
        false
    }

    private fun write(level: String, tag: String?, msg: String?, tr: Throwable?): Int {
        val line = buildString {
            synchronized(lines) { append(timeFormat.format(Date())) }
            append(' ')
            append(level)
            append('/')
            append(tag ?: "-")
            append(": ")
            append(msg ?: "null")
            if (tr != null) {
                append(" | ")
                append(tr.javaClass.name)
                append(": ")
                append(tr.message)
            }
        }
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        val safeTag = tag ?: "-"
        return when (level) {
            "D" -> Log.d(safeTag, msg ?: "null", tr)
            "I" -> Log.i(safeTag, msg ?: "null", tr)
            "W" -> Log.w(safeTag, msg ?: "null", tr)
            else -> Log.e(safeTag, msg ?: "null", tr)
        }
    }
}
