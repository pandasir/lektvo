package com.lektvo.reader.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Picture
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureDrawable
import android.icu.text.BreakIterator
import android.os.Build
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.R
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.ui.common.theme.AppFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private const val GOLD = 0xFFF4DBA4.toInt()

/** 新版 Edition + Mono 离线杂志装帧图案类型。 */
enum class EditionMotif {
    GLYPH,
    ARCS,
    SLASHES,
    ORBIT,
    DOTS,
    RAYS,
    STRIPES,
    RINGS,
}

/**
 * 新版 Edition + Mono 书籍装帧色系与构图（见 redesign-edition-mono-ui/design.md）。
 * 按书名稳定散列选取，跨书架、续读、详情、拾遗与书笺保持一致。
 */
enum class EditionStyle(
    val label: String,
    val background: Color,
    val ink: Color,
    val accent: Color,
    val darkAccent: Color,
    val motif: EditionMotif,
) {
    POPPY("朱红字标", Color(0xFFFF593D), Color(0xFF121214), Color(0xFF121214), Color(0xFFFF735C), EditionMotif.GLYPH),
    COBALT("深空弧线", Color(0xFF2454E8), Color(0xFFFFFFFF), Color(0xFF8AA8FF), Color(0xFF5D84FF), EditionMotif.ARCS),
    LIME("青柠斜锋", Color(0xFFC7EA46), Color(0xFF121214), Color(0xFF121214), Color(0xFFC7EA46), EditionMotif.SLASHES),
    LAVENDER("暮紫星环", Color(0xFFB8A9F5), Color(0xFF121214), Color(0xFF1E1B2E), Color(0xFFC4B7FA), EditionMotif.ORBIT),
    PERSIMMON("暖橙圆点", Color(0xFFFFB238), Color(0xFF121214), Color(0xFFE04826), Color(0xFFFFBD52), EditionMotif.DOTS),
    PINE("松墨放射", Color(0xFF0E4D45), Color(0xFFEAF7F2), Color(0xFF7ADDC0), Color(0xFF5AC7A7), EditionMotif.RAYS),
    MINT("薄荷斜纹", Color(0xFF8ED4B7), Color(0xFF121214), Color(0xFF133329), Color(0xFF8ED4B7), EditionMotif.STRIPES),
    SLATE("灰紫同心", Color(0xFFD6D5E4), Color(0xFF121214), Color(0xFF2B2844), Color(0xFFB8B6D1), EditionMotif.RINGS);

    companion object {
        fun forTitle(title: String, template: String? = null): EditionStyle {
            entries.find { it.name == template }?.let { return it }
            val normalized = title.trim()
            val hash = normalized.fold(0) { acc, ch -> acc * 131 + ch.code }
            return entries[((hash xor (hash ushr 16)) and Int.MAX_VALUE) % entries.size]
        }

        fun findByNameOrNull(name: String?): EditionStyle? = entries.find { it.name == name }
    }
}

/** 兼容既有水墨封套枚举（供旧版手选模板恢复）。 */
enum class Jacket(val label: String, val image: Int, val ink: Int = GOLD) {
    RIVER("江山", R.drawable.cover_river),
    NIGHT("月夜", R.drawable.cover_night),
    BAMBOO("竹影", R.drawable.cover_bamboo, 0xFF3D3222.toInt()),
    MIST("烟雨", R.drawable.cover_mist, 0xFF233F3A.toInt()),
    WAVE("浪纹", R.drawable.cover_wave),
    PEONY("牡丹", R.drawable.cover_peony, 0xFF602B29.toInt()),
    SUMMIT("云峰", R.drawable.cover_summit);

    companion object {
        fun findByNameOrNull(name: String?): Jacket? = entries.find { it.name == name }

        fun forTitle(title: String, template: String?): Jacket {
            entries.find { it.name == template }?.let { return it }
            val hash = title.fold(0) { acc, ch -> acc * 178 + ch.code }
            return entries[((hash xor (hash ushr 16)) and Int.MAX_VALUE) % entries.size]
        }
    }
}

