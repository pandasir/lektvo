package com.lektvo.reader

import android.content.Context
import androidx.room.Room
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.LocalTxtSource
import com.lektvo.reader.data.SettingsStore
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.TxtImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 手写依赖容器（见 design.md D1）。单模块 + 15 个对象左右，不值得为它引入 Hilt。
 */
class AppContainer(val appContext: Context) {

    /** 生命周期长于单个 ViewModel 的作用域：退出界面时的最后一次落库用它。 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val files: BookFiles by lazy { BookFiles(appContext).also { it.ensureRoots() } }

    val database: LektvoDatabase by lazy {
        Room.databaseBuilder(appContext, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
    }

    val books: BookRepository by lazy { BookRepository(database, files) }

    val importer: TxtImporter by lazy { TxtImporter(files, books) }

    val settings: SettingsStore by lazy { SettingsStore(appContext) }

    val contentSource: LocalTxtSource by lazy { LocalTxtSource(files, books) }

    fun cleanupStaging() {
        files.clearStaging()
    }
}
