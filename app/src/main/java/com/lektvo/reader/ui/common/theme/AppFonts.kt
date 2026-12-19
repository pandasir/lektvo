package com.lektvo.reader.ui.common.theme

import android.content.Context
import android.graphics.Typeface
import com.lektvo.reader.R

/**
 * 进程级共享思源宋体 [Typeface] 单例：
 * 避免书架封面绘制、阅读器排版、书笺导出各自重复触发 `Resources.getFont` 解析字体表。
 */
object AppFonts {
    @Volatile
    private var cachedSerif: Typeface? = null

    @Volatile
    private var cachedSerifBold: Typeface? = null

    fun serif(context: Context): Typeface {
        cachedSerif?.let { return it }
        return synchronized(this) {
            cachedSerif ?: (runCatching {
                (context.applicationContext ?: context).resources.getFont(R.font.source_han_serif)
            }.getOrNull() ?: runCatching {
                context.resources.getFont(R.font.source_han_serif)
            }.getOrNull() ?: Typeface.SERIF).also { cachedSerif = it }
        }
    }

    fun serifBold(context: Context): Typeface {
        cachedSerifBold?.let { return it }
        return synchronized(this) {
            cachedSerifBold ?: Typeface.create(serif(context), Typeface.BOLD).also {
                cachedSerifBold = it
            }
        }
    }
}
