package com.lektvo.reader.data.source

import com.lektvo.reader.data.BookFiles
import java.io.File
import java.security.MessageDigest

/**
 * 章节正文缓存（任务 6.1，design.md D3）。
 *
 * 一章一文件、文件名取章节地址的哈希：
 * - 不按序号命名，目录刷新后不会错位；
 * - 写入先落临时文件再 rename，进程被杀不会留下「半章」被当成有效缓存。
 */
open class ChapterCache(private val files: BookFiles) {

    fun key(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun file(bookId: String, url: String): File = files.chapterCacheFile(bookId, key(url))

    fun read(bookId: String, url: String): String? {
        val target = file(bookId, url)
        if (!target.isFile) return null
        return runCatching { target.readText() }.getOrNull()
    }

    fun exists(bookId: String, url: String): Boolean = file(bookId, url).isFile

    /** 原子写：独立临时文件 → rename（不先删目标文件，避免并发/崩溃窗口丢失缓存）。返回是否写成功。 */
    open fun write(bookId: String, url: String, text: String): Boolean {
        val target = file(bookId, url)
        val dir = target.parentFile ?: return false
        dir.mkdirs()
        var temp: File? = null
        return runCatching {
            temp = File.createTempFile("${target.name}.", ".tmp", dir)
            val staging = temp!!
            staging.writeText(text)
            staging.renameTo(target) || run {
                staging.copyTo(target, overwrite = true)
                staging.delete()
                true
            }
        }.onFailure {
            runCatching { temp?.delete() }
        }.getOrDefault(false)
    }

    fun remove(bookId: String, url: String): Boolean = file(bookId, url).delete()

    fun count(bookId: String): Int = files.chaptersDir(bookId).listFiles()?.count { it.isFile && it.name.endsWith(".txt") } ?: 0

    fun bytes(bookId: String): Long =
        files.chaptersDir(bookId).listFiles()?.filter { it.isFile && it.name.endsWith(".txt") }?.sumOf { it.length() } ?: 0L

    fun clear(bookId: String) {
        files.chaptersDir(bookId).deleteRecursively()
    }
}