/**
 * 提取书名中首个适合做装帧大字的可显示字素（跳过前导空白与标点；支持扩展汉字）。
 * 若书名无可用字素则返回 null，由封面回退到纯几何图案。
 */
fun firstDisplayableGrapheme(title: String): String? {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return null
    val iterator = java.text.BreakIterator.getCharacterInstance()
    iterator.setText(trimmed)
    var start = iterator.first()
    var end = iterator.next()
    while (end != java.text.BreakIterator.DONE) {
        val grapheme = trimmed.substring(start, end)
        val cp = grapheme.codePointAt(0)
        if (Character.isLetterOrDigit(cp)) {
            return grapheme
        }
        start = end
        end = iterator.next()
    }
    return null
}

/** 按指定书色挑选高对比度前景字色。 */
fun foregroundOnBookColor(background: Color): Color =
    if (background.luminance() > 0.38f) Color(0xFF121214) else Color(0xFFFFFFFF)

/** 在不触发网络加载的前提下解析一本书的代表色（供续读区、详情顶部、拾遗与书笺复用）。 */
fun resolveEditionStyle(title: String, template: String?): EditionStyle =
    EditionStyle.forTitle(title, template)

private fun glyphs(value: String, limit: Int): List<String> {
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(value)
    val result = mutableListOf<String>()
    var start = iterator.first()
    while (start < value.length) {
        val end = iterator.next()
        if (end == BreakIterator.DONE) break
        if (result.size == limit - 1 && end < value.length) {
            result.add("…")
            break
        }
        result.add(value.substring(start, end))
        start = end
    }
    return result
}

private fun legacyLettering(context: android.content.Context, jacket: Jacket, title: String, author: String?, width: Int): Drawable {
    val height = width * 210 / 144
    if (Build.VERSION.SDK_INT >= 28) {
        val picture = Picture()
        val canvas = picture.beginRecording(width, height)
        drawLegacyJacket(context, canvas, jacket, title, author, width)
        picture.endRecording()
        return PictureDrawable(picture)
    }
    val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    drawLegacyJacket(context, Canvas(target), jacket, title, author, width)
    return BitmapDrawable(context.resources, target)
}

private fun drawLegacyJacket(context: android.content.Context, canvas: Canvas, jacket: Jacket, title: String, author: String?, width: Int) {
    canvas.scale(width / 144f, width / 144f)
    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = AppFonts.serif(context)
        color = jacket.ink
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val label = title.trim().ifBlank { "书" }
    val horizontal = label.all { it.code < 256 }
    val chars = glyphs(label, 24)
    val columns = (chars.size + 5) / 6
    if (horizontal || columns > 1) {
        paint.color = if (jacket.ink == GOLD) 0xC0182725.toInt() else 0xDDF9EACF.toInt()
        canvas.drawRoundRect(13f, 12f, 132f, 146f, 4f, 4f, paint)
        paint.color = jacket.ink
    }
    if (horizontal) {
        paint.textSize = 15f
        paint.textAlign = android.graphics.Paint.Align.LEFT
        val layout = android.text.StaticLayout.Builder.obtain(label, 0, label.length, paint, 104)
            .setMaxLines(5).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        canvas.save()
        canvas.translate(20f, 18f)
        layout.draw(canvas)
        canvas.restore()
    } else {
        paint.textSize = when (columns) {
            1 -> if (chars.size <= 4) 23f else 18f
            2 -> 17f
            else -> 14f
        }
        paint.isFakeBoldText = true
        chars.forEachIndexed { i, ch ->
            canvas.drawText(ch, 108f - (i / 6) * 21f, 36f + i % 6 * (paint.textSize + 3f), paint)
        }
    }
    paint.textAlign = android.graphics.Paint.Align.CENTER
    paint.isFakeBoldText = false
    paint.textSize = 9f
    val x = if (horizontal) 112f else 108f - columns * 21f
    val y = if (horizontal) 123f else 29f
    val byline = glyphs(author.orEmpty(), 6)
    byline.forEachIndexed { i, ch -> canvas.drawText(ch, x, y + i * 11f, paint) }
}

