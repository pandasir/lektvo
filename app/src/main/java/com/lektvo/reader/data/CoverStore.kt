package com.lektvo.reader.data

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** 封面 / 模板 / 纸纹三类位图共用的缓存预算（KB），见 [bitmapBudgetKb] */
    bitmapBudgetKb: Int = DEFAULT_BITMAP_BUDGET_KB,
) {
    private val http: OkHttpClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private sealed interface BitmapKey
    private data class CoverKey(val bookId: String) : BitmapKey
    private data class TemplateKey(val image: Int, val width: Int) : BitmapKey
    private data class SceneKey(val image: Int, val width: Int, val height: Int) : BitmapKey

    /**
     * 封面、装帧模板、纸纹背景共用一个按字节计的 LRU（以前是三个各 8MB 的独立缓存，
     * 最坏能叠到 24MB）。位图都尽量解成 [Bitmap.Config.HARDWARE]：像素只在显存里存一份，
     * 不再「Java/native 堆一份 + 渲染线程纹理一份」。
     */
    private val bitmaps = object : LruCache<BitmapKey, Bitmap>(bitmapBudgetKb) {
        override fun sizeOf(key: BitmapKey, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private fun templateBucket(targetWidthPx: Int): Int =
        (((targetWidthPx.coerceIn(144, 576) + 63) / 64) * 64).coerceAtMost(576)

    private fun sceneBucket(px: Int): Int =
        (((px + 63) / 64) * 64).coerceAtLeast(64)

    /** 同步探测模板底图缓存：命中时免闪烁渲染，未命中时由调用方切到后台线程解码。 */
    internal fun peekArtwork(image: Int, targetWidthPx: Int): Bitmap? =
        bitmaps.get(TemplateKey(image, templateBucket(targetWidthPx)))

    // 模板按实际显示宽度分桶解码：原图 576×840 每张近 2MB，书架格位只有 ~330px 宽。
    internal fun artwork(resources: Resources, image: Int, targetWidthPx: Int): Bitmap {
        val bucket = templateBucket(targetWidthPx)
        val key = TemplateKey(image, bucket)
        bitmaps.get(key)?.let { return it }
        val bitmap = decodeTemplate(resources, image, bucket)
        bitmaps.put(key, bitmap)
        return bitmap
    }

    // 纸纹背景也是全屏大图（1488×696 / 1648×1408），按 64px 分桶解码并共享缓存，避免微小高度差重复驻留多张大图。
    internal fun paperScene(resources: Resources, image: Int, boxWidth: Int, boxHeight: Int): Bitmap? {
        if (boxWidth <= 0 || boxHeight <= 0) return null
        val wBucket = sceneBucket(boxWidth)
        val hBucket = sceneBucket(boxHeight)
        val key = SceneKey(image, wBucket, hBucket)
        bitmaps.get(key)?.let { return it }
        val bitmap = decodePaperScene(resources, image, wBucket, hBucket) ?: return null
        bitmaps.put(key, bitmap)
        return bitmap
    }

    /**
     * 获取封面或装帧模板的主色（带内存缓存，避免 HorizontalPager 翻页时反复对 HARDWARE 位图做 GPU 读回拷贝）。
     */
    internal fun coverColor(
        resources: Resources,
        bookId: String?,
        bitmap: Bitmap?,
        templateImage: Int,
        targetWidthPx: Int,
    ): Int {
        if (bitmap != null && bookId != null) {
            val key = CoverKey(bookId)
            sampledColors[key]?.let { return it }
            return sampleColor(bitmap).also { cacheColor(key, it) }
        }
        if (bitmap != null) {
            return sampleColor(bitmap)
        }
        val key = TemplateKey(templateImage, templateBucket(targetWidthPx))
        sampledColors[key]?.let { return it }
        val tpl = artwork(resources, templateImage, targetWidthPx)
        return sampledColors[key] ?: sampleColor(tpl).also { cacheColor(key, it) }
    }

    /**
     * 取封面主色。HARDWARE 位图不能直接读像素，先拷一份软件位图再缩到 4×4 取样，
     * 临时拷贝用完即回收。
     */
    internal fun sampleColor(bitmap: Bitmap): Int {
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return 0
        } else {
            bitmap
        }
        val small = Bitmap.createScaledBitmap(readable, 4, 4, true)
        val color = small.getPixel(1, 1)
        if (small !== readable && small !== bitmap) small.recycle()
        if (readable !== bitmap) readable.recycle()
        return color
    }

    internal val lettering = object : LruCache<List<Any?>, android.graphics.drawable.Drawable>(8 * 1024) {
        override fun sizeOf(key: List<Any?>, value: android.graphics.drawable.Drawable) =
            if (value is android.graphics.drawable.BitmapDrawable) (value.bitmap.byteCount / 1024).coerceAtLeast(1)
            else 64 // 最多保留 128 条短书名的绘制记录
    }

    private val bookLocks = ConcurrentHashMap<String, Mutex>()
    private val sampledColors = ConcurrentHashMap<BitmapKey, Int>()
    /** 记录已确认磁盘无封面且无远端来源的书籍 ID，避免本地 TXT 书架滚动时反复抢锁与 IO stat。 */
    private val noCoverIds = ConcurrentHashMap.newKeySet<String>()
    /** 记录失败 URL 的时间戳：带 TTL 避免网络抖动后永久黑名单，同时限制上限防止内存无限增长。 */
    private val failedUrls = ConcurrentHashMap<String, Long>()
    private val backfilledIds = ConcurrentHashMap.newKeySet<String>()

    private fun cacheColor(key: BitmapKey, color: Int) {
        if (sampledColors.size >= MAX_CACHED_COLORS) {
            sampledColors.clear()
        }
        sampledColors[key] = color
    }

    private val _revisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val revisions: StateFlow<Map<String, Long>> = _revisions.asStateFlow()

    /** 按单本书订阅封面版本号，避免一本书下完封面触发全书架所有封面重组。 */
    fun revisionFlow(bookId: String): Flow<Long> =
        _revisions.map { it[bookId] ?: 0L }.distinctUntilChanged()

    /** 同步读取内存缓存，供 Compose 首次组合免闪烁展示。 */
    fun peekMemory(bookId: String): Bitmap? = bitmaps.get(CoverKey(bookId))

    /** 同步读取已缓存的代表色（绝不触发网络回填或磁盘解码）。 */
    fun peekCachedColor(bookId: String): Int? = sampledColors[CoverKey(bookId)]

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
        bitmaps.get(CoverKey(bookId))?.let { return it }
        val normalizedCoverUrl = coverUrl?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val canBackfill = normalizedCoverUrl == null && sourceId != null && sourceBookUrl != null && bookId !in backfilledIds
        if (normalizedCoverUrl == null && !canBackfill && bookId in noCoverIds) {
            return null
        }

        val mutex = bookLocks.computeIfAbsent(bookId) { Mutex() }
        return mutex.withLock {
            bitmaps.get(CoverKey(bookId))?.let { return@withLock it }

            withContext(Dispatchers.IO) {
                // 1. 磁盘缓存
                val diskFile = files.coverFile(bookId)
                if (diskFile.isFile && diskFile.length() > 0L) {
                    decodeSampledFile(diskFile, MAX_COVER_PX)?.let { bmp ->
                        noCoverIds.remove(bookId)
                        bitmaps.put(CoverKey(bookId), bmp)
                        return@withContext bmp
                    }
                    // 文件损坏则清理掉，避免下次继续命中坏文件
                    diskFile.delete()
                }

                // 2. 确定封面 URL（老网络书未存 coverUrl 时回源补抓一次）
                var resolvedUrl = normalizedCoverUrl
                if (resolvedUrl == null && sourceId != null && sourceBookUrl != null && backfilledIds.add(bookId)) {
                    resolvedUrl = backfillRemoteCoverUrl(bookId, sourceId, sourceBookUrl)
                }

                if (resolvedUrl == null) {
                    if (noCoverIds.size >= MAX_NO_COVER_IDS) noCoverIds.clear()
                    noCoverIds.add(bookId)
                    return@withContext null
                }
                if (isRecentlyFailed(resolvedUrl)) return@withContext null

                // 3. 下载并原子落盘
                val bytes = downloadBytes(resolvedUrl, referer = sourceId)
                if (bytes == null || bytes.isEmpty()) {
                    markFailed(resolvedUrl)
                    return@withContext null
                }

                val bitmap = decodeSampledBytes(bytes, MAX_COVER_PX)
                if (bitmap == null) {
                    markFailed(resolvedUrl)
                    return@withContext null
                }

                writeAtomically(diskFile, bytes)
                noCoverIds.remove(bookId)
                sampledColors.remove(CoverKey(bookId))
                bitmaps.put(CoverKey(bookId), bitmap)
                bumpRevision(bookId)
                bitmap
            }
        }
    }

    /** 保存用户从相册挑选的自定义封面（两遍流式采样解码，避免原图 readBytes 大数组峰值）。 */
    suspend fun saveCustomCover(bookId: String, uri: Uri, contentResolver: ContentResolver): Boolean {
        val mutex = bookLocks.computeIfAbsent(bookId) { Mutex() }
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val boundsRead = runCatching {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                        true
                    }
                }.getOrNull() ?: return@withContext false
                if (!boundsRead || bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext false

                val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_CUSTOM_PX)
                // 要 JPEG 压缩，这里必须是软件位图；顺手提取主色后再转 HARDWARE 放进缓存
                val bitmap = runCatching {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, sampledOptions(sample, hardware = false))
                    }
                }.getOrNull() ?: return@withContext false

                val encoded = ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    out.toByteArray()
                }
                val target = files.coverFile(bookId)
                if (!writeAtomically(target, encoded)) {
                    bitmap.recycle()
                    return@withContext false
                }

                val key = CoverKey(bookId)
                noCoverIds.remove(bookId)
                cacheColor(key, sampleColor(bitmap))
                books.setCoverMode(bookId, "custom")
                bitmaps.put(key, bitmap.toHardware())
                bumpRevision(bookId)
                true
            }
        }
    }

    suspend fun selectCover(bookId: String, template: String?, automatic: Boolean = false) {
        bookLocks.computeIfAbsent(bookId) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                books.setCoverMode(bookId, if (automatic) null else "generated", template)
                noCoverIds.remove(bookId)
                sampledColors.remove(CoverKey(bookId))
                if (automatic) {
                    files.coverFile(bookId).delete()
                    bitmaps.remove(CoverKey(bookId))
                    backfilledIds.remove(bookId)
                }
                bumpRevision(bookId)
            }
        }
    }

    suspend fun clearCover(bookId: String) = selectCover(bookId, null)

    /** 系统内存紧张时释放位图缓存（下一次显示会从磁盘重新解码，成本约几毫秒）。 */
    fun trimMemory() {
        bitmaps.evictAll()
        lettering.evictAll()
        sampledColors.clear()
    }

    fun evict(bookId: String) {
        val key = CoverKey(bookId)
        bitmaps.remove(key)
        sampledColors.remove(key)
        noCoverIds.remove(bookId)
        backfilledIds.remove(bookId)
        bookLocks.remove(bookId)
        _revisions.update { it - bookId }
    }

    private fun isRecentlyFailed(url: String, now: Long = System.currentTimeMillis()): Boolean {
        val failedAt = failedUrls[url] ?: return false
        if (now - failedAt < FAILED_URL_TTL_MS) return true
        failedUrls.remove(url, failedAt)
        return false
    }

    private fun markFailed(url: String, now: Long = System.currentTimeMillis()) {
        if (failedUrls.size >= MAX_FAILED_URLS) {
            failedUrls.entries.removeIf { now - it.value >= FAILED_URL_TTL_MS }
            if (failedUrls.size >= MAX_FAILED_URLS) {
                failedUrls.clear()
            }
        }
        failedUrls[url] = now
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
                readBoundedBytes(body.byteStream(), MAX_DOWNLOAD_BYTES)
            }
        }.getOrNull()
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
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
        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        return BitmapFactory.decodeFile(file.absolutePath, sampledOptions(sample, hardware = true))
            ?: BitmapFactory.decodeFile(file.absolutePath, sampledOptions(sample, hardware = false))?.toHardware()
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDim: Int, hardware: Boolean = true): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        if (hardware) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampledOptions(sample, hardware = true))
                ?.let { return it }
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampledOptions(sample, hardware = false))
        return if (hardware) decoded?.toHardware() else decoded
    }

    private fun sampledOptions(sample: Int, hardware: Boolean) = BitmapFactory.Options().apply {
        inSampleSize = sample
        if (hardware) inPreferredConfig = Bitmap.Config.HARDWARE
    }

    /** 转成只存在显存里的 HARDWARE 位图；不支持时原样返回软件位图。 */
    private fun Bitmap.toHardware(): Bitmap {
        if (config == Bitmap.Config.HARDWARE) return this
        val hardware = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return this
        recycle()
        return hardware
    }

    private fun decodeTemplate(resources: Resources, image: Int, targetWidth: Int): Bitmap =
        decodeTemplateRaw(resources, image, targetWidth).toHardware()

    private fun decodeTemplateRaw(resources: Resources, image: Int, targetWidth: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resources, image)
            // 默认分配器通常直接给 HARDWARE 位图，免去再拷一次
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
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

    private fun decodePaperScene(resources: Resources, image: Int, boxWidth: Int, boxHeight: Int): Bitmap? =
        decodePaperSceneRaw(resources, image, boxWidth, boxHeight)?.toHardware()

    private fun decodePaperSceneRaw(resources: Resources, image: Int, boxWidth: Int, boxHeight: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching {
                val source = ImageDecoder.createSource(resources, image)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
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

    companion object {
        // 书架最大格位约 110dp（本机 ≈385px），384 已够清晰；比 480 少占约 36% 位图内存
        private const val MAX_COVER_PX = 384
        private const val MAX_CUSTOM_PX = 640
        private const val MAX_DOWNLOAD_BYTES = 5 * 1024 * 1024 // 5 MiB
        private const val DEFAULT_BITMAP_BUDGET_KB = 12 * 1024
        private const val FAILED_URL_TTL_MS = 5 * 60 * 1000L
        private const val MAX_FAILED_URLS = 256
        private const val MAX_CACHED_COLORS = 512
        private const val MAX_NO_COVER_IDS = 2048

        /**
         * 位图缓存总预算：取应用内存等级的 1/12，限制在 8–16MB（低内存设备最多 8MB）。
         * 一屏书架约 15 张封面 + 7 张模板 + 1 张纸纹，在 12MB 左右。
         */
        fun bitmapBudgetKb(context: Context): Int {
            val manager = context.getSystemService(ActivityManager::class.java)
                ?: return DEFAULT_BITMAP_BUDGET_KB
            val ceiling = if (manager.isLowRamDevice) 8 * 1024 else 16 * 1024
            return (manager.memoryClass * 1024 / 12).coerceIn(8 * 1024, ceiling)
        }
    }
}
