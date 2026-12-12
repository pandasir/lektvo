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

    /** 原子写：临时文件 → rename。返回是否写成功。 */
    open fun write(bookId: String, url: String, text: String): Boolean {
        val target = file(bookId, url)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        return runCatching {
            temp.writeText(text)
            if (target.exists()) target.delete()
            temp.renameTo(target) || run {
                temp.copyTo(target, overwrite = true)
                temp.delete()
                true
            }
        }.getOrDefault(false)
    }

    fun remove(bookId: String, url: String): Boolean = file(bookId, url).delete()

    fun count(bookId: String): Int = files.chaptersDir(bookId).listFiles()?.count { it.isFile && it.name.endsWith(".txt") } ?: 0

    fun bytes(bookId: String): Long =
        files.chaptersDir(bookId).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    fun clear(bookId: String) {
        files.chaptersDir(bookId).deleteRecursively()
    }
}
