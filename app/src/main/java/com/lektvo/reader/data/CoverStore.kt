package com.lektvo.reader.data

import android.content.ContentResolver
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.SourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 书籍封面 Cache-First 缓存与自定义封面存储：
 * 1. 优先命中内存 LRU 缓存（滑动零卡顿）；
 * 2. 其次读取私有目录 `files/books/{bookId}/cover.img`（离线秒开）；
 * 3. 网络书未落盘时按需通过 OkHttp 下载并原子落盘；老网络书缺 `coverUrl` 时自动回源补抓一次。
 */
class CoverStore(
    private val files: BookFiles,
    private val books: BookRepository,
    private val sources: SourceRepository,
    private val engine: BookSourceEngine,
    client: OkHttpClient = HttpFetcher.defaultClient(),
) {
    private val http: OkHttpClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // 约 8 MiB 内存缓存（按 KB 计）；封面已按 ≤480px 采样，单张约 1.4 MB，够铺满一屏书架
    private val memory = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // 模板按实际显示宽度分桶解码并计入字节预算：原图 576×840 每张近 2MB，
    // 书架格位只有 ~330px 宽，按需解码可把 7 张模板从 ~13.6MB 降到 ~6MB。
    private val templates = object : LruCache<Pair<Int, Int>, Bitmap>(8 * 1024) {
        override fun sizeOf(key: Pair<Int, Int>, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    internal fun artwork(resources: Resources, image: Int, targetWidthPx: Int): Bitmap {
        val bucket = (((targetWidthPx.coerceIn(144, 576) + 63) / 64) * 64).coerceAtMost(576)
        val key = image to bucket
        templates.get(key)?.let { return it }
        val bitmap = decodeTemplate(resources, image, bucket)
        templates.put(key, bitmap)
        return bitmap
    }

    // 纸纹背景也是全屏大图（1488×696 / 1648×1408），按显示尺寸解码并共享缓存，
    // 避免每次进入详情/继续阅读卡片都解出数 MB 的 ARGB_8888 位图。
    private val paperScenes = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    internal fun paperScene(resources: Resources, image: Int, boxWidth: Int, boxHeight: Int): Bitmap? {
        if (boxWidth <= 0 || boxHeight <= 0) return null
        val key = "$image:$boxWidth:$boxHeight"
        paperScenes.get(key)?.let { return it }
        val bitmap = decodePaperScene(resources, image, boxWidth, boxHeight) ?: return null
        paperScenes.put(key, bitmap)
        return bitmap
    }

    internal val lettering = object : LruCache<List<Any?>, android.graphics.drawable.Drawable>(8 * 1024) {
        override fun sizeOf(key: List<Any?>, value: android.graphics.drawable.Drawable) =
            if (value is android.graphics.drawable.BitmapDrawable) (value.bitmap.byteCount / 1024).coerceAtLeast(1)
            else 64 // 最多保留 128 条短书名的绘制记录
    }

    private val bookLocks = ConcurrentHashMap<String, Mutex>()
    private val failedUrls = ConcurrentHashMap.newKeySet<String>()
    private val backfilledIds = ConcurrentHashMap.newKeySet<String>()

    private val _revisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val revisions: StateFlow<Map<String, Long>> = _revisions.asStateFlow()

    /** 同步读取内存缓存，供 Compose 首次组合免闪烁展示。 */
    fun peekMemory(bookId: String): Bitmap? = memory.get(bookId)

    /** 检查磁盘是否已有封面（自定义封面或已缓存的网络封面）。 */
    fun hasLocalCover(bookId: String): Boolean {
        val file = files.coverFile(bookId)
        return file.isFile && file.length() > 0L
    }

    /**
     * Cache-First 加载封面：内存 -> 磁盘 -> 网络下载（含老网络书补抓）。
     * 任何失败均静默返回 null，由 UI 无缝回退到离线装帧。
     */
    suspend fun load(
        bookId: String,
        coverUrl: String?,
        sourceId: String? = null,
        sourceBookUrl: String? = null,
    ): Bitmap? {
        memory.get(bookId)?.let { return it }

        val mutex = bookLocks.computeIfAbsent(bookId) { Mutex() }
        return mutex.withLock {
            memory.get(bookId)?.let { return@withLock it }

            withContext(Dispatchers.IO) {
                // 1. 磁盘缓存
                val diskFile = files.coverFile(bookId)
                if (diskFile.isFile && diskFile.length() > 0L) {
                    decodeSampledFile(diskFile, MAX_COVER_PX)?.let { bmp ->
                        memory.put(bookId, bmp)
                        return@withContext bmp
                    }
                    // 文件损坏则清理掉，避免下次继续命中坏文件
                    diskFile.delete()
                }

                // 2. 确定封面 URL（老网络书未存 coverUrl 时回源补抓一次）
                var resolvedUrl = coverUrl?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                if (resolvedUrl == null && sourceId != null && sourceBookUrl != null && backfilledIds.add(bookId)) {
                    resolvedUrl = backfillRemoteCoverUrl(bookId, sourceId, sourceBookUrl)
                }

                if (resolvedUrl == null || resolvedUrl in failedUrls) return@withContext null

                // 3. 下载并原子落盘
                val bytes = downloadBytes(resolvedUrl, referer = sourceId)
                if (bytes == null || bytes.isEmpty()) {
                    failedUrls.add(resolvedUrl)
                    return@withContext null
                }

                val bitmap = decodeSampledBytes(bytes, MAX_COVER_PX)
                if (bitmap == null) {
                    failedUrls.add(resolvedUrl)
                    return@withContext null
                }

                writeAtomically(diskFile, bytes)
                memory.put(bookId, bitmap)
                bumpRevision(bookId)
                bitmap
            }
        }
    }

    /** 保存用户从相册挑选的自定义封面（缩放并压缩为 JPEG 存入书籍私有目录）。 */
    suspend fun saveCustomCover(bookId: String, uri: Uri, contentResolver: ContentResolver): Boolean {
        val mutex = bookLocks.computeIfAbsent(bookId) { Mutex() }
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val rawBytes = runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull() ?: return@withContext false

                val bitmap = decodeSampledBytes(rawBytes, MAX_CUSTOM_PX) ?: return@withContext false
                val encoded = ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    out.toByteArray()
                }
                val target = files.coverFile(bookId)
                if (!writeAtomically(target, encoded)) return@withContext false

                books.setCoverMode(bookId, "custom")
                memory.put(bookId, bitmap)
                bumpRevision(bookId)
                true
            }
        }
    }

    suspend fun selectCover(bookId: String, template: String?, automatic: Boolean = false) {
        bookLocks.computeIfAbsent(bookId) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                books.setCoverMode(bookId, if (automatic) null else "generated", template)
                if (automatic) {
                    files.coverFile(bookId).delete()
                    memory.remove(bookId)
                    backfilledIds.remove(bookId)
                }
                bumpRevision(bookId)
            }
        }
    }

    suspend fun clearCover(bookId: String) = selectCover(bookId, null)

    /** 系统内存紧张时释放位图缓存（下一次显示会从磁盘重新解码，成本约几毫秒）。 */
    fun trimMemory() {
        memory.evictAll()
        lettering.evictAll()
        templates.evictAll()
        paperScenes.evictAll()
    }

    fun evict(bookId: String) {
        memory.remove(bookId)
        backfilledIds.remove(bookId)
    }

    private suspend fun backfillRemoteCoverUrl(
        bookId: String,
        sourceId: String,
        sourceBookUrl: String,
    ): String? {
        return runCatching {
            val source = sources.bookSource(sourceId) ?: return null
            val info = engine.bookInfo(source, sourceBookUrl)
            val url = info.coverUrl?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (url != null) {
                books.updateCoverUrl(bookId, url)
            }
            url
        }.getOrNull()
    }

    private fun downloadBytes(url: String, referer: String?): ByteArray? {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                )
            if (!referer.isNullOrBlank() && (referer.startsWith("http://") || referer.startsWith("https://"))) {
                builder.header("Referer", referer)
            }
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                val len = body.contentLength()
                if (len > MAX_DOWNLOAD_BYTES) return null
                val bytes = body.bytes()
                if (bytes.size > MAX_DOWNLOAD_BYTES) return null
                bytes
            }
        }.getOrNull()
    }

    private fun writeAtomically(target: File, bytes: ByteArray): Boolean = runCatching {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    private fun bumpRevision(bookId: String) {
        _revisions.update { current ->
            current + (bookId to ((current[bookId] ?: 0L) + 1L))
        }
    }

    private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun decodeTemplate(resources: Resources, image: Int, targetWidth: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resources, image)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val srcWidth = info.size.width
                val srcHeight = info.size.height
                if (srcWidth > targetWidth && srcWidth > 0 && srcHeight > 0) {
                    val height = (srcHeight.toLong() * targetWidth / srcWidth).toInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetWidth, height)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(resources, image, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return BitmapFactory.decodeResource(resources, image)
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetWidth)
        }
        val decoded = BitmapFactory.decodeResource(resources, image, opts)
            ?: return BitmapFactory.decodeResource(resources, image)
        if (decoded.width <= targetWidth) return decoded
        val height = (decoded.height.toLong() * targetWidth / decoded.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, height, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun decodePaperScene(resources: Resources, image: Int, boxWidth: Int, boxHeight: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching {
                val source = ImageDecoder.createSource(resources, image)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val srcWidth = info.size.width
                    val srcHeight = info.size.height
                    if (srcWidth > 0 && srcHeight > 0) {
                        // 背景用 Crop 铺满，按覆盖尺寸等比缩小，避免整张原图常驻内存
                        val scale = maxOf(
                            boxWidth.toFloat() / srcWidth,
                            boxHeight.toFloat() / srcHeight,
                        ).coerceAtMost(1f)
                        if (scale < 0.99f) {
                            val width = (srcWidth * scale).roundToInt().coerceAtLeast(1)
                            val height = (srcHeight * scale).roundToInt().coerceAtLeast(1)
                            decoder.setTargetSize(width, height)
                        }
                    }
                }
            }.getOrNull()
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(resources, image, bounds)
            val srcWidth = bounds.outWidth
            val srcHeight = bounds.outHeight
            if (srcWidth <= 0 || srcHeight <= 0) return@runCatching null
            val scale = maxOf(
                boxWidth.toFloat() / srcWidth,
                boxHeight.toFloat() / srcHeight,
            ).coerceAtMost(1f)
            if (scale >= 0.99f) return@runCatching BitmapFactory.decodeResource(resources, image)
            val targetWidth = (srcWidth * scale).roundToInt().coerceAtLeast(1)
            val targetHeight = (srcHeight * scale).roundToInt().coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeSampleSize(srcWidth, srcHeight, maxOf(targetWidth, targetHeight))
            }
            val decoded = BitmapFactory.decodeResource(resources, image, opts) ?: return@runCatching null
            if (decoded.width <= targetWidth && decoded.height <= targetHeight) return@runCatching decoded
            val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
            if (scaled !== decoded) decoded.recycle()
            scaled
        }.getOrNull()
    }

    private fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample
    }

    private companion object {
        // 书架最大格位约 110dp（本机 ≈385px），384 已够清晰；比 480 少占约 36% 位图内存
        const val MAX_COVER_PX = 384
        const val MAX_CUSTOM_PX = 640
        const val MAX_DOWNLOAD_BYTES = 5 * 1024 * 1024 // 5 MiB
    }
}
