package com.lektvo.reader.ui.source

import com.lektvo.reader.data.source.LegadoImport
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 回归：解析成功的链接不能带「拒绝原因」。
 *
 * 真机上出现过「识别为：书源」但「开始导入」按钮是灰的——原因是
 * `parsed?.rejection ?: "无法识别的链接"` 在解析成功、rejection 为 null 时也会走 elvis。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SourceImportViewModelTest {

    @Test
    fun parsedLinkHasNoRejection() {
        val parsed = LegadoImport.parse(
            "legado://import/bookSource?src=https://legado.aoaostar.com/sources/4dc410d1.json",
        )
        assertNull(parsed!!.rejection)
        assertTrue(parsed.supported)

        // 与 acceptLink 里的取值逻辑一致：不能用 elvis 覆盖 null
        val rejection = if (parsed == null) "无法识别的链接" else parsed.rejection
        assertNull("解析成功的链接必须没有拒绝原因", rejection)
    }

    @Test
    fun unsupportedKindKeepsRejection() {
        val parsed = LegadoImport.parse("legado://import/theme?src=https://x/a.json")
        val rejection = if (parsed == null) "无法识别的链接" else parsed.rejection
        assertTrue(rejection!!.contains("主题"))
    }
}
