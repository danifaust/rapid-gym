package br.com.treino.importexport.backup

import android.app.job.JobParameters
import android.app.job.JobService
import br.com.treino.TreinoApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutomaticBackupJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val occurrence = BackupSchedule.entries.firstOrNull { it.jobId == params.jobId } ?: return false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val retry = (application as TreinoApplication).container.automaticBackups.run(occurrence)
            running.remove(params.jobId)
            jobFinished(params, retry)
        }
        running.put(params.jobId, job)?.cancel()
        job.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
