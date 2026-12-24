@file:OptIn(ExperimentalCoilApi::class)

package com.metrolist.desktop.utils

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.intercept.Interceptor
import coil3.map.Mapper
import coil3.memory.MemoryCache
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.metrolist.desktop.storage.DownloadManager
import com.metrolist.shared.network.ArtworkResponseSizeLimitInterceptor
import com.metrolist.shared.network.PublicArtworkDns
import com.metrolist.shared.network.sharedOkHttpClient
import com.metrolist.shared.storage.MemoryImageCache
import com.metrolist.shared.utils.ArtworkSizingInterceptor
import com.metrolist.shared.utils.PortableMode
import com.metrolist.shared.utils.XdgUtils
import com.metrolist.shared.utils.evictArtworkCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.management.ManagementFactory
import java.net.URI

private const val MEMORY_CACHE_BYTES = 16L * 1024 * 1024
private const val ENCODED_COVERS_BYTES = 48L * 1024 * 1024
private const val MAX_CONCURRENT_IMAGE_DECODES = 2
private const val MAX_CONCURRENT_IMAGE_FETCHES = 4

private val storedCoverName = Regex("([A-Za-z0-9_-]{11})-thumb\\.(?:jpg|png|webp|avif)")

/**
 * The history and the saved queue remember the cover file of a downloaded song. When the download is deleted the file is
 * gone, so the cover comes from the network. Paths saved as file:/C:/... are rewritten, the loader loses their drive letter.
 */
internal fun storedCoverOrNetworkCopy(data: String): String {
    if (!data.startsWith("file:")) return data
    val file = runCatching { File(URI(data)) }.getOrNull() ?: return data
    val songId = storedCoverName.matchEntire(file.name)?.groupValues?.get(1) ?: return data
    return if (file.isFile) file.toPath().toUri().toString() else "https://i.ytimg.com/vi/$songId/hqdefault.jpg"
}

private val VideoCover = Regex("(ytimg\\.com/vi/[^/?#]+/)(hq|sd)default\\.jpg.*")

/** These two sizes of a video cover have black bars drawn into the picture, the smaller one does not. */
internal fun barFreeCover(url: String): String = VideoCover.replace(url, "$1mqdefault.jpg")

/** Without a network the cover of a downloaded song comes from the file saved with the song, in every list. */
private object DownloadedCoverInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val result = chain.proceed()
        if (result is SuccessResult) return result
        val url = (chain.request.data as? String)?.takeIf { it.startsWith("http") } ?: return result
        val file = withContext(Dispatchers.IO) { DownloadManager.savedCover(url) } ?: return result
        val fallback =
            chain
                .withRequest(
                    chain.request
                        .newBuilder()
                        .data(file)
                        .memoryCacheKey(null as String?)
                        .diskCacheKey(null)
                        .build(),
                ).proceed()
        return if (fallback is SuccessResult) fallback.copy(request = chain.request) else result
    }
}

/** Earlier versions kept every picture they showed. Nothing reads those folders any more. */
internal fun deleteSavedPictures() {
    val cache = XdgUtils.getXdgCacheHome()
    listOf(File(cache, "metrolist/image_cache"), File(cache, "animated_artwork_cache")).forEach { it.deleteRecursively() }
    // Moving covers are played from a temporary file, which stays behind when the program is killed.
    val startedAt = ManagementFactory.getRuntimeMXBean().startTime
    File(System.getProperty("java.io.tmpdir"))
        .listFiles { file -> file.name.startsWith("metrolist-loop-") && file.lastModified() < startedAt }
        ?.forEach { it.delete() }
}

object DesktopImageLoader {
    private var imageLoader: ImageLoader? = null

    @Synchronized
    fun create(context: PlatformContext): ImageLoader {
        imageLoader?.let { return it }
        return build(context).also { imageLoader = it }
    }

    private fun build(context: PlatformContext): ImageLoader {
        lateinit var loader: ImageLoader
        loader =
            ImageLoader
                .Builder(context)
                .components {
                    // Custom covers keep absolute paths; follow a moved portable directory.
                    add(Mapper<String, String> { data, _ -> PortableMode.rebase(data).takeIf { it != data } })
                    add(Mapper<String, String> { data, _ -> storedCoverOrNetworkCopy(data).takeIf { it != data } })
                    add(Mapper<String, String> { data, _ -> barFreeCover(data).takeIf { it != data } })
                    add(DownloadedCoverInterceptor)
                    add(ArtworkSizingInterceptor { loader })
                    add(
                        OkHttpNetworkFetcherFactory(
                            concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                            callFactory = {
                                sharedOkHttpClient
                                    .newBuilder()
                                    .dns(PublicArtworkDns)
                                    .addNetworkInterceptor(ArtworkResponseSizeLimitInterceptor)
                                    .build()
                            },
                        ),
                    )
                }.memoryCache {
                    MemoryCache
                        .Builder()
                        .maxSizeBytes(MEMORY_CACHE_BYTES)
                        .build()
                }.diskCache {
                    MemoryImageCache(ENCODED_COVERS_BYTES)
                }.memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                // Bound JVM Skia decoding so opening dense artwork grids cannot spike GC pauses and starve audio.
                .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_IMAGE_DECODES))
                .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_IMAGE_FETCHES))
                .build()
        return loader
    }

    @Synchronized
    fun evictArtwork(url: String?) {
        imageLoader?.evictArtworkCache(url)
    }

    @Synchronized
    fun release() {
        imageLoader?.shutdown()
        imageLoader?.diskCache?.shutdown()
        imageLoader = null
    }
}
