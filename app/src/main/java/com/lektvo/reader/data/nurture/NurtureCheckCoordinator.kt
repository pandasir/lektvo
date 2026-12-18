package com.lektvo.reader.data.nurture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lektvo.reader.MainActivity
import com.lektvo.reader.R
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.SerialNurtureRepository
import com.lektvo.reader.data.source.BookCacheManager
import com.lektvo.reader.data.source.SourceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface NurtureNotifier {
    fun canNotify(): Boolean
    fun notifyReached(bookId: String, bookTitle: String, planRound: Int, accumulatedChapters: Int): Boolean
    fun cancelForBook(bookId: String)
}

interface NurtureScheduler {
    fun schedulePeriodicCheck(intervalHours: Long = 12L)
    fun cancelPeriodicCheck()
    fun isScheduled(): Boolean
}

class AndroidNurtureNotifier(private val context: Context) : NurtureNotifier {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return manager.areNotificationsEnabled()
    }

    override fun notifyReached(bookId: String, bookTitle: String, planRound: Int, accumulatedChapters: Int): Boolean {
        if (!canNotify()) return false
        ensureChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NURTURE_BOOK_ID, bookId)
        }
        val pending = PendingIntent.getActivity(
            context,
            bookId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("《$bookTitle》已养好")
            .setContentText("已攒 $accumulatedChapters 章，可以续读或回顾前情。")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(tagFor(bookId), NOTIFICATION_ID, notification)
        return true
    }

    override fun cancelForBook(bookId: String) {
        manager.cancel(tagFor(bookId), NOTIFICATION_ID)
    }

    private fun ensureChannel() {
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "养书达标提醒", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private fun tagFor(bookId: String): String = "nurture:$bookId"

    companion object {
        const val EXTRA_NURTURE_BOOK_ID = "com.lektvo.reader.extra.NURTURE_BOOK_ID"
        private const val CHANNEL_ID = "nurture_reached"
        private const val NOTIFICATION_ID = 3001
    }
}

class AndroidNurtureScheduler(private val context: Context) : NurtureScheduler {
    private val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler

    override fun schedulePeriodicCheck(intervalHours: Long) {
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, NurtureCheckJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.HOURS.toMillis(intervalHours.coerceAtLeast(1L)))
            .build()
        scheduler.schedule(info)
    }

    override fun cancelPeriodicCheck() {
        scheduler.cancel(JOB_ID)
    }

    override fun isScheduled(): Boolean = scheduler.allPendingJobs.any { it.id == JOB_ID }

    private companion object {
        const val JOB_ID = 3001
    }
}

enum class CheckOutcome {
    UPDATED,
    REACHED_NOTIFIED,
    REACHED_SILENT,
    SOURCE_DISABLED,
    FAILED,
    SKIPPED,
}

class NurtureCheckCoordinator(
    private val books: BookRepository,
    private val sources: SourceRepository,
    private val cacheManager: BookCacheManager,
    private val nurture: SerialNurtureRepository,
    private val notifier: NurtureNotifier,
    private val scheduler: NurtureScheduler,
) {
    private val inFlightJobs = ConcurrentHashMap<String, Job>()
    private val checkLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun checkBook(bookId: String, now: Long = System.currentTimeMillis()): CheckOutcome {
        val lock = checkLocks.computeIfAbsent(bookId) { Mutex() }
        return lock.withLock {
            val book = books.find(bookId) ?: return@withLock CheckOutcome.SKIPPED
            val plan = nurture.latestPlan(bookId) ?: return@withLock CheckOutcome.SKIPPED
            if (!plan.isActiveOrReached) return@withLock CheckOutcome.SKIPPED

            val sourceId = book.sourceId
            val source = sourceId?.let { sources.bookSource(it) }
            if (source == null || !source.enabled) {
                nurture.recordTocCheckFailure(bookId, "书源已停用或不存在", now = now)
                return@withLock CheckOutcome.SOURCE_DISABLED
            }

            try {
                coroutineScope {
                    val job = launch { cacheManager.refreshToc(bookId) }
                    inFlightJobs[bookId] = job
                    try {
                        job.join()
                    } finally {
                        inFlightJobs.remove(bookId, job)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@withLock CheckOutcome.FAILED
            }

            // Re-check book wasn't deleted while refreshing
            if (books.find(bookId) == null) return@withLock CheckOutcome.SKIPPED
            val updated = nurture.latestPlan(bookId) ?: return@withLock CheckOutcome.SKIPPED
            if (updated.isReached) {
                if (updated.reminderEnabled && updated.notifiedAt == null &&
                    notifier.canNotify() && nurture.markNotified(bookId, updated.planRound, now)
                ) {
                    notifier.notifyReached(bookId, book.title, updated.planRound, updated.accumulatedChapters)
                    return@withLock CheckOutcome.REACHED_NOTIFIED
                }
                return@withLock CheckOutcome.REACHED_SILENT
            }
            CheckOutcome.UPDATED
        }
    }

    suspend fun checkAllActive(now: Long = System.currentTimeMillis()): Map<String, CheckOutcome> {
        val active = nurture.activePlans()
        if (active.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, CheckOutcome>()
        for (plan in active) {
            results[plan.bookId] = checkBook(plan.bookId, now)
        }
        return results
    }

    fun setScheduledCheckEnabled(enabled: Boolean) {
        if (enabled) scheduler.schedulePeriodicCheck() else scheduler.cancelPeriodicCheck()
    }

    suspend fun onBookDeleted(bookId: String) {
        inFlightJobs.remove(bookId)?.cancel()
        notifier.cancelForBook(bookId)
        nurture.deleteByBook(bookId)
        if (nurture.activePlans().isEmpty()) {
            scheduler.cancelPeriodicCheck()
        }
    }
}
