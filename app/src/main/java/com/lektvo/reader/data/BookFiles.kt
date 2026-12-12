package com.lektvo.reader.data

import android.content.Context
import java.io.File

/**
 * 私有存储布局（见 design.md D2 / D8）：
 *
 * files/books/{bookId}/source.txt   入库后的原始字节（未转码）
 * files/books/{bookId}/chapters/    网络书的章节缓存，文件名是章节地址的哈希（见 design.md D3）
 * files/books/.staging/{uuid}/      导入中间态，只有提交后才 rename 成正式目录
 */
class BookFiles(private val context: Context) {

    val booksRoot: File
        get() = File(context.filesDir, "books")

    val stagingRoot: File
        get() = File(booksRoot, ".staging")

    fun bookDir(bookId: String): File = File(booksRoot, bookId)

    fun sourceFile(bookId: String): File = File(bookDir(bookId), "source.txt")

    /** 书籍封面缓存（网络书下载后落盘，或本地书用户自选封面；随 [deleteBook] 一并清理）。 */
    fun coverFile(bookId: String): File = File(bookDir(bookId), "cover.img")

    fun chaptersDir(bookId: String): File = File(bookDir(bookId), "chapters")

    /** 章节缓存文件：按地址哈希命名，与章节序号无关，目录刷新后不会错位。 */
    fun chapterCacheFile(bookId: String, key: String): File =
        File(chaptersDir(bookId), "$key.txt")

    fun stagingDir(stagingId: String): File = File(stagingRoot, stagingId)

    fun newStagingDir(stagingId: String): File = stagingDir(stagingId).apply {
        deleteRecursively()
        mkdirs()
    }

    fun stagingSourceFile(stagingId: String, fileName: String): File =
        File(newStagingDir(stagingId), fileName)

    fun ensureRoots() {
        booksRoot.mkdirs()
        stagingRoot.mkdirs()
    }

    fun clearStaging() {
        stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
    }

    /**
     * 把 staging 目录整体改名为正式目录。rename 在同一文件系统内是原子的，因此不存在
     * 「文件已在、索引未写」的中间态。
     */
    fun commitStaging(stagingId: String, bookId: String): File {
        val target = bookDir(bookId).apply { deleteRecursively() }
        val staging = File(stagingRoot, stagingId)
        staging.parentFile?.mkdirs()
        if (!staging.renameTo(target)) {
            // 极少数机型上跨目录 rename 失败，退化为「拷过去再删」
            staging.copyRecursively(target, overwrite = true)
            staging.deleteRecursively()
        }
        return target
    }

    fun deleteBook(bookId: String): Boolean = bookDir(bookId).deleteRecursively()

    /** 书库占用（不含 staging），供设置页展示。 */
    fun storageBytes(): Long = booksRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun freeBytes(): Long = context.filesDir.usableSpace
}
