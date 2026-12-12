package com.lektvo.reader.ui.common.theme

import androidx.compose.ui.unit.dp

/**
 * 间距刻度。所有界面只从这里取值，避免出现 13dp / 18dp 这类随手数字。
 */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

/** 统一的动画时长（毫秒）。 */
object Motion {
    const val FAST = 140
    const val MEDIUM = 240
    const val SLOW = 380

    /** 翻页动画时长：短到不拖手感，长到能看清方向。 */
    const val PAGE_TURN = 240
}
