package dev.danzel.paperdroid.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Interceptor
import java.io.File
import java.time.Instant

/**
 * In-app log (spec 01 §8.7): logcat plus a ring buffer and a small rotating file, so logs can be
 * viewed and exported. Hosts and tokens are masked before anything is stored (spec 02 §7).
 */
object AppLog {
    enum class Level { DEBUG, INFO, WARN, ERROR }
    data class Entry(val at: Instant, val level: Level, val tag: String, val message: String)

    private const val MAX_ENTRIES = 2_000
    private const val MAX_FILE_BYTES = 1L * 1024 * 1024
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    @Volatile private var file: File? = null

    /** Enables persistence; earlier sessions' lines stay readable via [persisted]. */
    fun init(dir: File) {
        dir.mkdirs()
        file = File(dir, "app.log")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            e("Crash", "Uncaught exception in ${t.name}", e)
            prev?.uncaughtException(t, e)
        }
    }

    private val urlHost = Regex("""(https?|wss?)://[^/\s"']+""")
    private val tokenHeader = Regex("""(?i)(token|bearer|authorization|x-csrftoken|password|sessionid|csrftoken)([=:\s"]+)[^\s,;&"]+""")
    private val longHex = Regex("""\b[0-9a-fA-F]{32,}\b""")

    fun mask(s: String): String = s
        .replace(urlHost) { "${it.groupValues[1]}://***" }
        .replace(tokenHeader) { "${it.groupValues[1]}${it.groupValues[2]}***" }
        .replace(longHex, "***")

    fun d(tag: String, msg: String) = log(Level.DEBUG, tag, msg, null)
    fun i(tag: String, msg: String) = log(Level.INFO, tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = log(Level.WARN, tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log(Level.ERROR, tag, msg, t)

    fun log(level: Level, tag: String, msg: String, t: Throwable?) {
        val text = mask(if (t == null) msg else "$msg: ${t.javaClass.simpleName}: ${t.message}")
        when (level) {
            Level.DEBUG -> Log.d(tag, text); Level.INFO -> Log.i(tag, text)
            Level.WARN -> Log.w(tag, text); Level.ERROR -> Log.e(tag, text)
        }
        val entry = Entry(Instant.now(), level, tag, text)
        _entries.update { (it + entry).takeLast(MAX_ENTRIES) }
        file?.let { f ->
            runCatching {
                synchronized(this) {
                    if (f.length() > MAX_FILE_BYTES) f.renameTo(File(f.parentFile, "app.1.log"))
                    f.appendText(format(entry) + "\n")
                }
            }
        }
    }

    fun format(e: Entry) = "${e.at} ${e.level.name.first()} ${e.tag}: ${e.message}"

    /** Log text of this and the previous session(s) for export. */
    fun persisted(): String {
        val f = file ?: return _entries.value.joinToString("\n", transform = ::format)
        return listOf(File(f.parentFile, "app.1.log"), f).filter { it.exists() }.joinToString("") { it.readText() }
    }

    fun clear() {
        _entries.value = emptyList()
        file?.let { f -> f.delete(); File(f.parentFile, "app.1.log").delete() }
    }

    /** Request log: method, masked URL path, status and duration (no headers or bodies). */
    val httpInterceptor = Interceptor { chain ->
        val r = chain.request()
        val start = System.nanoTime()
        try {
            chain.proceed(r).also { resp ->
                d("HTTP", "${r.method} ${r.url.encodedPath} → ${resp.code} (${(System.nanoTime() - start) / 1_000_000} ms)")
            }
        } catch (e: java.io.IOException) {
            w("HTTP", "${r.method} ${r.url.encodedPath} failed", e)
            throw e
        }
    }
}