@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    corner: Dp = 6.dp,
    elevation: Dp = 0.dp,
    bookId: String? = null,
    coverUrl: String? = null,
    sourceId: String? = null,
    sourceBookUrl: String? = null,
    author: String? = null,
    template: String? = null,
    mode: String? = null,
    seal: BookSeal? = null,
    onTint: ((Color) -> Unit)? = null,
) {
    val container = LocalAppContainer.current
    val store = container.covers
    val revisionFlow = remember(store, bookId) {
        if (bookId != null) store.revisionFlow(bookId) else flowOf(0L)
    }
    val revision by revisionFlow.collectAsStateWithLifecycle(initialValue = 0L)
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val night = MaterialTheme.colorScheme.background.luminance() < 0.4f

    // 显式选择了旧版水墨模板且 mode == "generated" 时保留恢复能力；其余自动/新版模板一律使用 Edition + Mono 装帧
    val legacyJacket = if (mode == "generated") Jacket.findByNameOrNull(template) else null
    val editionStyle = remember(title, template) { EditionStyle.forTitle(title, template) }

    val useImage = bookId != null && mode != "generated"
    var image by remember(bookId, revision, mode) {
        mutableStateOf(if (useImage) store.peekMemory(bookId!!) else null)
    }
    LaunchedEffect(bookId, revision, mode, coverUrl, sourceId, sourceBookUrl) {
        if (bookId != null && useImage) {
            val loaded = store.load(bookId, coverUrl, sourceId, sourceBookUrl)
            image = loaded
        } else {
            image = null
        }
    }

    BoxWithConstraints(modifier.clip(shape)) {
        val bitmap = image
        val density = LocalDensity.current
        val targetWidth = if (maxWidth.value.isFinite()) {
            with(density) { maxWidth.roundToPx() }
        } else {
            320
        }

        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }

            legacyJacket != null -> {
                val width = when {
                    maxWidth <= 76.dp -> 144
                    maxWidth <= 115.dp -> 288
                    else -> 432
                }
                val key = listOf("v2-legacy", legacyJacket.name, title, author, width, revision)
                var letters by remember(key) { mutableStateOf(store.lettering.get(key)) }
                LaunchedEffect(key) {
                    if (letters == null) {
                        letters = withContext(Dispatchers.Default) {
                            legacyLettering(container.appContext, legacyJacket, title, author, width)
                                .also { store.lettering.put(key, it) }
                        }
                    }
                }
                var art by remember(legacyJacket, targetWidth) {
                    mutableStateOf(store.peekArtwork(legacyJacket.image, targetWidth)?.asImageBitmap())
                }
                LaunchedEffect(legacyJacket, targetWidth) {
                    if (art == null) {
                        art = withContext(Dispatchers.Default) {
                            store.artwork(container.appContext.resources, legacyJacket.image, targetWidth)
                                .asImageBitmap()
                        }
                    }
                }
                val artBitmap = art
                if (artBitmap != null) {
                    Image(artBitmap, title, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                } else {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest))
                }
                letters?.let { layer ->
                    Box(Modifier.fillMaxSize().drawWithCache {
                        val dest = android.graphics.RectF(0f, 0f, size.width, size.height)
                        onDrawBehind {
                            drawIntoCanvas { canvas ->
                                when (layer) {
                                    is PictureDrawable -> canvas.nativeCanvas.drawPicture(layer.picture, dest)
                                    is BitmapDrawable -> canvas.nativeCanvas.drawBitmap(layer.bitmap, null, dest, layer.paint)
                                }
                            }
                        }
                    })
                }
            }

            else -> {
                EditionCoverArt(
                    title = title,
                    author = author,
                    style = editionStyle,
                    compact = maxWidth <= 76.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (night) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.14f)))
        }

        if (seal != null) {
            CoverSealStamp(
                seal = seal,
                compact = maxWidth <= 76.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(if (maxWidth <= 76.dp) 4.dp else 6.dp),
            )
        }

        if (onTint != null) {
            LaunchedEffect(bookId, bitmap, legacyJacket, editionStyle, targetWidth) {
                val resolved = when {
                    bitmap != null -> Color(
                        withContext(Dispatchers.Default) {
                            store.coverColor(container.appContext.resources, bookId, bitmap, R.drawable.cover_river, targetWidth)
                        },
                    )

                    legacyJacket != null -> Color(
                        withContext(Dispatchers.Default) {
                            store.coverColor(container.appContext.resources, null, null, legacyJacket.image, targetWidth)
                        },
                    )

                    else -> editionStyle.background
                }
                onTint(resolved)
            }
        }
    }
}

