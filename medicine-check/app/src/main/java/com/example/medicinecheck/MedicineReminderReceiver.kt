package com.example.medicinecheck

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import android.widget.Toast
import java.util.Calendar

class MedicineReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MedicineRepository.autoMarkMissedDoses(context)
        val doseIndex = intent.getIntExtra(EXTRA_DOSE_INDEX, 1).coerceIn(1, 3)
        Log.i(TAG, "Daily reminder fired for doseIndex=$doseIndex")

        if (MedicineReminderScheduler.shouldShowReminderForDose(context, doseIndex, requireTimeReached = false)) {
            val tasks = MedicineRepository.getCurrentReminderTasks(context, doseIndex)
            val silent = MedicineRepository.isSilentPersistentOnly(context)
            MedicineReminderScheduler.showReminder(context, doseIndex, tasks, silent = silent)
        }
        // Always renew tomorrow's daily alarm without disturbing any active restore alarms
        MedicineReminderScheduler.scheduleDailyAlarmsOnly(context)
        WidgetUpdateHelper.refreshWidgetsOnly(context)
    }

    companion object {
        private const val TAG = "MedicineReminder"
        const val ACTION_REMINDER = "com.example.medicinecheck.ACTION_REMINDER"
        const val EXTRA_DOSE_INDEX = "com.example.medicinecheck.EXTRA_REMINDER_DOSE_INDEX"
    }
}

class MedicineMissedReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MedicineRepository.autoMarkMissedDoses(context)
        val doseIndex = intent.getIntExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, 1)
            .coerceIn(1, 3)

        if (MedicineRepository.getMissedReminderDelayMinutes(context) > 0 &&
            MedicineReminderScheduler.shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)
        ) {
            val tasks = MedicineRepository.getCurrentReminderTasks(context, doseIndex)
            val silent = MedicineRepository.isSilentPersistentOnly(context)
            MedicineReminderScheduler.showReminder(context, doseIndex, tasks, silent = silent)
        }
        WidgetUpdateHelper.refreshWidgetsOnly(context)
    }
}

class MedicineNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val doseIndex = intent.getIntExtra(
            MedicineReminderReceiver.EXTRA_DOSE_INDEX,
            MedicineRepository.getCurrentDoseIndex(context)
        ).coerceIn(1, 3)

        when (intent.action) {
            ACTION_MARK_FROM_NOTIFICATION -> {
                val time = WidgetUpdateHelper.performUnifiedCheckIn(context, doseIndex)
                val msg = if (time != null) "已打卡 $time" else "已打卡"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }

            ACTION_NOTIFICATION_DISMISSED -> {
                Log.i(TAG, "Notification dismissed for doseIndex=$doseIndex")
                if (MedicineReminderScheduler.shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)) {
                    MedicineReminderScheduler.scheduleSilentRestore(context, doseIndex, RESTORE_DELAY_MS)
                }
            }

            ACTION_RESTORE_NOTIFICATION -> {
                Log.i(TAG, "Restore alarm fired for doseIndex=$doseIndex")
                if (MedicineReminderScheduler.shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)) {
                    val tasks = MedicineRepository.getCurrentReminderTasks(context, doseIndex)
                    MedicineReminderScheduler.showReminder(context, doseIndex, tasks, silent = true)
                }
            }

            ACTION_GUARD_CHECK -> {
                if (MedicineReminderScheduler.shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)) {
                    if (!MedicineReminderScheduler.isNotificationActiveForDose(context, doseIndex)) {
                        Log.i(TAG, "Guard detected notification cleared by ColorOS onUidGone, restoring dose=$doseIndex")
                        val tasks = MedicineRepository.getCurrentReminderTasks(context, doseIndex)
                        MedicineReminderScheduler.showReminder(context, doseIndex, tasks, silent = true)
                    } else {
                        MedicineReminderScheduler.scheduleNextGuardCheck(context, doseIndex)
                    }
                } else {
                    MedicineReminderScheduler.cancelGuardCheck(context, doseIndex)
                }
            }
        }
    }

    companion object {
        private const val TAG = "MedicineNotifAction"
        const val ACTION_MARK_FROM_NOTIFICATION = "com.example.medicinecheck.ACTION_MARK_FROM_NOTIFICATION"
        const val ACTION_NOTIFICATION_DISMISSED = "com.example.medicinecheck.ACTION_NOTIFICATION_DISMISSED"
        const val ACTION_RESTORE_NOTIFICATION = "com.example.medicinecheck.ACTION_RESTORE_NOTIFICATION"
        const val ACTION_GUARD_CHECK = "com.example.medicinecheck.ACTION_GUARD_CHECK"
        const val RESTORE_DELAY_MS = 5_000L
        const val GUARD_INTERVAL_MS = 10 * 60_000L
    }
}

