package com.lektvo.reader.data.source

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * 任务 9.1：真实站点全链路冒烟。
 *
 * 默认跳过（真实站点会腐烂、也会拖慢 CI）。本地跑：
 * ```
 * LEKTVO_LIVE_SOURCE_JSON=/path/to/one-source.json \
 * LEKTVO_LIVE_KEYWORD=斗破 \
 * ./gradlew :app:testDebugUnitTest --tests "*LiveSourceSmokeTest" --rerun-tasks -i
 * ```
 * 文件内容需是一个书源对象（或只含一个书源的数组）。
 * 结果（各阶段成功/失败）打印到测试输出，并记入 docs/legado-sources.md。
 */
class LiveSourceSmokeTest {

    @Test
    fun liveFourStages() = runTest {
        val path = System.getenv("LEKTVO_LIVE_SOURCE_JSON")
        Assume.assumeTrue("未提供真实源，跳过", !path.isNullOrBlank())
        val file = File(path)
        Assume.assumeTrue("源文件不存在：$path", file.exists())
        val keyword = System.getenv("LEKTVO_LIVE_KEYWORD") ?: "斗破"

        val text = file.readText().trim().let { if (it.startsWith("[")) it else "[$it]" }
        val dto = SourceJson.json.decodeFromString(ListSerializer(SourceJson.Dto.serializer()), text).first()
        val classified = SourceJson.classify(dto)
        assertTrue("该源不可用：$classified", classified is SourceJson.Classified.Book)
        val source = (classified as SourceJson.Classified.Book).source

        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 400)))
        val report = mutableListOf<String>()

        val search = runCatching { engine.search(source, keyword) }
        report += "搜索：${search.fold({ "${it.size} 条" }, { "失败 ${FailureMessages.describe(it)}" })}"
        val books = search.getOrDefault(emptyList())
        if (books.isNotEmpty()) {
            val info = runCatching { engine.bookInfo(source, books[0].bookUrl) }
            report += "详情：${info.fold({ it.name }, { "失败 ${FailureMessages.describe(it)}" })}"
            val toc = runCatching { engine.toc(source, books[0].bookUrl) }
            report += "目录：${toc.fold({ "${it.chapters.size} 章" }, { "失败 ${FailureMessages.describe(it)}" })}"
            toc.getOrNull()?.chapters?.take(1)?.forEach { chapter ->
                val content = runCatching { engine.content(source, chapter.url) }
                report += "正文：${content.fold({ "${it.length} 字" }, { "失败 ${FailureMessages.describe(it)}" })}"
            }
        }

        println("真实源《${source.name}》关键词《$keyword》结果：")
        report.forEach { println("  $it") }
        assertTrue("搜索阶段必须至少返回 1 条，实际：$report", books.isNotEmpty())
    }
}
