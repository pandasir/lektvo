package com.lektvo.reader.data.nurture

import android.app.job.JobParameters
import android.app.job.JobService
import com.lektvo.reader.LektvoApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NurtureCheckJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? LektvoApp ?: return false
        currentJob = serviceScope.launch {
            try {
                app.container.nurtureCoordinator.checkAllActive()
                jobFinished(params, false)
            } catch (_: CancellationException) {
                // Cancelled by system or user
            } catch (_: Throwable) {
                jobFinished(params, true)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        currentJob?.cancel()
        return true
    }
}
