package com.lektvo.reader.data.keepsake

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import com.lektvo.reader.domain.keepsake.KeepsakeCardModel
import com.lektvo.reader.ui.common.EditionMotif
import com.lektvo.reader.ui.common.EditionStyle
import com.lektvo.reader.ui.common.firstDisplayableGrapheme
import com.lektvo.reader.ui.common.resolveEditionStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.sin

sealed interface KeepsakeExportResult {
    data class Success(val location: String, val byteCount: Long) : KeepsakeExportResult
    data object Cancelled : KeepsakeExportResult
    data class OutOfSpace(val message: String) : KeepsakeExportResult
    data class Failure(val message: String) : KeepsakeExportResult
}

interface KeepsakeExportSink {
    interface DraftHandle {
        fun openOutputStream(): OutputStream
        fun publish(): String
        fun abort()
    }

    fun createDraft(displayName: String): DraftHandle
}

class AndroidMediaStoreKeepsakeSink(private val context: Context) : KeepsakeExportSink {
    override fun createDraft(displayName: String): KeepsakeExportSink.DraftHandle {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStoreDraft(context, displayName)
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
                "Lektvo",
            )
            FileKeepsakeSink(dir).createDraft(displayName)
        }
    }

    private class MediaStoreDraft(
        private val context: Context,
        displayName: String,
    ) : KeepsakeExportSink.DraftHandle {
        private val resolver = context.contentResolver
        private val uri: Uri = run {
            val safeName = KeepsakeImageExporter.sanitizeDisplayName(displayName)
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$safeName.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lektvo")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法创建图片导出记录")
        }

        override fun openOutputStream(): OutputStream =
            resolver.openOutputStream(uri) ?: throw IOException("无法打开图片输出流")

        override fun publish(): String {
            val ready = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, ready, null, null)
            return uri.toString()
        }

        override fun abort() {
            runCatching { resolver.delete(uri, null, null) }
        }
    }
}

/** 文件系统原子导出槽：先写 .tmp，完整落盘后 rename 发布；失败或取消立刻删除 .tmp，不留残缺图。 */
class FileKeepsakeSink(
    private val directory: File,
    private val streamDecorator: (OutputStream) -> OutputStream = { it },
) : KeepsakeExportSink {
    override fun createDraft(displayName: String): KeepsakeExportSink.DraftHandle {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("无法创建导出目录：${directory.absolutePath}")
        }
        val safeName = KeepsakeImageExporter.sanitizeDisplayName(displayName)
        val finalFile = File(directory, "$safeName.png")
        val tmpFile = File(directory, ".$safeName.${System.nanoTime()}.tmp")
        return object : KeepsakeExportSink.DraftHandle {
            override fun openOutputStream(): OutputStream = streamDecorator(FileOutputStream(tmpFile))

            override fun publish(): String {
                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    abort()
                    throw IOException("无法发布导出图片")
                }
                return finalFile.absolutePath
            }

            override fun abort() {
                runCatching { if (tmpFile.exists()) tmpFile.delete() }
            }
        }
    }
}

