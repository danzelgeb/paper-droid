package dev.danzel.paperdroid.ui.detail

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Thread-safe wrapper; PdfRenderer allows only one open page at a time. */
class PdfDocument(file: File) : AutoCloseable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val lock = Mutex()
    private val cache = object : LruCache<Pair<Int, Int>, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: Pair<Int, Int>, value: Bitmap) = value.byteCount
    }
    val pageCount = renderer.pageCount
    /** Page sizes in PDF points. */
    val sizes: List<Size> = (0 until pageCount).map { i -> renderer.openPage(i).use { Size(it.width.toFloat(), it.height.toFloat()) } }

    suspend fun render(index: Int, widthPx: Int): Bitmap = withContext(Dispatchers.IO) {
        cache.get(index to widthPx)?.let { return@withContext it }
        lock.withLock {
            renderer.openPage(index).use { page ->
                val w = widthPx.coerceIn(100, 4000)
                val h = (w * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(index to widthPx, bmp)
                bmp
            }
        }
    }

    /** Search and text copy need PdfRenderer's text APIs (Android 15+). */
    val canSearch get() = Build.VERSION.SDK_INT >= 35

    /** Text layer of one page (Android 15+); empty for scans without text or older Android. */
    suspend fun pageText(index: Int): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) return@withContext ""
        lock.withLock { renderer.openPage(index).use { p -> p.textContents.joinToString("\n") { it.text } } }
    }

    /** Text search (Android 15+): list of (page, rects in PDF points). */
    suspend fun search(query: String): List<Pair<Int, List<RectF>>> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35 || query.isBlank()) return@withContext emptyList()
        lock.withLock {
            (0 until pageCount).flatMap { i ->
                renderer.openPage(i).use { p -> p.searchText(query).map { m -> i to m.bounds } }
            }
        }
    }

    override fun close() { runCatching { renderer.close() }; runCatching { pfd.close() } }
}

data class SearchHit(val page: Int, val rects: List<RectF>)

@Composable
fun PdfView(
    pdf: PdfDocument,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    hits: List<SearchHit> = emptyList(),
    currentHit: Int = -1,
    contentPadding: PaddingValues = PaddingValues(),
    onTap: () -> Unit = {},
    onLongPressPage: ((page: Int) -> Unit)? = null,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val longPress by rememberUpdatedState(onLongPressPage)

    LaunchedEffect(currentHit) { hits.getOrNull(currentHit)?.let { state.animateScrollToItem(it.page) } }

    BoxWithConstraints(
        modifier.fillMaxSize().background(Color(0xFF6B6B6B))
            .pointerInput(Unit) { detectTapGestures(
                    onDoubleTap = { scale = 1f; offsetX = 0f; offsetY = 0f },
                    onTap = { onTap() },
                    onLongPress = if (onLongPressPage == null) null else { pos ->
                        // undo the zoom layer (scaled around the centre), then find the list item under the finger
                        val y = (pos.y - offsetY - size.height / 2f) / scale + size.height / 2f + state.layoutInfo.viewportStartOffset
                        state.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.let { longPress?.invoke(it.index) }
                    },
                ) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val pan = event.calculatePan()
                        if (fingers >= 2) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offsetY += pan.y
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1f) {
                            // list scroll can't reach the top/bottom edges of the scaled layer; pan there instead
                            if ((pan.y > 0 && !state.canScrollBackward) || (pan.y < 0 && !state.canScrollForward)) offsetY += pan.y
                        }
                        val maxX = size.width * (scale - 1) / 2
                        val maxY = size.height * (scale - 1) / 2
                        offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                        offsetY = offsetY.coerceIn(-maxY, maxY)
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        // re-render sharper when zoomed (quantized to avoid constant re-renders)
        val renderWidth = (widthPx * (if (scale > 1.5f) 2f else 1f)).toInt()
        LazyColumn(
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
        ) {
            items(pdf.pageCount) { i ->
                val sz = pdf.sizes[i]
                Box(Modifier.fillMaxWidth().aspectRatio(sz.width / sz.height).background(Color.White)) {
                    val bmp by produceState<Bitmap?>(null, i, renderWidth) { value = runCatching { pdf.render(i, renderWidth) }.getOrNull() }
                    bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.pdf_page_n, i + 1), Modifier.fillMaxSize()) }
                    val pageHits = hits.withIndex().filter { it.value.page == i }
                    if (pageHits.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                        val f = size.width / sz.width
                        pageHits.forEach { (idx, h) ->
                            h.rects.forEach { r ->
                                drawRect(
                                    if (idx == currentHit) Color(0x99FF9800) else Color(0x66FFEB3B),
                                    topLeft = Offset(r.left * f, r.top * f), size = Size(r.width() * f, r.height() * f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun rememberPdf(file: File): PdfDocument? {
    var doc by remember(file.path, file.lastModified()) { mutableStateOf<PdfDocument?>(null) }
    LaunchedEffect(file.path, file.lastModified()) {
        doc = withContext(Dispatchers.IO) { runCatching { PdfDocument(file) }.getOrNull() }
    }
    DisposableEffect(doc) { val d = doc; onDispose { d?.close() } }
    return doc
}
