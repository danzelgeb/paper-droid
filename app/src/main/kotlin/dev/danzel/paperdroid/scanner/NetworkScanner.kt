package dev.danzel.paperdroid.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.ParcelFileDescriptor
import dev.danzel.paperdroid.data.AppLog
import dev.danzel.paperdroid.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/** A discovered eSCL scanner; [https] preferred, [http] as fallback (spec 05 §5). */
data class DiscoveredScanner(
    val id: String,
    val name: String,
    val model: String?,
    val location: String?,
    val https: HttpUrl?,
    val http: HttpUrl?,
) {
    val endpoints get() = listOfNotNull(https, http)
}

class ScanError(message: String) : Exception(message)

/** Bonjour discovery, capabilities and scan jobs for AirScan/eSCL scanners. */
class NetworkScanner(context: Context, baseHttp: OkHttpClient) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val http = baseHttp.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
    private val resolveLock = Mutex()

    /** Scanners found via `_uscans._tcp` (TLS) and `_uscan._tcp`, merged by id and sorted by name. */
    fun discover(): Flow<List<DiscoveredScanner>> = callbackFlow {
        val found = mutableMapOf<String, DiscoveredScanner>()
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        for (type in listOf("_uscans._tcp", "_uscan._tcp")) {
            val l = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    launchResolve(info) { resolved ->
                        val s = toScanner(resolved, tls = type == "_uscans._tcp") ?: return@launchResolve
                        synchronized(found) {
                            val old = found[s.id]
                            found[s.id] = if (old == null) s else old.copy(https = old.https ?: s.https, http = old.http ?: s.http)
                            trySend(found.values.sortedBy { it.name.lowercase() })
                        }
                    }
                }
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { AppLog.w(TAG, "discovery $serviceType failed: $errorCode") }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
            listeners += l
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l)
        }
        trySend(emptyList())
        awaitClose { listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } } }
    }

    // Before Android 14 NsdManager resolves only one service at a time.
    private fun launchResolve(info: NsdServiceInfo, onResolved: (NsdServiceInfo) -> Unit) {
        Thread {
            kotlinx.coroutines.runBlocking {
                resolveLock.withLock {
                    val r = suspendCoroutine { cont ->
                        @Suppress("DEPRECATION")
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) = cont.resume(null)
                            override fun onServiceResolved(si: NsdServiceInfo) = cont.resume(si)
                        })
                    }
                    r?.let(onResolved)
                }
            }
        }.start()
    }

    private fun toScanner(info: NsdServiceInfo, tls: Boolean): DiscoveredScanner? {
        @Suppress("DEPRECATION") val host = info.host ?: return null
        val txt = info.attributes.mapValues { (_, v) -> v?.decodeToString() }
        val rs = txt["rs"]?.trim('/') ?: "eSCL"
        val hostText = host.hostAddress?.let { if (it.contains(':')) "[${it.substringBefore('%')}]" else it } ?: return null
        val base = "${if (tls) "https" else "http"}://$hostText:${info.port}/$rs/".toHttpUrl()
        return DiscoveredScanner(
            id = txt["UUID"] ?: txt["uuid"] ?: info.serviceName,
            name = info.serviceName,
            model = txt["ty"],
            location = txt["note"]?.takeIf { it.isNotBlank() },
            https = base.takeIf { tls },
            http = base.takeIf { !tls },
        )
    }

    private suspend fun get(url: HttpUrl) = http.newCall(Request.Builder().url(url).build()).await()

    /** Capabilities of the first reachable endpoint, or the fallback set (spec 05 §5). */
    suspend fun capabilities(s: DiscoveredScanner): Pair<HttpUrl, ScannerCaps> = withContext(Dispatchers.IO) {
        for (base in s.endpoints) {
            try {
                get(base.resolve("ScannerCapabilities")!!).use { r ->
                    if (r.isSuccessful) return@withContext base to runCatching { Escl.parseCapabilities(r.body.string()) }
                        .getOrElse { AppLog.w(TAG, "capabilities unreadable", it); ScannerCaps.FALLBACK }
                }
            } catch (e: IOException) {
                // self-signed TLS on scanners is common: fall back to the plain endpoint
                AppLog.w(TAG, "endpoint ${base.scheme} unreachable", e)
            }
        }
        val base = s.endpoints.firstOrNull() ?: throw ScanError("no endpoint")
        base to ScannerCaps.FALLBACK
    }

    /**
     * Runs one scan job: POST ScanJobs → poll NextDocument until 404; 503 retries up to 3× with 1 s pause.
     * The job is released on failure. Returns the received pages as files in [dir].
     */
    suspend fun scan(base: HttpUrl, settings: ScanSettings, version: String, dir: File, onPage: (Int) -> Unit): List<File> = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val body = Escl.settingsXml(settings, version).toRequestBody("text/xml".toMediaType())
        val job = http.newCall(Request.Builder().url(base.resolve("ScanJobs")!!).post(body).build()).await().use { r ->
            if (r.code != 201 && r.code != 200) throw ScanError("ScanJobs HTTP ${r.code}")
            val loc = r.header("Location") ?: throw ScanError("no job location")
            base.resolve(loc) ?: throw ScanError("bad job location")
        }
        val pages = mutableListOf<File>()
        try {
            withTimeout(300_000) {
                var busy = 0
                while (true) {
                    val next = job.newBuilder().addPathSegment("NextDocument").build()
                    val done = get(next).use { r ->
                        when (r.code) {
                            200 -> {
                                busy = 0
                                val ext = if (settings.mime == "application/pdf") "pdf" else "jpg"
                                val f = File(dir, "page-${pages.size + 1}.$ext")
                                r.body.byteStream().use { input -> f.outputStream().use { input.copyTo(it) } }
                                pages += f
                                onPage(pages.size)
                                false
                            }
                            404 -> true
                            503 -> {
                                if (++busy > 3) throw ScanError("scanner busy")
                                false
                            }
                            else -> throw ScanError("NextDocument HTTP ${r.code}")
                        }
                    }
                    if (done) break
                    if (busy > 0) delay(1_000)
                }
            }
        } catch (e: Exception) {
            runCatching { http.newCall(Request.Builder().url(job).delete().build()).await().close() }
            throw e
        }
        if (pages.isEmpty()) throw ScanError("no pages")
        pages
    }

    companion object {
        private const val TAG = "Scanner"

        /** Merges scanned pages (JPEG and/or PDF) into one PDF at [dpi]; a single PDF passes through. */
        fun mergeToPdf(pages: List<File>, dpi: Int, out: File): File {
            if (pages.size == 1 && pages[0].extension == "pdf") return pages[0].copyTo(out, overwrite = true)
            val doc = PdfDocument()
            var n = 0
            fun addBitmap(bmp: Bitmap) {
                // page size in points (1/72 in) from the scan resolution
                val w = (bmp.width * 72f / dpi).toInt().coerceAtLeast(1)
                val h = (bmp.height * 72f / dpi).toInt().coerceAtLeast(1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, ++n).create())
                page.canvas.drawBitmap(bmp, null, android.graphics.Rect(0, 0, w, h), null)
                doc.finishPage(page)
                bmp.recycle()
            }
            try {
                for (f in pages) {
                    if (f.extension == "pdf") {
                        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                            PdfRenderer(fd).use { r ->
                                for (i in 0 until r.pageCount) r.openPage(i).use { p ->
                                    val bmp = Bitmap.createBitmap(p.width * dpi / 72, p.height * dpi / 72, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(Color.WHITE)
                                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    addBitmap(bmp)
                                }
                            }
                        }
                    } else {
                        addBitmap(BitmapFactory.decodeFile(f.path) ?: throw ScanError("unreadable page"))
                    }
                }
                out.outputStream().use(doc::writeTo)
            } finally {
                doc.close()
            }
            return out
        }
    }
}