class KeepsakeImageExporter(
    private val context: Context,
    private val defaultSink: KeepsakeExportSink = AndroidMediaStoreKeepsakeSink(context),
) {
    suspend fun export(
        model: KeepsakeCardModel,
        displayName: String = defaultFileName(model),
        sink: KeepsakeExportSink = defaultSink,
        beforeWrite: (suspend () -> Unit)? = null,
    ): KeepsakeExportResult = withContext(Dispatchers.IO) {
        var draft: KeepsakeExportSink.DraftHandle? = null
        var bitmap: Bitmap? = null
        try {
            coroutineContext.ensureActive()
            bitmap = renderBitmap(model)
            val pngBytes = ByteArrayOutputStream().use { buffer ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer)) {
                    throw IOException("PNG 编码失败")
                }
                buffer.toByteArray()
            }
            coroutineContext.ensureActive()
            draft = sink.createDraft(displayName)
            beforeWrite?.invoke()
            coroutineContext.ensureActive()
            draft.openOutputStream().use { out ->
                out.write(pngBytes)
                out.flush()
            }
            coroutineContext.ensureActive()
            val location = draft.publish()
            KeepsakeExportResult.Success(location = location, byteCount = pngBytes.size.toLong())
        } catch (cancelled: CancellationException) {
            draft?.abort()
            throw cancelled
        } catch (io: IOException) {
            draft?.abort()
            if (isOutOfSpace(io)) {
                KeepsakeExportResult.OutOfSpace("设备存储空间不足，已取消写入且未保留残缺图片。")
            } else {
                KeepsakeExportResult.Failure(io.message ?: "导出图片失败")
            }
        } catch (t: Throwable) {
            draft?.abort()
            KeepsakeExportResult.Failure(t.message ?: "导出图片失败")
        } finally {
            bitmap?.recycle()
        }
    }

    /**
     * 将书笺模型绘制为 Edition + Mono 装帧海报 PNG（与 KeepsakePaperCard 预览共用配色、图形、可见字段和感想截断规则）。
     * 隐藏感想时不绘制感想区域，图片内不含任何操作按钮、眉批正文或留意猜想。
     */
    fun renderBitmap(model: KeepsakeCardModel, widthPx: Int = 1080): Bitmap {
        val style = resolveEditionStyle(model.bookTitle, model.coverTemplate)
        val bgArgb = style.background.toArgb()
        val inkArgb = style.ink.toArgb()
        val accentArgb = style.accent.toArgb()

        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val sansRegular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val serif = com.lektvo.reader.ui.common.theme.AppFonts.serif(context)

        val outerMargin = 60f
        val cardLeft = outerMargin
        val cardRight = widthPx - outerMargin
        val cardWidth = cardRight - cardLeft
        val innerPad = 60f
        val contentWidth = (cardWidth - innerPad * 2).toInt()

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            color = inkArgb
            textSize = 74f
        }
        val titleLayout = StaticLayout.Builder.obtain(
            model.bookTitle, 0, model.bookTitle.length, titlePaint, contentWidth,
        ).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(14f, 1f).build()

        val reflectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = serif
            color = Color.parseColor("#121214")
            textSize = 42f
        }

        val metrics = model.metricFields
        val metricRows = (metrics.size + 2) / 3
        val bannerTopChromeHeight = 52 + 54 + 28 + titleLayout.height + 24 + 44
        val motifZoneHeight = 360
        val bannerHeight = bannerTopChromeHeight + motifZoneHeight

        val metricsSectionHeight = if (metricRows > 0) metricRows * 124 + 44 else 0
        val footerDateHeight = 96
        val baseNonReflectionHeight =
            (outerMargin * 2).toInt() + bannerHeight + 54 + metricsSectionHeight + footerDateHeight + 48

        val visibleNote = model.displayReflection?.takeIf { it.isNotBlank() }
        val maxReflectionHeight = (MAX_BITMAP_HEIGHT - baseNonReflectionHeight - 120).coerceAtLeast(160)
        val reflectionLayout = visibleNote?.let { text ->
            val full = StaticLayout.Builder.obtain(text, 0, text.length, reflectionPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(18f, 1f)
                .build()
            if (full.height <= maxReflectionHeight) {
                full
            } else {
                var fittingLines = 1
                for (line in 0 until full.lineCount) {
                    if (full.getLineBottom(line) <= maxReflectionHeight) {
                        fittingLines = line + 1
                    } else {
                        break
                    }
                }
                StaticLayout.Builder.obtain(text, 0, text.length, reflectionPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(18f, 1f)
                    .setMaxLines(fittingLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
        }

        val reflectionSectionHeight = if (reflectionLayout != null) 54 + reflectionLayout.height + 64 else 0
        val totalHeight = (baseNonReflectionHeight + reflectionSectionHeight).coerceIn(960, MAX_BITMAP_HEIGHT)

        val bitmap = Bitmap.createBitmap(widthPx, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 外围浅灰纸托底 + 白色装帧卡片
        canvas.drawColor(Color.parseColor("#F4F4F6"))
        val cardTop = outerMargin
        val cardBottom = totalHeight - outerMargin
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)
        val cardRadius = 18f

        val clipPath = Path().apply {
            addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // 整张卡片白底
        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRect(cardRect, whiteFill)

        // 上半装帧彩色区
        val bannerBottom = cardTop + bannerHeight
        val bannerRect = RectF(cardLeft, cardTop, cardRight, bannerBottom)
        val bannerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgArgb }
        canvas.drawRect(bannerRect, bannerFill)

        val x = cardLeft + innerPad
        val rightX = cardRight - innerPad
        var y = cardTop + 86f

        // 顶部 Lektvo 字标 + 读毕日期
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            color = inkArgb
            textSize = 48f
        }
        canvas.drawText("Lektvo", x, y, brandPaint)

        if (model.finishedDate.isNotBlank()) {
            val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansBold
                color = inkArgb
                textSize = 32f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(model.finishedDate, rightX, y - 4f, datePaint)
        }

        // 顶部分割线
        y += 28f
        val bannerRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, Color.red(inkArgb), Color.green(inkArgb), Color.blue(inkArgb))
            strokeWidth = 2.5f
        }
        canvas.drawLine(x, y, rightX, y, bannerRulePaint)

        // 书名（自动换行）
        y += 30f
        canvas.save()
        canvas.translate(x, y)
        titleLayout.draw(canvas)
        canvas.restore()
        y += titleLayout.height + 24f

        // 作者与轮次
        val metaInk = Color.argb(215, Color.red(inkArgb), Color.green(inkArgb), Color.blue(inkArgb))
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansRegular
            color = metaInk
            textSize = 34f
        }
        model.bookAuthor?.let { author ->
            canvas.drawText(author, x, y + 32f, subPaint)
        }
        val roundPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            color = metaInk
            textSize = 34f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(model.roundLabel, rightX, y + 32f, roundPaint)

        // 装帧图形区（裁剪在彩色区下沿内）
        val motifTop = cardTop + bannerTopChromeHeight
        val motifRect = RectF(cardLeft, motifTop, cardRight, bannerBottom)
        canvas.save()
        canvas.clipRect(motifRect)
        drawEditionMotifCanvas(canvas, motifRect, style, model.bookTitle, accentArgb, sansBold)
        canvas.restore()

        // 下半白底内容区
        y = bannerBottom + 54f
        val paperInk = Color.parseColor("#121214")
        val paperMuted = Color.parseColor("#6E6E73")
        val paperRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5E5E8")
            strokeWidth = 2f
        }

        // 读后感（未隐藏且非空时绘制）
        if (reflectionLayout != null) {
            val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansBold
                color = paperInk
                textSize = 34f
            }
            canvas.drawText("读后感", x, y + 30f, headingPaint)
            y += 54f
            canvas.save()
            canvas.translate(x, y)
            reflectionLayout.draw(canvas)
            canvas.restore()
            y += reflectionLayout.height + 34f
            canvas.drawLine(x, y, rightX, y, paperRule)
            y += 42f
        }

        // 可用阅读指标（3 列）
        if (metrics.isNotEmpty()) {
            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansRegular
                color = paperMuted
                textSize = 28f
            }
            val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansBold
                color = paperInk
                textSize = 38f
            }
            val colWidth = contentWidth / 3f
            metrics.forEachIndexed { index, field ->
                val col = index % 3
                val row = index / 3
                val cx = x + col * colWidth
                val ry = y + row * 124f
                canvas.drawText(field.label, cx, ry + 26f, labelPaint)
                canvas.drawText(field.value, cx, ry + 78f, valuePaint)
            }
            y += metricRows * 124f + 16f
            val subtleRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F0F0F3")
                strokeWidth = 2f
            }
            canvas.drawLine(x, y, rightX, y, subtleRule)
        }

        // 底部日期栏
        val footerY = cardBottom - 44f
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansRegular
            color = paperMuted
            textSize = 30f
        }
        val footerRightPaint = TextPaint(footerPaint).apply { textAlign = Paint.Align.RIGHT }
        val arrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansRegular
            color = paperInk
            textSize = 34f
            textAlign = Paint.Align.CENTER
        }
        if (model.startedDate != null) {
            canvas.drawText(model.startedDate, x, footerY, footerPaint)
            canvas.drawText("→", cardLeft + cardWidth / 2f, footerY, arrowPaint)
            canvas.drawText(model.finishedDate, rightX, footerY, footerRightPaint)
        } else {
            canvas.drawText(model.roundLabel, x, footerY, footerPaint)
            canvas.drawText(model.finishedDate, rightX, footerY, footerRightPaint)
        }

        canvas.restore()

        // 外框细边
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E2E6")
            this.style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, borderPaint)

        return bitmap
    }

    private fun drawEditionMotifCanvas(
        canvas: Canvas,
        rect: RectF,
        editionStyle: EditionStyle,
        bookTitle: String,
        accentArgb: Int,
        boldFace: Typeface,
    ) {
        val w = rect.width()
        val h = rect.height()
        val ox = rect.left
        val oy = rect.top
        val leadGlyph = firstDisplayableGrapheme(bookTitle)
        if (editionStyle.motif == EditionMotif.GLYPH && leadGlyph != null) {
            val glyphPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldFace
                color = accentArgb
                textSize = h * 0.98f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(leadGlyph, rect.right - 36f, rect.bottom - 14f, glyphPaint)
            return
        }

        val effective = if (editionStyle.motif == EditionMotif.GLYPH) EditionMotif.RINGS else editionStyle.motif
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        fun withAlpha(argb: Int, alpha: Float): Int =
            Color.argb((alpha * 255).toInt().coerceIn(0, 255), Color.red(argb), Color.green(argb), Color.blue(argb))

        when (effective) {
            EditionMotif.ARCS -> {
                stroke.color = withAlpha(accentArgb, 0.55f)
                stroke.strokeWidth = w * 0.022f
                for (i in 1..6) {
                    canvas.drawCircle(ox + w * 0.62f, oy + h * 0.88f, w * (0.18f + i * 0.10f), stroke)
                }
                fill.color = Color.argb(235, 255, 255, 255)
                canvas.drawCircle(ox + w * 0.52f, oy + h * 0.55f, h * 0.24f, fill)
                fill.color = Color.parseColor("#2454E8")
                canvas.drawCircle(ox + w * 0.47f, oy + h * 0.51f, h * 0.20f, fill)
            }

            EditionMotif.SLASHES -> {
                stroke.color = accentArgb
                stroke.strokeWidth = w * 0.06f
                stroke.strokeCap = Paint.Cap.BUTT
                for (i in 0..5) {
                    val sx = ox + w * (0.12f + i * 0.16f)
                    canvas.drawLine(sx, oy + h * 1.02f, sx + w * 0.28f, oy + h * (0.18f + (i % 3) * 0.14f), stroke)
                }
            }

            EditionMotif.ORBIT -> {
                val cx = ox + w * 0.56f
                val cy = oy + h * 0.64f
                stroke.color = withAlpha(accentArgb, 0.25f)
                stroke.strokeWidth = w * 0.012f
                for (i in 1..5) {
                    canvas.drawCircle(cx, cy, h * (0.28f + i * 0.14f), stroke)
                }
                fill.color = accentArgb
                canvas.drawCircle(cx - w * 0.05f, cy, h * 0.34f, fill)
                fill.color = Color.parseColor("#B8A9F5")
                canvas.drawCircle(cx + w * 0.02f, cy - h * 0.05f, h * 0.24f, fill)
            }

            EditionMotif.DOTS -> {
                fill.color = accentArgb
                canvas.drawCircle(ox + w * 0.66f, oy + h * 0.72f, h * 0.44f, fill)
                fill.color = withAlpha(accentArgb, 0.85f)
                canvas.drawCircle(ox + w * 0.34f, oy + h * 0.82f, h * 0.34f, fill)
                val leaf = Path().apply {
                    moveTo(ox + w * 0.46f, oy + h * 0.44f)
                    quadTo(ox + w * 0.56f, oy + h * 0.16f, ox + w * 0.64f, oy + h * 0.48f)
                    quadTo(ox + w * 0.54f, oy + h * 0.58f, ox + w * 0.46f, oy + h * 0.44f)
                    close()
                }
                fill.color = Color.parseColor("#173A2B")
                canvas.drawPath(leaf, fill)
            }

            EditionMotif.RAYS -> {
                val cx = ox + w * 0.50f
                val cy = oy + h * 0.72f
                stroke.color = withAlpha(accentArgb, 0.45f)
                stroke.strokeWidth = w * 0.018f
                val rayCount = 18
                for (i in 0 until rayCount) {
                    val angle = (i * 360.0 / rayCount) * Math.PI / 180.0
                    canvas.drawLine(
                        cx,
                        cy,
                        cx + (w * 0.55f * cos(angle)).toFloat(),
                        cy + (w * 0.55f * sin(angle)).toFloat(),
                        stroke,
                    )
                }
                fill.color = accentArgb
                canvas.drawCircle(cx, cy, h * 0.28f, fill)
                fill.color = Color.parseColor("#0E4D45")
                canvas.drawCircle(cx, cy, h * 0.14f, fill)
            }

            EditionMotif.STRIPES -> {
                stroke.color = withAlpha(accentArgb, 0.35f)
                stroke.strokeWidth = w * 0.018f
                val step = w * 0.075f
                var sx = ox - h * 0.5f
                while (sx < ox + w * 1.3f) {
                    canvas.drawLine(sx, oy + h, sx + h * 0.55f, oy + h * 0.15f, stroke)
                    sx += step
                }
                fill.color = accentArgb
                canvas.drawCircle(ox + w * 0.62f, oy + h * 0.64f, h * 0.30f, fill)
                fill.color = Color.parseColor("#8ED4B7")
                canvas.drawCircle(ox + w * 0.62f, oy + h * 0.64f, h * 0.13f, fill)
            }

            EditionMotif.RINGS, EditionMotif.GLYPH -> {
                val cx = ox + w * 0.56f
                val cy = oy + h * 0.72f
                stroke.strokeWidth = w * 0.045f
                for (i in 1..4) {
                    stroke.color = withAlpha(accentArgb, if (i % 2 == 1) 0.85f else 0.35f)
                    canvas.drawCircle(cx, cy, h * (0.16f + i * 0.18f), stroke)
                }
            }
        }
    }

    companion object {
        internal const val MAX_BITMAP_HEIGHT = 4096

        fun defaultFileName(model: KeepsakeCardModel): String =
            sanitizeDisplayName("lektvo_${model.bookTitle}_${model.roundLabel}")

        internal fun sanitizeDisplayName(raw: String): String =
            raw.replace(Regex("[^\\p{L}\\p{N}_-]"), "_")
                .replace(Regex("_+"), "_")
                .trim('_')
                .take(80)
                .ifBlank { "keepsake" }

        private fun isOutOfSpace(io: IOException): Boolean {
            val msg = (io.message ?: "") + " " + (io.cause?.message ?: "")
            return msg.contains("ENOSPC", ignoreCase = true) ||
                msg.contains("No space", ignoreCase = true) ||
                msg.contains("空间不足", ignoreCase = true)
        }
    }
}
