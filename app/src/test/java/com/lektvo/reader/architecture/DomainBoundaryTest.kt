package com.lektvo.reader.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * design.md D1 的依赖纪律：domain 层不得依赖 UI 框架与 Room。
 *
 * 单元测试的工作目录是模块目录（app/），因此这里用相对路径定位源码。
 */
class DomainBoundaryTest {

    private val sourceRoot = File("src/main/java")

    private val forbiddenImports = listOf(
        "androidx.compose",
        "androidx.room",
        "androidx.datastore",
        "androidx.navigation",
        "androidx.activity",
    )

    @Test
    fun domainSourcesExist() {
        assertTrue(
            "未找到 domain 源码目录：${sourceRoot.absolutePath}",
            domainFiles().isNotEmpty(),
        )
    }

    @Test
    fun domainDoesNotImportUiOrPersistenceFrameworks() {
        val violations = mutableListOf<String>()
        domainFiles().forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("import ")) return@forEachIndexed
                forbiddenImports.firstOrNull { trimmed.contains(it) }?.let { hit ->
                    violations += "${file.path}:${index + 1}  ->  $hit"
                }
            }
        }
        assertTrue(
            "domain 层出现越界依赖：\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    private fun domainFiles(): List<File> {
        if (!sourceRoot.exists()) return emptyList()
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.path.replace(File.separatorChar, '/').contains("/domain/") }
            .toList()
    }
}
