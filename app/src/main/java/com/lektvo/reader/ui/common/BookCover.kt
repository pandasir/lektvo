package com.lektvo.reader.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lektvo.reader.ui.common.theme.coverPaletteFor

/**
 * 无封面书籍的占位封面：按书名哈希生成稳定的渐变，中间显示首字，左侧留出一道书脊高光。
 * 与 Lumi / legado-with-MD3 的「封面即卡片」风格一致。
 */
@Composable
fun BookCover(
    title: String,
    modifier: Modifier = Modifier,
    corner: Dp = 14.dp,
) {
    val palette = coverPaletteFor(title)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(palette.start, palette.end))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val min = size.minDimension
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = min * 0.72f,
                center = Offset(size.width * 0.9f, size.height * 0.04f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = min * 0.5f,
                center = Offset(size.width * 0.05f, size.height * 0.95f),
            )
        }
        // 书脊
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(3.dp)
                .padding(vertical = 1.dp)
                .background(Color.White.copy(alpha = 0.14f)),
        )
        Text(
            text = title.trim().take(1).ifEmpty { "书" },
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}
