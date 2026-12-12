package com.lektvo.reader.ui.common

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.ui.common.theme.coverPaletteFor

/**
 * 精装实体书风格的封面组件：
 * - 提供 [bookId] 时优先以 Cache-First 加载真实封面图（已缓存的网络书封面或用户自定义封面）；
 * - 无封面或加载中时回退为按书名哈希生成的精装首字占位封面；
 * - 无论真图还是占位图，统一叠加左侧书脊压痕高光、右侧纸页微光与落地投影。
 */
@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
    elevation: Dp = 6.dp,
    bookId: String? = null,
    coverUrl: String? = null,
    sourceId: String? = null,
    sourceBookUrl: String? = null,
) {
    val palette = coverPaletteFor(title)
    val spineCorner = (corner * 0.4f).coerceAtLeast(3.dp)
    val shape = RoundedCornerShape(
        topStart = spineCorner,
        bottomStart = spineCorner,
        topEnd = corner,
        bottomEnd = corner,
    )

    val container = LocalAppContainer.current
    val revisions by container.covers.revisions.collectAsStateWithLifecycle()
    val revision = if (bookId != null) revisions[bookId] ?: 0L else 0L

    var bitmap by remember(bookId, revision) {
        mutableStateOf<Bitmap?>(bookId?.let { container.covers.peekMemory(it) })
    }

    LaunchedEffect(bookId, coverUrl, sourceId, sourceBookUrl, revision) {
        if (bookId == null) {
            bitmap = null
            return@LaunchedEffect
        }
        val loaded = container.covers.load(
            bookId = bookId,
            coverUrl = coverUrl,
            sourceId = sourceId,
            sourceBookUrl = sourceBookUrl,
        )
        bitmap = loaded
    }

    BoxWithConstraints(
        modifier = modifier
            .then(
                if (elevation > 0.dp) {
                    Modifier.shadow(
                        elevation = elevation,
                        shape = shape,
                        ambientColor = Color.Black.copy(alpha = 0.24f),
                        spotColor = Color.Black.copy(alpha = 0.30f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.start, palette.end),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxWidth < 60.dp
        val spineWidth = if (compact) 6.dp else 9.dp
        val frameInset = if (compact) 4.dp else 7.dp
        val fontSize = (maxWidth.value * 0.34f).coerceIn(14f, 40f).sp

        val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }

        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val min = size.minDimension
                // 柔和漫射光晕
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.08f),
                        radius = min * 0.85f,
                    ),
                    radius = min * 0.85f,
                    center = Offset(size.width * 0.88f, size.height * 0.08f),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.08f),
                    radius = min * 0.55f,
                    center = Offset(size.width * 0.08f, size.height * 0.96f),
                )

                // 内框细线（避开左侧书脊）
                val insetPx = frameInset.toPx()
                val leftInsetPx = spineWidth.toPx() + insetPx * 0.65f
                val frameWidth = (size.width - leftInsetPx - insetPx).coerceAtLeast(0f)
                val frameHeight = (size.height - insetPx * 2f).coerceAtLeast(0f)
                if (frameWidth > 4f && frameHeight > 4f) {
                    val frameRadius = (if (compact) 3.dp else 5.dp).toPx()
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.18f),
                        topLeft = Offset(leftInsetPx, insetPx),
                        size = Size(frameWidth, frameHeight),
                        cornerRadius = CornerRadius(frameRadius, frameRadius),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }

            // 衬线首字（略向右偏以在除书脊外的封面视觉居中）
            Text(
                text = title.trim().take(1).ifEmpty { "书" },
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = fontSize,
                    lineHeight = fontSize,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color.White.copy(alpha = 0.95f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(start = spineWidth * 0.45f),
            )
        }

        // 左侧书脊压痕与高光（真图与占位图共用，保持实体书触感）
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(spineWidth)
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.24f),
                            0.38f to Color.White.copy(alpha = 0.22f),
                            0.68f to Color.Black.copy(alpha = 0.14f),
                            1.0f to Color.White.copy(alpha = 0.05f),
                        ),
                    ),
                ),
        )

        // 右侧纸页边缘微光
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .width(1.5.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.36f),
                            Color.White.copy(alpha = 0.14f),
                        ),
                    ),
                ),
        )
    }
}
