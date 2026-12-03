package com.example.medicinecheck

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

object WidgetUpdateHelper {

    /**
     * Single unified check-in entry point shared by:
     * 1. Notification "已吃" button
     * 2. 2x2 Home Screen Widget
     * 3. MainActivity primary check-in button
     *
     * Guarantees identical state across all 3 surfaces:
     * - Persists check-in + exact HH:mm timestamp
     * - Cancels persistent notification & any pending one-shot 5s restore
     * - Immediately refreshes all widgets & schedules
     */
    fun performUnifiedCheckIn(context: Context, doseIndex: Int? = null): String? {
        MedicineRepository.autoMarkMissedDoses(context)
        val target = MedicineRepository.getCurrentTarget(context)
        val resolvedDoseIndex = doseIndex ?: target.doseIndex
        val dateKey = target.dateKey

        MedicineRepository.markDoseChecked(context, dateKey, resolvedDoseIndex)
        MedicineReminderScheduler.cancelNotificationForDose(context, resolvedDoseIndex)
        updateAllWidgets(context)
        return MedicineRepository.getSlotCompletedTime(context, dateKey, resolvedDoseIndex)
    }

    fun refreshWidgetsOnly(context: Context) {
        MedicineRepository.autoMarkMissedDoses(context)
        MedicineCardWidgetProvider.updateCardWidgets(context)
        MidnightUpdateScheduler.scheduleNext(context)
        MedicineReminderScheduler.syncNotificationsWithState(context)
    }

    fun updateAllWidgets(context: Context) {
        MedicineRepository.autoMarkMissedDoses(context)
        MedicineCardWidgetProvider.updateCardWidgets(context)
        MidnightUpdateScheduler.scheduleNext(context)
        MedicineReminderScheduler.scheduleAllIfEnabled(context)
        MedicineReminderScheduler.syncNotificationsWithState(context)
    }

    fun hasAnyWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val cardWidgetIds = manager.getAppWidgetIds(
            ComponentName(context, MedicineCardWidgetProvider::class.java)
        )
        return cardWidgetIds.isNotEmpty()
    }
}
