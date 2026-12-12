package com.lektvo.reader.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 4.4 / 4.6：`legado://import/...` 链接解析与不支持类型的拒绝。
 *
 * 链接形态取自 aoaostar 站点实际生成的内容，六种类型都覆盖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LegadoImportTest {

    @Test
    fun parsesBookSourceLink() {
        val request = LegadoImport.parse("legado://import/bookSource?src=https://legado.aoaostar.com/sources/b778fe6b.json")
        assertEquals(LegadoImport.Kind.BOOK, request!!.kind)
        assertEquals("https://legado.aoaostar.com/sources/b778fe6b.json", request.src)
        assertNull(request.rejection)
        assertTrue(request.supported)
    }

    @Test
    fun parsesRssSourceLink() {
        val request = LegadoImport.parse("legado://import/rssSource?src=https://legado.aoaostar.com/sources/c5791307.json")
        assertEquals(LegadoImport.Kind.RSS, request!!.kind)
        assertNull(request.rejection)
    }

    @Test
    fun rejectsUnsupportedResourceTypes() {
        val cases = mapOf(
            "theme" to "主题",
            "httpTTS" to "朗读引擎",
            "replaceRule" to "净化规则",
            "readConfig" to "排版配置",
        )
        cases.forEach { (route, label) ->
            val request = LegadoImport.parse("legado://import/$route?src=https://x.example/a.json")
            assertFalse("$route 不应被接受", request!!.supported)
            assertTrue(
                "$route 的拒绝原因应包含「$label」，实际：${request.rejection}",
                request.rejection!!.contains(label),
            )
        }
    }

    @Test
    fun missingSrcIsRejectedWithReason() {
        val request = LegadoImport.parse("legado://import/bookSource")
        assertEquals(LegadoImport.Kind.BOOK, request!!.kind)
        assertNull(request.src)
        assertTrue(request.rejection!!.contains("缺少源地址"))
    }

    @Test
    fun unknownRouteIsRejected() {
        val request = LegadoImport.parse("legado://import/somethingElse?src=https://x.example/a.json")
        assertEquals(LegadoImport.Kind.UNKNOWN, request!!.kind)
        assertFalse(request.supported)
    }

    @Test
    fun nonLegadoInputIsNotTreatedAsImport() {
        assertNull(LegadoImport.parse("https://example.com/x.json"))
        assertNull(LegadoImport.parse(""))
        assertNull(LegadoImport.parse(null))
        assertNull(LegadoImport.parse("legado://other/path"))
    }

    @Test
    fun directJsonUrlDetection() {
        assertTrue(LegadoImport.isDirectJsonUrl("https://legado.aoaostar.com/sources/a.json"))
        assertTrue(LegadoImport.isDirectJsonUrl("http://x.example/a.json"))
        assertFalse("zip 是排版配置，不能当源包导入", LegadoImport.isDirectJsonUrl("https://x.example/a.zip"))
        assertFalse(LegadoImport.isDirectJsonUrl("legado://import/bookSource?src=x"))
        assertFalse(LegadoImport.isDirectJsonUrl("{\"a\":1}"))
    }
}
