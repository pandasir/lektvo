package com.lektvo.reader.data.nurture

import android.app.job.JobParameters
import android.app.job.JobService
import com.lektvo.reader.LektvoApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NurtureCheckJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? LektvoApp ?: return false
        currentJob?.cancel()
        currentJob = serviceScope.launch {
            try {
                app.container.nurtureCoordinator.checkAllActive()
                jobFinished(params, false)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                jobFinished(params, true)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        currentJob?.cancel()
        currentJob = null
        return true
    }

    override fun onDestroy() {
        currentJob?.cancel()
        currentJob = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