object MedicineReminderScheduler {
    private const val TAG = "MedicineScheduler"
    private const val CHANNEL_ALERT_ID = "medicine_reminders_alert_v4"
    private const val CHANNEL_ALERT_NAME = "到点服药提醒（响一次）"
    private const val CHANNEL_QUIET_ID = "medicine_reminders_quiet_v4"
    private const val CHANNEL_QUIET_NAME = "未打卡安静常驻通知"
    private const val REQUEST_CODE_BASE = 50_000
    private const val MISSED_REQUEST_CODE_BASE = 60_000
    private const val ACTION_MARK_CODE_BASE = 81_000
    private const val ACTION_DISMISS_CODE_BASE = 83_000
    private const val ACTION_RESTORE_CODE_BASE = 84_000
    private const val ACTION_GUARD_CODE_BASE = 85_000

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        return alarmManager.canScheduleExactAlarms()
    }

    /**
     * Unified gate before posting or restoring any notification:
     * 1. Reminders enabled
     * 2. Notification permission granted
     * 3. Scheduled time reached (when requireTimeReached = true)
     * 4. Today's dose for this slot is still unchecked
     */
    fun shouldShowReminderForDose(
        context: Context,
        doseIndex: Int,
        requireTimeReached: Boolean
    ): Boolean {
        MedicineRepository.autoMarkMissedDoses(context)
        if (!MedicineRepository.isReminderEnabled(context)) return false
        if (!canPostNotifications(context)) return false

        val tasks = MedicineRepository.getCurrentReminderTasks(context, doseIndex)
        if (tasks.isEmpty()) return false

        if (requireTimeReached) {
            val doseTime = MedicineRepository.getDoseTimes(context)
                .firstOrNull { it.doseIndex == doseIndex } ?: return false
            val now = Calendar.getInstance()
            val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            if (nowMinutes < doseTime.minutesOfDay) return false
        }
        return true
    }

    fun scheduleAllIfEnabled(context: Context) {
        MedicineRepository.autoMarkMissedDoses(context)
        if (!MedicineRepository.isReminderEnabled(context)) {
            cancelAll(context)
            return
        }
        if (!canPostNotifications(context)) return

        createNotificationChannels(context)
        scheduleDailyAlarmsOnly(context)
    }

    /**
     * Schedules ONLY daily reminder & missed-reminder alarms.
     * Deliberately does NOT cancel active 5-second restore alarms so they never interfere.
     */
    fun scheduleDailyAlarmsOnly(context: Context) {
        if (!MedicineRepository.isReminderEnabled(context) || !canPostNotifications(context)) return
        createNotificationChannels(context)

        val alarmManager = context.getSystemService(AlarmManager::class.java)
        for (doseIndex in 1..3) {
            alarmManager.cancel(reminderPendingIntent(context, doseIndex))
            alarmManager.cancel(missedReminderPendingIntent(context, doseIndex))
        }

        MedicineRepository.getReminderTimes(context).forEach { doseTime ->
            val triggerAtMillis = nextTriggerMillis(doseTime)
            val pendingIntent = reminderPendingIntent(context, doseTime.doseIndex)
            scheduleReliableExact(context, alarmManager, triggerAtMillis, pendingIntent)
            Log.i(TAG, "Scheduled daily alarm dose=${doseTime.doseIndex} at ${doseTime.time} (ts=$triggerAtMillis)")
        }
        scheduleMissedRemindersForPendingToday(context)
    }

    fun cancelAll(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        for (doseIndex in 1..3) {
            alarmManager.cancel(reminderPendingIntent(context, doseIndex))
            alarmManager.cancel(missedReminderPendingIntent(context, doseIndex))
            alarmManager.cancel(restorePendingIntent(context, doseIndex))
            alarmManager.cancel(guardPendingIntent(context, doseIndex))
        }
        cancelAllNotifications(context)
    }

    fun isNotificationActiveForDose(context: Context, doseIndex: Int): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val expectedId = REQUEST_CODE_BASE + doseIndex
        return manager.activeNotifications.any { it.id == expectedId }
    }

    fun scheduleNextGuardCheck(context: Context, doseIndex: Int) {
        if (!shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)) {
            cancelGuardCheck(context, doseIndex)
            return
        }
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val triggerAtMillis = System.currentTimeMillis() + MedicineNotificationActionReceiver.GUARD_INTERVAL_MS
        scheduleReliableExact(context, alarmManager, triggerAtMillis, guardPendingIntent(context, doseIndex))
    }

    fun cancelGuardCheck(context: Context, doseIndex: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        alarmManager.cancel(guardPendingIntent(context, doseIndex))
    }

    fun scheduleSilentRestore(context: Context, doseIndex: Int, delayMs: Long) {
        if (!canPostNotifications(context)) return
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val triggerAtMillis = System.currentTimeMillis() + delayMs
        scheduleReliableExact(context, alarmManager, triggerAtMillis, restorePendingIntent(context, doseIndex))
        Log.i(TAG, "Scheduled one-shot silent restore for dose=$doseIndex in ${delayMs}ms")
    }

    fun scheduleRestoreForAllDueDoses(context: Context, delayMs: Long) {
        MedicineRepository.getReminderTimes(context).forEach { doseTime ->
            if (shouldShowReminderForDose(context, doseTime.doseIndex, requireTimeReached = true)) {
                scheduleSilentRestore(context, doseTime.doseIndex, delayMs)
            }
        }
    }

    fun cancelRestoreAlarm(context: Context, doseIndex: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        alarmManager.cancel(restorePendingIntent(context, doseIndex))
    }

    fun cancelNotificationForDose(context: Context, doseIndex: Int) {
        cancelRestoreAlarm(context, doseIndex)
        cancelGuardCheck(context, doseIndex)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(REQUEST_CODE_BASE + doseIndex)
        manager.cancel(MISSED_REQUEST_CODE_BASE + doseIndex)
    }

    fun cancelAllNotifications(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        for (doseIndex in 1..3) {
            cancelRestoreAlarm(context, doseIndex)
            cancelGuardCheck(context, doseIndex)
            manager.cancel(REQUEST_CODE_BASE + doseIndex)
            manager.cancel(MISSED_REQUEST_CODE_BASE + doseIndex)
        }
    }

    fun syncNotificationsWithState(context: Context) {
        for (doseIndex in 1..3) {
            if (MedicineRepository.getCurrentReminderTasks(context, doseIndex).isEmpty()) {
                cancelNotificationForDose(context, doseIndex)
            }
        }
    }

    fun restorePendingNotificationSilently(context: Context) {
        MedicineRepository.autoMarkMissedDoses(context)
        if (!MedicineRepository.isReminderEnabled(context) || !canPostNotifications(context)) return
        MedicineRepository.getReminderTimes(context).forEach { doseTime ->
            if (shouldShowReminderForDose(context, doseTime.doseIndex, requireTimeReached = true)) {
                val tasks = MedicineRepository.getCurrentReminderTasks(context, doseTime.doseIndex)
                showReminder(context, doseTime.doseIndex, tasks, silent = true)
            }
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun showReminder(
        context: Context,
        doseIndex: Int,
        tasks: List<MedicineTask>,
        silent: Boolean = false
    ) {
        if (!canPostNotifications(context)) return
        createNotificationChannels(context)
        val lines = tasks.take(MedicineRepository.MAX_MEDICINES).joinToString(" · ") {
            it.medicine.displayText().ifBlank { context.getString(R.string.medicine_not_set) }
        }
        val doseTime = MedicineRepository.getDoseTimes(context)
            .firstOrNull { it.doseIndex == doseIndex }?.time.orEmpty()
        val title = if (doseTime.isNotBlank()) "该吃药了 · $doseTime" else "该吃药了"
        val baseContent = if (lines.isBlank()) "点右侧「已吃」即可完成打卡" else lines
        val content = appendLowStockHint(context, baseContent, tasks.map { it.medicine })
        postPersistentReminder(
            context = context,
            notificationId = REQUEST_CODE_BASE + doseIndex,
            doseIndex = doseIndex,
            title = title,
            content = content,
            silent = silent
        )
    }

    fun showTestReminder(context: Context): Boolean {
        if (!canPostNotifications(context)) return false
        createNotificationChannels(context)
        val target = MedicineRepository.getCurrentTarget(context)
        val tasks = MedicineRepository.getSlotTasks(context, target.dateKey, target.doseIndex)
        val lines = tasks.take(MedicineRepository.MAX_MEDICINES).joinToString(" · ") {
            it.medicine.displayText().ifBlank { context.getString(R.string.medicine_not_set) }
        }
        val baseContent = if (lines.isBlank()) "点右侧大按钮直接打卡；未打卡划掉后 5 秒静默回来" else lines
        val content = appendLowStockHint(context, baseContent, tasks.map { it.medicine })
        val silent = MedicineRepository.isSilentPersistentOnly(context)
        postPersistentReminder(
            context = context,
            notificationId = REQUEST_CODE_BASE + target.doseIndex,
            doseIndex = target.doseIndex,
            title = "该吃药了 · ${target.time}",
            content = content,
            silent = silent
        )
        return true
    }

    private fun appendLowStockHint(
        context: Context,
        baseContent: String,
        slotMedicines: List<MedicineItem>
    ): String {
        val lowFromSlot = slotMedicines.filter { med ->
            if (med.stockCount < 0) return@filter false
            val perDay = MedicineRepository.getDailySlotCountForMedicine(context, med.id).coerceAtLeast(1)
            med.stockCount <= perDay * 3
        }
        val lowList = if (lowFromSlot.isNotEmpty()) {
            lowFromSlot
        } else {
            MedicineRepository.getLowStockMedicines(context, daysThreshold = 3)
        }
        val med = lowList.firstOrNull() ?: return baseContent
        val days = MedicineRepository.getRemainingDays(context, med) ?: return baseContent
        val name = med.name.ifBlank { "药品" }
        val note = when {
            med.stockCount == 0 -> "${name}已吃完，该买药了"
            days <= 0 -> "${name}不足1天，该买药了"
            else -> "${name}仅剩${days}天量，记得买药"
        }
        return "$baseContent\n$note"
    }

    private fun postPersistentReminder(
        context: Context,
        notificationId: Int,
        doseIndex: Int,
        title: String,
        content: String,
        silent: Boolean
    ) {
        val channelId = if (silent) CHANNEL_QUIET_ID else CHANNEL_ALERT_ID
        val customViews = RemoteViews(context.packageName, R.layout.notification_medicine_reminder).apply {
            setTextViewText(R.id.notif_title, title)
            setTextViewText(R.id.notif_content, content)
            setOnClickPendingIntent(R.id.notif_mark_button, markActionPendingIntent(context, doseIndex))
        }

        // Note: Do NOT force FLAG_ONGOING_EVENT manually — on ColorOS, system task cleanup
        // treats manual FLAG_ONGOING_EVENT from non-foreground apps as stale service residue and
        // strips them. Using setOngoing(true) + standard NotificationManager posting + independent
        // 5s restore handles both clear-all protection and process-death survival cleanly.
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_tile_pill)
            .setContentTitle(title)
            .setContentText(content)
            .setCustomContentView(customViews)
            .setCustomBigContentView(customViews)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setContentIntent(openAppIntent(context))
            .setDeleteIntent(dismissedPendingIntent(context, doseIndex))
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        val notification = builder.build()
        context.getSystemService(NotificationManager::class.java)
            .notify(notificationId, notification)

        // Arm low-frequency (10 min) self-heal check only while unchecked, to recover from ColorOS onUidGone clear-all
        if (shouldShowReminderForDose(context, doseIndex, requireTimeReached = true)) {
            scheduleNextGuardCheck(context, doseIndex)
        }
    }

    private fun scheduleMissedRemindersForPendingToday(context: Context) {
        val delayMinutes = MedicineRepository.getMissedReminderDelayMinutes(context)
        if (delayMinutes <= 0) return

        val now = Calendar.getInstance()
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        MedicineRepository.getReminderTimes(context).forEach { doseTime ->
            if (MedicineRepository.getCurrentReminderTasks(context, doseTime.doseIndex).isEmpty()) {
                return@forEach
            }

            val triggerAtMillis = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, doseTime.hour)
                set(Calendar.MINUTE, doseTime.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.MINUTE, delayMinutes)
            }.timeInMillis
            if (triggerAtMillis <= now.timeInMillis) return@forEach

            scheduleReliableExact(
                context,
                alarmManager,
                triggerAtMillis,
                missedReminderPendingIntent(context, doseTime.doseIndex)
            )
        }
    }

    /**
     * Uses setAlarmClock first because ColorOS 17 forces setExactAndAllowWhileIdle into a
     * +1h inexact alignment window (windowLength=3600000ms), whereas setAlarmClock keeps
     * window=0 and wakes reliably from deep idle / Doze.
     */
    private fun scheduleReliableExact(
        context: Context,
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, openAppIntent(context)),
                pendingIntent
            )
            return
        } catch (_: SecurityException) {
            // Fall through to exact fallback
        } catch (_: RuntimeException) {
            // Fall through to exact fallback
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            scheduleInexact(alarmManager, triggerAtMillis, pendingIntent)
        } catch (_: RuntimeException) {
            scheduleInexact(alarmManager, triggerAtMillis, pendingIntent)
        }
    }

    private fun scheduleInexact(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        } else {
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    private fun nextTriggerMillis(doseTime: DoseTime): Long {
        val now = Calendar.getInstance()
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, doseTime.hour)
            set(Calendar.MINUTE, doseTime.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }.timeInMillis
    }

    private fun reminderPendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineReminderReceiver::class.java).apply {
            action = MedicineReminderReceiver.ACTION_REMINDER
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun missedReminderPendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineMissedReminderReceiver::class.java).apply {
            action = "com.example.medicinecheck.ACTION_MISSED_REMINDER"
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            MISSED_REQUEST_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun markActionPendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineNotificationActionReceiver::class.java).apply {
            action = MedicineNotificationActionReceiver.ACTION_MARK_FROM_NOTIFICATION
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            ACTION_MARK_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dismissedPendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineNotificationActionReceiver::class.java).apply {
            action = MedicineNotificationActionReceiver.ACTION_NOTIFICATION_DISMISSED
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            ACTION_DISMISS_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun restorePendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineNotificationActionReceiver::class.java).apply {
            action = MedicineNotificationActionReceiver.ACTION_RESTORE_NOTIFICATION
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            ACTION_RESTORE_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun guardPendingIntent(context: Context, doseIndex: Int): PendingIntent {
        val intent = Intent(context, MedicineNotificationActionReceiver::class.java).apply {
            action = MedicineNotificationActionReceiver.ACTION_GUARD_CHECK
            putExtra(MedicineReminderReceiver.EXTRA_DOSE_INDEX, doseIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            ACTION_GUARD_CODE_BASE + doseIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE_BASE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)

        if (manager.getNotificationChannel(CHANNEL_ALERT_ID) == null) {
            val alertChannel = NotificationChannel(
                CHANNEL_ALERT_ID,
                CHANNEL_ALERT_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "到点弹出横幅并轻响一次，常驻通知栏直到打卡"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableVibration(true)
            }
            manager.createNotificationChannel(alertChannel)
        }

        // IMPORTANCE_DEFAULT (not IMPORTANCE_LOW) with null sound & no vibration:
        // stays completely silent while avoiding ColorOS mUnimportant=true folding!
        if (manager.getNotificationChannel(CHANNEL_QUIET_ID) == null) {
            val quietChannel = NotificationChannel(
                CHANNEL_QUIET_ID,
                CHANNEL_QUIET_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "不响铃不震动，但在通知栏与锁屏清晰常驻直到打卡"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(quietChannel)
        }
    }
}
