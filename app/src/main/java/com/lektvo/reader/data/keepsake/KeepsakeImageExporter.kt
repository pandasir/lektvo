package com.lektvo.reader.data.keepsake

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import com.lektvo.reader.R
import com.lektvo.reader.domain.keepsake.KeepsakeCardModel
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

    /** 将书笺模型绘制为宣纸质感 PNG 位图；隐藏感想时不绘制感想区域。 */
    fun renderBitmap(model: KeepsakeCardModel, widthPx: Int = 1080): Bitmap {
        val serif = runCatching { context.resources.getFont(R.font.source_han_serif) }.getOrNull() ?: Typeface.SERIF
        val padding = 96f
        val contentWidth = (widthPx - padding * 2).toInt()

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(serif, Typeface.BOLD)
            color = Color.parseColor("#202C27")
            textSize = 64f
        }
        val titleLayout = StaticLayout.Builder.obtain(
            model.bookTitle, 0, model.bookTitle.length, titlePaint, (contentWidth - 150).coerceAtLeast(200),
        ).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(12f, 1f).build()

        val reflectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = serif
            color = Color.parseColor("#202C27")
            textSize = 40f
        }
        val fieldRows = (model.fields.size + 1) / 2
        val nonReflectionHeight = 240 +
            titleLayout.height +
            (if (model.bookAuthor != null) 64 else 0) +
            100 +
            fieldRows * 124 +
            180
        val maxReflectionHeight = (MAX_BITMAP_HEIGHT - nonReflectionHeight - 120).coerceAtLeast(160)
        val reflectionLayout = model.reflection?.let { text ->
            val full = StaticLayout.Builder.obtain(text, 0, text.length, reflectionPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(16f, 1f)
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
                    .setLineSpacing(16f, 1f)
                    .setMaxLines(fittingLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
        }

        val baseHeight = nonReflectionHeight + (if (reflectionLayout != null) 120 + reflectionLayout.height else 0)
        val heightPx = baseHeight.coerceIn(960, MAX_BITMAP_HEIGHT)

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 宣纸底色与细框
        canvas.drawColor(Color.parseColor("#F8F6F1"))
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCD6C8")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(
            RectF(40f, 40f, widthPx - 40f, heightPx - 40f),
            24f,
            24f,
            borderPaint,
        )

        var y = 128f
        // 轮次标签
        val roundPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#30594B")
            textSize = 32f
            isFakeBoldText = true
        }
        canvas.drawText(model.roundLabel, padding, y, roundPaint)

        // 右上朱砂印
        val sealSize = 112f
        val sealLeft = widthPx - padding - sealSize
        val sealTop = 96f
        val sealBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B85442") }
        canvas.drawRoundRect(
            RectF(sealLeft, sealTop, sealLeft + sealSize, sealTop + sealSize),
            12f,
            12f,
            sealBg,
        )
        val sealText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = serif
            color = Color.WHITE
            textSize = 42f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(model.sealLabel, sealLeft + sealSize / 2f, sealTop + sealSize / 2f + 15f, sealText)

        // 书名与作者
        y += 42f
        canvas.save()
        canvas.translate(padding, y)
        titleLayout.draw(canvas)
        canvas.restore()
        y += titleLayout.height + 24f

        model.bookAuthor?.let { author ->
            val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = serif
                color = Color.parseColor("#5B655E")
                textSize = 34f
            }
            canvas.drawText("$author  著", padding, y + 34f, authorPaint)
            y += 64f
        }

        // 分割线
        y += 32f
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#DCD6C8")
            strokeWidth = 2f
        }
        canvas.drawLine(padding, y, widthPx - padding, y, dividerPaint)
        y += 56f

        // 可用统计字段（2 列）
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5B655E")
            textSize = 28f
        }
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = serif
            color = Color.parseColor("#202C27")
            textSize = 38f
            isFakeBoldText = true
        }
        val colWidth = contentWidth / 2f
        model.fields.forEachIndexed { index, field ->
            val col = index % 2
            val row = index / 2
            val x = padding + col * colWidth
            val rowY = y + row * 124f
            canvas.drawText(field.label, x, rowY, labelPaint)
            canvas.drawText(field.value, x, rowY + 50f, valuePaint)
        }
        y += fieldRows * 124f

        // 读后感（仅未隐藏且非空时绘制）
        if (reflectionLayout != null) {
            y += 24f
            canvas.drawLine(padding, y, widthPx - padding, y, dividerPaint)
            y += 56f
            canvas.save()
            canvas.translate(padding, y)
            reflectionLayout.draw(canvas)
            canvas.restore()
            y += reflectionLayout.height + 40f
        }

        // 页脚
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5B655E")
            textSize = 26f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Lektvo · 完本书笺", widthPx - padding, heightPx - 80f, footerPaint)

        return bitmap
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
