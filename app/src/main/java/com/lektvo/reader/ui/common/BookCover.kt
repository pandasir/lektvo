package com.lektvo.reader.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Picture
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureDrawable
import android.os.Build
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import android.icu.text.BreakIterator
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.R
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.ui.common.theme.AppFonts
import com.lektvo.reader.ui.common.theme.Clay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

private const val GOLD = 0xFFF4DBA4.toInt()

enum class Jacket(val label: String, val image: Int, val ink: Int = GOLD) {
    RIVER("江山", R.drawable.cover_river),
    NIGHT("月夜", R.drawable.cover_night),
    BAMBOO("竹影", R.drawable.cover_bamboo, 0xFF3D3222.toInt()),
    MIST("烟雨", R.drawable.cover_mist, 0xFF233F3A.toInt()),
    WAVE("浪纹", R.drawable.cover_wave),
    PEONY("牡丹", R.drawable.cover_peony, 0xFF602B29.toInt()),
    SUMMIT("云峰", R.drawable.cover_summit);

    companion object {
        fun forTitle(title: String, template: String?): Jacket {
            entries.find { it.name == template }?.let { return it }
            // 固定混合高低位，避免相近中文书名集中到同一模板。
            val hash = title.fold(0) { acc, ch -> acc * 178 + ch.code }
            return entries[((hash xor (hash ushr 16)) and Int.MAX_VALUE) % entries.size]
        }
    }
}

private fun glyphs(value: String, limit: Int): List<String> {
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(value)
    val result = mutableListOf<String>()
    var start = iterator.first()
    while (start < value.length) {
        val end = iterator.next()
        if (result.size == limit - 1 && end < value.length) {
            result.add("…")
            break
        }
        result.add(value.substring(start, end))
        start = end
    }
    return result
}

private fun lettering(context: android.content.Context, jacket: Jacket, title: String, author: String?, width: Int): Drawable {
    val height = width * 210 / 144
    // Android 9 起硬件画布可回放文字指令，避免每本书分配一张透明纹理。
    if (Build.VERSION.SDK_INT >= 28) {
        val picture = Picture()
        val canvas = picture.beginRecording(width, height)
        drawJacket(context, canvas, jacket, title, author, width)
        picture.endRecording()
        return PictureDrawable(picture)
    }
    val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    drawJacket(context, Canvas(target), jacket, title, author, width)
    return BitmapDrawable(context.resources, target)
}

private fun drawJacket(context: android.content.Context, canvas: Canvas, jacket: Jacket, title: String, author: String?, width: Int) {
    canvas.scale(width / 144f, width / 144f)
    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = AppFonts.serif(context)
        color = jacket.ink
        textAlign = android.graphics.Paint.Align.CENTER
    }
    // 所有同模板的书共用底图。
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
    val seal = y + byline.size * 11f + 3f
    paint.color = 0xffb85442.toInt()
    canvas.drawRoundRect(x - 5, seal, x + 5, seal + 10, 1f, 1f, paint)
    paint.color = android.graphics.Color.WHITE
    canvas.drawText("印", x, seal + 8f, paint)
}

@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    corner: Dp = 4.dp,
    elevation: Dp = 4.dp,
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
    val jacket = Jacket.forTitle(title, template)
    val night = MaterialTheme.colorScheme.background.luminance() < .4f
    val useImage = bookId != null && mode != "generated"
    var image by remember(bookId, revision, mode) { mutableStateOf(if (useImage) store.peekMemory(bookId!!) else null) }
    LaunchedEffect(bookId, revision, mode, coverUrl, sourceId, sourceBookUrl) {
        if (bookId != null && useImage) image = store.load(bookId, coverUrl, sourceId, sourceBookUrl)
    }
    BoxWithConstraints(modifier.shadow(elevation, shape).clip(shape)) {
        val bitmap = image
        val density = LocalDensity.current
        val targetWidth = if (maxWidth.value.isFinite()) {
            with(density) { maxWidth.roundToPx() }
        } else {
            432
        }
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val width = when {
                maxWidth <= 76.dp -> 144
                maxWidth <= 115.dp -> 288
                else -> 432
            }
            val key = listOf("v1", jacket.name, title, author, width, revision)
            var letters by remember(key) { mutableStateOf(store.lettering.get(key)) }
            LaunchedEffect(key) {
                if (letters == null) letters = withContext(Dispatchers.Default) {
                    lettering(container.appContext, jacket, title, author, width).also { store.lettering.put(key, it) }
                }
            }
            var art by remember(jacket, targetWidth) {
                mutableStateOf(store.peekArtwork(jacket.image, targetWidth)?.asImageBitmap())
            }
            LaunchedEffect(jacket, targetWidth) {
                if (art == null) {
                    art = withContext(Dispatchers.Default) {
                        store.artwork(container.appContext.resources, jacket.image, targetWidth).asImageBitmap()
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
        if (night) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .17f)))
        if (seal != null) {
            CoverSealStamp(
                seal = seal,
                compact = maxWidth <= 76.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(if (maxWidth <= 76.dp) 4.dp else 6.dp),
            )
        }
        if (onTint != null) LaunchedEffect(bookId, bitmap, jacket, targetWidth) {
            val color = withContext(Dispatchers.Default) {
                store.coverColor(container.appContext.resources, bookId, bitmap, jacket.image, targetWidth)
            }
            onTint(Color(color))
        }
    }
}

@Composable
fun PaperScene(wide: Boolean, tint: Color, modifier: Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .4f
    val scene = when {
        wide && night -> R.drawable.paper_night_wide
        wide -> R.drawable.paper_day_wide
        night -> R.drawable.paper_night
        else -> R.drawable.paper_day
    }
    val container = LocalAppContainer.current
    val store = container.covers
    val context = LocalContext.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val targetWidth = if (maxWidth.value.isFinite()) with(density) { maxWidth.roundToPx() } else 0
        val targetHeight = if (maxHeight.value.isFinite()) with(density) { maxHeight.roundToPx() } else 0
        val widthBucket = ((targetWidth + 63) / 64) * 64
        val heightBucket = ((targetHeight + 63) / 64) * 64
        val bitmap by produceState<ImageBitmap?>(null, scene, widthBucket, heightBucket) {
            value = withContext(Dispatchers.Default) {
                store.paperScene(context.resources, scene, targetWidth, targetHeight)
                    ?.asImageBitmap()
            }
        }
        Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surface))
        bitmap?.let {
            Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(tint.copy(alpha = .07f)))
    }
}

@Composable
fun CoverSealStamp(
    seal: BookSeal,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = Clay.copy(alpha = 0.92f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.35f)),
        shadowElevation = 1.dp,
        modifier = modifier.semantics { contentDescription = "藏书印：${seal.label}" },
    ) {
        Text(
            text = seal.label,
            color = Color.White,
            fontSize = if (compact) 9.sp else 11.sp,
            lineHeight = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(
                horizontal = if (compact) 4.dp else 6.dp,
                vertical = if (compact) 1.dp else 2.dp,
            ),
        )
    }
}
