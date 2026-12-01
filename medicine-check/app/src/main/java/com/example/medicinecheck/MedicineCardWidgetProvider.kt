package com.example.medicinecheck

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews

class MedicineCardWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == MedicineWidgetProvider.ACTION_MARK_TODAY) {
            WidgetUpdateHelper.performUnifiedCheckIn(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetUpdateHelper.updateAllWidgets(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        MidnightUpdateScheduler.scheduleNext(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        MidnightUpdateScheduler.scheduleNext(context)
    }

    companion object {
        fun updateAllCardWidgets(context: Context) {
            WidgetUpdateHelper.updateAllWidgets(context)
        }

        fun updateCardWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val widgetIds = manager.getAppWidgetIds(
                ComponentName(context, MedicineCardWidgetProvider::class.java)
            )
            widgetIds.forEach { widgetId ->
                updateCardWidget(context, manager, widgetId)
            }
        }

        private fun updateCardWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val target = MedicineRepository.getCurrentTarget(context)
            val dueTasks = MedicineRepository.getCurrentDueMedicines(context)
            val stageTasks = MedicineRepository.getCurrentStageTasks(context)
            val hasDue = dueTasks.isNotEmpty()
            val doneTime = MedicineRepository.getSlotCompletedTime(context, target.dateKey, target.doseIndex)

            val views = RemoteViews(context.packageName, R.layout.widget_medicine_card)
            val medicineLines = stageTasks
                .map { it.medicine.displayText().ifBlank { context.getString(R.string.medicine_not_set) } }
                .take(MedicineRepository.MAX_MEDICINES)

            // Refined Cinnabar Red (Due) vs Pine Green (Checked) with Dark Mode auto-adaptation
            views.setInt(
                R.id.card_root,
                "setBackgroundResource",
                if (hasDue) R.drawable.widget_card_bg_unchecked
                else R.drawable.widget_card_bg_checked
            )

            // Distinct icon & status text (not color-only)
            views.setImageViewResource(
                R.id.card_status_icon,
                if (hasDue) R.drawable.ic_widget_pill_sketch
                else R.drawable.ic_widget_check_sketch
            )
            views.setTextViewText(R.id.card_time_badge, target.time)

            val statusHeadline = if (hasDue) {
                "该吃药了"
            } else {
                if (doneTime != null) "已打卡 $doneTime" else "已打卡"
            }
            views.setTextViewText(R.id.card_status_text, statusHeadline)

            val headlineSize = if (statusHeadline.length > 6) 15f else 17f
            views.setTextViewTextSize(R.id.card_status_text, TypedValue.COMPLEX_UNIT_SP, headlineSize)

            // Medicine lines
            if (medicineLines.isEmpty()) {
                setMedicineLine(views, R.id.card_medicine_text, "点击打开配置药单")
                setMedicineLine(views, R.id.card_medicine_text_2, null)
                setMedicineLine(views, R.id.card_medicine_text_3, null)
            } else {
                val lineSize = when (medicineLines.size) {
                    1 -> 13.5f
                    2 -> 12.5f
                    else -> 11.5f
                }
                views.setTextViewTextSize(R.id.card_medicine_text, TypedValue.COMPLEX_UNIT_SP, lineSize)
                views.setTextViewTextSize(R.id.card_medicine_text_2, TypedValue.COMPLEX_UNIT_SP, lineSize)
                views.setTextViewTextSize(R.id.card_medicine_text_3, TypedValue.COMPLEX_UNIT_SP, lineSize)
                setMedicineLine(views, R.id.card_medicine_text, medicineLines.getOrNull(0))
                setMedicineLine(views, R.id.card_medicine_text_2, medicineLines.getOrNull(1))
                setMedicineLine(views, R.id.card_medicine_text_3, medicineLines.getOrNull(2))
            }

            views.setContentDescription(R.id.card_root, statusHeadline)

            // Whole widget clickable: tap to check in when due, tap to open app when done
            views.setOnClickPendingIntent(
                R.id.card_root,
                if (hasDue) markCurrentTargetIntent(context, appWidgetId)
                else openAppIntent(context, appWidgetId)
            )

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun setMedicineLine(views: RemoteViews, viewId: Int, text: String?) {
            if (text.isNullOrBlank()) {
                views.setViewVisibility(viewId, View.GONE)
                views.setTextViewText(viewId, "")
            } else {
                views.setViewVisibility(viewId, View.VISIBLE)
                views.setTextViewText(viewId, text)
            }
        }

        private fun markCurrentTargetIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MedicineCardWidgetProvider::class.java).apply {
                action = MedicineWidgetProvider.ACTION_MARK_TODAY
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                20_000 + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun openAppIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                70_000 + appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
