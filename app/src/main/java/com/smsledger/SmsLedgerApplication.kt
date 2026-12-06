package com.smsledger

import android.app.Application
import com.smsledger.core.limit.limitStatus
import com.smsledger.core.sms.SmsDefaults
import com.smsledger.data.LedgerStore
import com.smsledger.data.RoomLedgerDisk
import com.smsledger.notify.LedgerNotifications
import com.smsledger.sms.SmsAccess
import com.smsledger.sms.SmsInbox
import com.smsledger.widget.WidgetSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Holds the one [LedgerStore] for the process, so it survives activity recreation. */
class SmsLedgerApplication : Application() {
    val disk by lazy { RoomLedgerDisk(this) }
    val store: LedgerStore by lazy { LedgerStore(disk) }

    suspend fun restoreEmpty(archive: org.json.JSONObject) = scanLock.withLock {
        disk.restoreEmpty(archive)
        store.reload()
    }

    /** Main-thread scope for store work started outside a screen (receiver, catch-up). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val scanLock = Mutex()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    /**
     * Catch-up scan (§2, plan T12): reads inbox messages newer than the last scan (with three days
     * of overlap for late deliveries, since ingest is idempotent) and ingests them. Also re-reads the whole inbox once
     * after a new account is confirmed as mine. Safe to call from anywhere; scans never overlap.
     */
    suspend fun catchUp() = scanLock.withLock {
        if (!store.loaded) store.load()
        if (!store.automatic || !SmsAccess.granted(this)) return@withLock
        val full = store.rescanFromMillis != null
        val since = if (full) 0L else minOf(store.lastScanMillis - OVERLAP_MS,store.retryFrom)
        val read = withContext(Dispatchers.IO) { SmsInbox.read(this@SmsLedgerApplication, since) }
        if (!store.automatic || !SmsAccess.granted(this)) return@withLock
        store.beginRetryPass()
        read.messages.chunked(250).forEach { chunk ->
            if (!store.automatic) return@withLock
            store.ingest(chunk)
            kotlinx.coroutines.yield()
        }
        store.ingestScan(emptyList(), read.newestMillis)
        if (full) store.finishRescan()
        disk.flush()
        val spent = store.spentTodayPaise
        WidgetSnapshot.publish(this, limitStatus(spent, store.limitPaise), spent, store.limitPaise)
        LedgerNotifications.postDue(this, store)
    }

    private companion object {
        const val OVERLAP_MS = SmsDefaults.CATCH_UP_OVERLAP_DAYS * 24 * 60 * 60 * 1000L
    }
}
