package com.lektvo.reader

import android.app.Application
import java.util.concurrent.Executors

class LektvoApp : Application() {

    lateinit var container: AppContainer
        private set

    /**
     * 内存压力回调：把可重建的缓存（封面位图）先交出去。
     * 后台时系统本来就会回收窗口缓冲，这里主要处理「前台但整机吃紧」的场景。
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) container.trimMemory()
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 进程上次被杀时可能留下未提交的 staging 目录（见 design.md D8）；执行完立即回收单线程执行器
        val cleanupExecutor = Executors.newSingleThreadExecutor()
        cleanupExecutor.execute { container.cleanupStaging() }
        cleanupExecutor.shutdown()
    }
}