/**
 * 新版 Edition + Mono 离线杂志装帧：纯色底 + 几何图案 / 裁切大字 + 顶部安全区横排标题与作者。
 */
@Composable
fun EditionCoverArt(
    title: String,
    author: String?,
    style: EditionStyle,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val leadGlyph = remember(title) { firstDisplayableGrapheme(title) }
    val showGlyph = style.motif == EditionMotif.GLYPH && leadGlyph != null

    BoxWithConstraints(
        modifier = modifier
            .background(style.background)
            .semantics { contentDescription = title },
    ) {
        val micro = maxWidth < 52.dp
        val titleSize = when {
            micro -> 7.5.sp
            compact -> 11.5.sp
            else -> 14.5.sp
        }
        val titleLineHeight = when {
            micro -> 9.sp
            compact -> 14.sp
            else -> 18.sp
        }
        val authorSize = if (compact) 8.5.sp else 10.sp
        val padH = when {
            micro -> 3.dp
            compact -> 6.dp
            else -> 9.dp
        }
        val padTop = when {
            micro -> 3.dp
            compact -> 6.dp
            else -> 9.dp
        }
        val glyphSize = when {
            micro -> 26.sp
            compact -> 54.sp
            else -> 86.sp
        }

        // 底层装饰图形（跳过读屏重复朗读）
        if (!showGlyph) {
            val effectiveMotif = if (style.motif == EditionMotif.GLYPH) EditionMotif.RINGS else style.motif
            ComposeCanvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {},
            ) {
                drawEditionMotif(effectiveMotif, style.accent)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.BottomEnd,
            ) {
                Text(
                    text = leadGlyph.orEmpty(),
                    color = style.accent,
                    fontSize = glyphSize,
                    lineHeight = glyphSize,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(end = if (compact || micro) 0.dp else 2.dp),
                )
            }
        }

        // 顶部独立安全区：横排书名与作者（微缩图仅展示单行书名，避免拥挤）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = padH, end = padH, top = padTop),
            verticalArrangement = Arrangement.spacedBy(if (compact || micro) 1.dp else 2.dp),
        ) {
            Text(
                text = title.trim().ifBlank { "无题" },
                color = style.ink,
                fontSize = titleSize,
                lineHeight = titleLineHeight,
                fontWeight = FontWeight.Bold,
                maxLines = if (micro) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!micro && !author.isNullOrBlank()) {
                Text(
                    text = author.trim(),
                    color = style.ink.copy(alpha = 0.72f),
                    fontSize = authorSize,
                    lineHeight = authorSize * 1.25f,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun DrawScope.drawEditionMotif(motif: EditionMotif, accent: Color) {
    val w = size.width
    val h = size.height
    when (motif) {
        EditionMotif.ARCS -> {
            val stroke = Stroke(width = w * 0.025f)
            for (i in 1..6) {
                val r = w * (0.28f + i * 0.14f)
                drawCircle(
                    color = accent.copy(alpha = 0.55f),
                    radius = r,
                    center = Offset(w * 0.62f, h * 0.88f),
                    style = stroke,
                )
            }
            // 弯月
            drawCircle(color = Color.White.copy(alpha = 0.92f), radius = w * 0.14f, center = Offset(w * 0.52f, h * 0.60f))
            drawCircle(color = Color(0xFF2454E8), radius = w * 0.12f, center = Offset(w * 0.46f, h * 0.57f))
        }

        EditionMotif.SLASHES -> {
            val strokeWidth = w * 0.075f
            for (i in 0..5) {
                val startX = w * (0.12f + i * 0.18f)
                drawLine(
                    color = accent,
                    start = Offset(startX, h * 0.98f),
                    end = Offset(startX + w * 0.36f, h * (0.42f + (i % 3) * 0.09f)),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Butt,
                )
            }
        }

        EditionMotif.ORBIT -> {
            val cx = w * 0.55f
            val cy = h * 0.68f
            for (i in 1..5) {
                drawCircle(
                    color = accent.copy(alpha = 0.25f),
                    radius = w * (0.22f + i * 0.10f),
                    center = Offset(cx, cy),
                    style = Stroke(width = w * 0.014f),
                )
            }
            drawCircle(color = accent, radius = w * 0.24f, center = Offset(cx - w * 0.06f, cy))
            drawCircle(color = Color(0xFFB8A9F5), radius = w * 0.17f, center = Offset(cx + w * 0.03f, cy - h * 0.03f))
        }

        EditionMotif.DOTS -> {
            drawCircle(color = accent, radius = w * 0.28f, center = Offset(w * 0.68f, h * 0.72f))
            drawCircle(color = accent.copy(alpha = 0.85f), radius = w * 0.22f, center = Offset(w * 0.28f, h * 0.82f))
            // 叶片剪影
            val leaf = Path().apply {
                moveTo(w * 0.44f, h * 0.56f)
                quadraticTo(w * 0.56f, h * 0.42f, w * 0.64f, h * 0.58f)
                quadraticTo(w * 0.52f, h * 0.64f, w * 0.44f, h * 0.56f)
                close()
            }
            drawPath(leaf, color = Color(0xFF173A2B))
        }

        EditionMotif.RAYS -> {
            val center = Offset(w * 0.50f, h * 0.74f)
            val rayCount = 18
            for (i in 0 until rayCount) {
                val angle = (i * 360.0 / rayCount) * Math.PI / 180.0
                val end = Offset(
                    center.x + (w * 0.65f * cos(angle)).toFloat(),
                    center.y + (w * 0.65f * sin(angle)).toFloat(),
                )
                drawLine(color = accent.copy(alpha = 0.45f), start = center, end = end, strokeWidth = w * 0.022f)
            }
            drawCircle(color = accent, radius = w * 0.16f, center = center)
            drawCircle(color = Color(0xFF0E4D45), radius = w * 0.08f, center = center)
        }

        EditionMotif.STRIPES -> {
            val step = w * 0.085f
            var x = -h * 0.5f
            while (x < w * 1.4f) {
                drawLine(
                    color = accent.copy(alpha = 0.35f),
                    start = Offset(x, h),
                    end = Offset(x + h * 0.45f, h * 0.42f),
                    strokeWidth = w * 0.022f,
                )
                x += step
            }
            drawCircle(color = accent, radius = w * 0.19f, center = Offset(w * 0.62f, h * 0.66f))
            drawCircle(color = Color(0xFF8ED4B7), radius = w * 0.08f, center = Offset(w * 0.62f, h * 0.66f))
        }

        EditionMotif.RINGS, EditionMotif.GLYPH -> {
            val center = Offset(w * 0.56f, h * 0.72f)
            for (i in 1..4) {
                drawCircle(
                    color = accent.copy(alpha = if (i % 2 == 1) 0.85f else 0.35f),
                    radius = w * (0.11f + i * 0.11f),
                    center = center,
                    style = Stroke(width = w * 0.055f),
                )
            }
        }
    }
}

/** 兼容旧调用方的底纹背景（Edition + Mono 改版后退化为纯中性底色，不再绘制山水底图）。 */
@Composable
fun PaperScene(wide: Boolean, tint: Color, modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow))
}

/**
 * 藏书印文字标记（见 design.md Decision 2：改用简洁、可隐藏的小型文字标记，不再绘制朱砂方印）。
 */
@Composable
fun CoverSealStamp(
    seal: BookSeal,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = Color(0xD4121214),
        modifier = modifier.semantics { contentDescription = "藏书印：${seal.label}" },
    ) {
        Text(
            text = seal.label,
            color = Color.White,
            fontSize = if (compact) 9.sp else 10.sp,
            lineHeight = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(
                horizontal = if (compact) 4.dp else 5.dp,
                vertical = if (compact) 1.5.dp else 2.dp,
            ),
        )
    }
}
