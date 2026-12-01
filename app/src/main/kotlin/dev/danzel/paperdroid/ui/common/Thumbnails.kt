package dev.danzel.paperdroid.ui.common

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.danzel.paperdroid.data.ServerSession
import okhttp3.Interceptor

/** Coil loader per server session: same auth headers + client cert, 200 MB disk budget (spec 01 §9). */
object Thumbnails {
    private val loaders = mutableMapOf<ServerSession, ImageLoader>()
    private var disk: DiskCache? = null

    @Synchronized
    fun loader(ctx: Context, session: ServerSession): ImageLoader = loaders.getOrPut(session) {
        val headers = session.client.authHeaders()
        val http = session.http.newBuilder().addInterceptor(Interceptor { chain ->
            val b = chain.request().newBuilder()
            headers.forEach { (k, v) -> b.header(k, v) }
            chain.proceed(b.build()).also { r ->
                r.body.contentLength().takeIf { it > 0 }?.let {
                    ctx.applicationContext.let { a -> (a as dev.danzel.paperdroid.PaperDroidApp).container.transferStats.onBytes(dev.danzel.paperdroid.network.TransferCategory.THUMBNAILS, it) }
                }
            }
        }).build()
        val d = disk ?: DiskCache.Builder().directory(ctx.cacheDir.resolve("thumbs")).maxSizeBytes(200L * 1024 * 1024).build().also { disk = it }
        ImageLoader.Builder(ctx)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.15).build() }
            .diskCache { d }
            .build()
    }
}
