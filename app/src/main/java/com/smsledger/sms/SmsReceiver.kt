package com.smsledger.sms

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.smsledger.SmsLedgerApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(5107,ComponentName(context,CaptureJob::class.java))
            .setMinimumLatency(3000).setOverrideDeadline(30000).build()
        scheduler.enqueue(job,android.app.job.JobWorkItem(Intent("capture")))
    }
}

class CaptureJob : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as SmsLedgerApplication
        running = app.scope.launch {
            try {
                while (true) {
                    val item = params.dequeueWork() ?: break
                    app.catchUp()
                    params.completeWork(item)
                }
                jobFinished(params,false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { jobFinished(params,true) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
