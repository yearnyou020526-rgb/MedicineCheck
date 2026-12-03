package com.example.medicinecheck

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Lightweight, non-foreground, zero-polling helper service whose sole job is to receive
 * Android's official onTaskRemoved() callback when the user swipes the app away from Recents.
 *
 * On ColorOS, swiping away a task can cancel ongoing notifications without firing deleteIntent.
 * When that happens while a dose is due and unchecked, this callback schedules an independent
 * 5-second AlarmManager restore (outside the dying process) and immediately stops itself.
 */
class TaskRemovedRecoveryService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val ctx = applicationContext
        MedicineRepository.autoMarkMissedDoses(ctx)
        if (MedicineRepository.isReminderEnabled(ctx) &&
            MedicineReminderScheduler.canPostNotifications(ctx)
        ) {
            MedicineReminderScheduler.scheduleRestoreForAllDueDoses(
                ctx,
                MedicineNotificationActionReceiver.RESTORE_DELAY_MS
            )
        }
        stopSelf()
    }

    companion object {
        fun ensureArmed(context: Context) {
            if (!MedicineRepository.isReminderEnabled(context)) return
            try {
                context.startService(Intent(context, TaskRemovedRecoveryService::class.java))
            } catch (_: RuntimeException) {
                // Safe to ignore if app is in background restricted state
            }
        }
    }
}
