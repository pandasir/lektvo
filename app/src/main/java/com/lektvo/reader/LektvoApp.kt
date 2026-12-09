package com.lektvo.reader

import android.app.Application
import java.util.concurrent.Executors

class LektvoApp : Application() {

    lateinit var container: AppContainer
        private set

    private val background = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 进程上次被杀时可能留下未提交的 staging 目录（见 design.md D8）
        background.execute { container.cleanupStaging() }
    }
}
