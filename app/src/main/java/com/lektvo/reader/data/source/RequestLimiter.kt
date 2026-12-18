package com.lektvo.reader.data.source

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 抓取节流（任务 3.4，design.md D5）。
 *
 * 两层限制缺一不可：
 * - 单源串行 + 最小间隔：同一站点连续翻章时不被当成攻击，也是源自身声明的礼貌值；
 * - 全局并发上限：多源搜索时不会同时打出几十个连接。
 */
class RequestLimiter(
    private val globalConcurrency: Int = DEFAULT_CONCURRENCY,
    private val defaultIntervalMs: Long = DEFAULT_INTERVAL_MS,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {

    private val semaphore = Semaphore(globalConcurrency)
    private val lock = Mutex()
    private val nextAllowedAt = mutableMapOf<String, Long>()

    suspend fun <T> withSlot(host: String, intervalMs: Long = defaultIntervalMs, block: suspend () -> T): T {
        val wait = lock.withLock {
            val current = now()
            val next = nextAllowedAt[host] ?: 0L
            val start = maxOf(current, next)
            nextAllowedAt[host] = start + intervalMs
            start - current
        }
        if (wait > 0) withContext(dispatcher) { sleep(wait) }
        return semaphore.withPermit {
            block()
        }
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 6
        const val DEFAULT_INTERVAL_MS = 300L
    }
}
