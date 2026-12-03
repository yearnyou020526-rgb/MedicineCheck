package com.example.medicinecheck

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var headerDateReadout: TextView
    private lateinit var heroProgressNumber: TextView
    private lateinit var medicineDisplayText: TextView
    private lateinit var currentSlotCode: TextView
    private lateinit var heroStatusCaption: TextView
    private lateinit var primaryActionButton: LinearLayout
    private lateinit var primaryActionIcon: ImageView
    private lateinit var primaryActionText: TextView
    private lateinit var todayPlanSummaryCode: TextView
    private lateinit var todayPlanContainer: LinearLayout
    private lateinit var calendarPrevMonth: TextView
    private lateinit var calendarMonthLabel: TextView
    private lateinit var calendarNextMonth: TextView
    private lateinit var calendarContainer: LinearLayout
    private lateinit var statsStreakInline: TextView
    private lateinit var statsRateInline: TextView

    private var displayedMonth: MonthKey = MonthKey.current()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        headerDateReadout = findViewById(R.id.header_date_readout)
        heroProgressNumber = findViewById(R.id.hero_progress_number)
        medicineDisplayText = findViewById(R.id.medicine_display_text)
        currentSlotCode = findViewById(R.id.current_slot_code)
        heroStatusCaption = findViewById(R.id.hero_status_caption)
        primaryActionButton = findViewById(R.id.primary_action_button)
        primaryActionIcon = findViewById(R.id.primary_action_icon)
        primaryActionText = findViewById(R.id.primary_action_text)
        todayPlanSummaryCode = findViewById(R.id.today_plan_summary_code)
        todayPlanContainer = findViewById(R.id.today_plan_container)
        calendarPrevMonth = findViewById(R.id.calendar_prev_month)
        calendarMonthLabel = findViewById(R.id.calendar_month_label)
        calendarNextMonth = findViewById(R.id.calendar_next_month)
        calendarContainer = findViewById(R.id.calendar_container)
        statsStreakInline = findViewById(R.id.stats_streak_inline)
        statsRateInline = findViewById(R.id.stats_rate_inline)

        findViewById<View>(R.id.open_settings_button).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        calendarPrevMonth.setOnClickListener {
            displayedMonth = displayedMonth.previous()
            renderCalendar()
        }
        calendarNextMonth.setOnClickListener {
            val current = MonthKey.current()
            if (displayedMonth < current) {
                displayedMonth = displayedMonth.next()
                renderCalendar()
            }
        }
        calendarMonthLabel.setOnClickListener {
            displayedMonth = MonthKey.current()
            renderCalendar()
        }

        primaryActionButton.setOnClickListener {
            val target = MedicineRepository.getCurrentTarget(this)
            when (target.status) {
                RecordStatus.DONE -> showCancelCurrentTargetDialog(target)
                RecordStatus.MISSED -> confirmChangeFromMissed {
                    WidgetUpdateHelper.performUnifiedCheckIn(this, target.doseIndex)
                    refreshUi()
                }
                RecordStatus.NONE -> {
                    WidgetUpdateHelper.performUnifiedCheckIn(this, target.doseIndex)
                    refreshUi()
                }
            }
        }

        MedicineRepository.autoMarkMissedDoses(this)
        if (MedicineRepository.isReminderEnabled(this)) {
            requestNotificationPermissionIfNeeded()
        } else {
            MedicineReminderScheduler.cancelAll(this)
        }
    }

    override fun onResume() {
        super.onResume()
        MedicineRepository.autoMarkMissedDoses(this)
        WidgetUpdateHelper.updateAllWidgets(this)
        TaskRemovedRecoveryService.ensureArmed(this)
        refreshUi()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_POST_NOTIFICATIONS) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            MedicineReminderScheduler.scheduleAllIfEnabled(this)
        }
        refreshUi()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS
            )
            return
        }
        MedicineReminderScheduler.scheduleAllIfEnabled(this)
    }

    private fun syncAndRefresh() {
        WidgetUpdateHelper.updateAllWidgets(this)
        refreshUi()
    }

    private fun refreshUi() {
        renderHeaderDate()
        renderHeroPanel()
        renderTodayPlan()
        renderStats()
        renderCalendar()
    }

    private fun renderHeaderDate() {
        val cal = Calendar.getInstance()
        val weekCn = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "星期一"
            Calendar.TUESDAY -> "星期二"
            Calendar.WEDNESDAY -> "星期三"
            Calendar.THURSDAY -> "星期四"
            Calendar.FRIDAY -> "星期五"
            Calendar.SATURDAY -> "星期六"
            else -> "星期日"
        }
        headerDateReadout.text = String.format(
            Locale.CHINA,
            "%d月%d日 · %s",
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            weekCn
        )
    }

    private fun renderHeroPanel() {
        val summary = MedicineRepository.getTodaySummary(this)
        val target = summary.currentTarget
        val dueMedicines = summary.currentDueMedicines
        val todayKey = MedicineRepository.getTodayDateKey()
        val progress = MedicineRepository.getTodayProgress(this)
        val completedTime = MedicineRepository.getSlotCompletedTime(this, todayKey, target.doseIndex)

        heroProgressNumber.text = when {
            progress.totalDoses == 0 -> "未设药单"
            progress.isFullyComplete -> "今日已全服"
            else -> "已服 ${progress.completedDoses} / ${progress.totalDoses} 次"
        }

        val stageTasks = MedicineRepository.getCurrentStageTasks(this)
        val firstMed = dueMedicines.firstOrNull()?.medicine ?: stageTasks.firstOrNull()?.medicine
        medicineDisplayText.text = when {
            firstMed == null -> "点右上角添加"
            dueMedicines.size > 1 -> "${firstMed.name} 等${dueMedicines.size}种"
            else -> firstMed.name.ifBlank { "未命名药品" }
        }
        val doseHint = firstMed?.let {
            if (it.doseValue.isNotBlank()) "${it.doseValue}${it.doseUnit}${it.dosePeriod}" else ""
        }.orEmpty()
        currentSlotCode.text = if (doseHint.isNotBlank()) {
            "${target.time} · $doseHint"
        } else {
            "计划 ${target.time}"
        }

        val lowStock = MedicineRepository.getLowStockMedicines(this)
        val baseStatus = when (target.status) {
            RecordStatus.DONE -> if (completedTime != null) {
                "$completedTime 已服"
            } else {
                "本时段已完成"
            }
            RecordStatus.MISSED -> "本时段暂记漏服"
            RecordStatus.NONE -> "待服 · 计划 ${target.time}"
        }
        val lowStockTip = lowStock.firstOrNull()?.let { med ->
            val name = med.name.ifBlank { "药品" }
            if (med.stockCount == 0) "$name 已吃完，记得补药" else "$name 仅剩 ${med.stockCount} 次，记得补药"
        }
        heroStatusCaption.text = if (lowStockTip != null) "$baseStatus  ·  $lowStockTip" else baseStatus

        when (target.status) {
            RecordStatus.NONE -> {
                primaryActionButton.setBackgroundResource(R.drawable.bg_neon_action)
                primaryActionIcon.visibility = View.VISIBLE
                primaryActionText.text = "已吃药 · 打卡"
                primaryActionText.setTextColor(COLOR_INK)
            }
            RecordStatus.DONE -> {
                primaryActionButton.setBackgroundResource(R.drawable.bg_soft_action)
                primaryActionIcon.visibility = View.GONE
                primaryActionText.text = if (completedTime != null) {
                    "已于 $completedTime 服药 · 轻触撤销"
                } else {
                    "已服药 · 轻触撤销"
                }
                primaryActionText.setTextColor(COLOR_INK_SECONDARY)
            }
            RecordStatus.MISSED -> {
                primaryActionButton.setBackgroundResource(R.drawable.bg_neon_action)
                primaryActionIcon.visibility = View.VISIBLE
                primaryActionText.text = "补记为已吃"
                primaryActionText.setTextColor(COLOR_INK)
            }
        }
    }

    private fun renderTodayPlan() {
        todayPlanContainer.removeAllViews()
        val todayKey = MedicineRepository.getTodayDateKey()
        val currentTarget = MedicineRepository.getCurrentTarget(this)
        val progress = MedicineRepository.getTodayProgress(this)
        todayPlanSummaryCode.text = "${progress.completedDoses} / ${progress.totalDoses}"

        val doseTimes = MedicineRepository.getSortedDoseTimes(this)
        doseTimes.forEachIndexed { index, doseTime ->
            if (index > 0) {
                todayPlanContainer.addView(View(this).apply {
                    setBackgroundColor(COLOR_RECESSED)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(1)
                    ).apply {
                        topMargin = dp(12)
                        bottomMargin = dp(12)
                    }
                })
            }
            todayPlanContainer.addView(createTodayPlanRow(todayKey, doseTime, currentTarget))
        }
    }

    private fun createTodayPlanRow(
        todayKey: String,
        doseTime: DoseTime,
        currentTarget: DoseTarget
    ): LinearLayout {
        val tasks = MedicineRepository.getSlotTasks(this, todayKey, doseTime.doseIndex)
        val doneTime = MedicineRepository.getSlotCompletedTime(this, todayKey, doseTime.doseIndex)
        val medicineText = if (tasks.isEmpty()) {
            "未安排药品"
        } else {
            tasks.joinToString("、") {
                it.medicine.displayText().ifBlank { getString(R.string.medicine_not_set) }
            }
        }

        val isDone = tasks.isNotEmpty() && tasks.all { it.status == RecordStatus.DONE }
        val isMissed = tasks.isNotEmpty() && tasks.any { it.status == RecordStatus.MISSED } &&
            tasks.none { it.status == RecordStatus.NONE }
        val isCurrentDue = tasks.isNotEmpty() &&
            tasks.any { it.status == RecordStatus.NONE } &&
            doseTime.doseIndex == currentTarget.doseIndex

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
            setOnClickListener {
                showDayRecordDialog(todayKey)
            }

            // Minimal status dot
            val dotColor = when {
                isCurrentDue -> COLOR_NEON
                isDone -> COLOR_INK
                else -> COLOR_MUTED_DOT
            }
            addView(View(this@MainActivity).apply {
                background = ovalDrawable(
                    color = dotColor,
                    strokeColor = if (isCurrentDue) COLOR_INK else null,
                    strokeDp = if (isCurrentDue) 1.2f else 0f
                )
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    marginEnd = dp(12)
                }
            })

            // Medicine name + planned time
            val infoCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            infoCol.addView(TextView(this@MainActivity).apply {
                text = medicineText
                textSize = 15.5f
                setTextColor(if (tasks.isEmpty()) COLOR_INK_MUTED else COLOR_INK)
            })
            val stockSuffix = tasks
                .filter { it.medicine.stockCount >= 0 }
                .joinToString(" / ") { "剩 ${it.medicine.stockCount}" }
            infoCol.addView(TextView(this@MainActivity).apply {
                text = if (stockSuffix.isNotBlank()) "计划 ${doseTime.time} · $stockSuffix" else "计划 ${doseTime.time}"
                textSize = 12f
                setTextColor(COLOR_INK_MUTED)
                setPadding(0, dp(2), 0, 0)
            })
            addView(infoCol)

            // Right exact time or status
            val rightText = when {
                tasks.isEmpty() -> "未安排"
                isDone -> if (doneTime != null) "$doneTime 已服" else "已服"
                isMissed -> "漏服"
                isCurrentDue -> "待服"
                else -> "未到"
            }
            addView(TextView(this@MainActivity).apply {
                text = rightText
                textSize = 14f
                setTextColor(if (isDone || isCurrentDue) COLOR_INK else COLOR_INK_SECONDARY)
            })
        }
    }

    private fun renderStats() {
        val stats = MedicineRepository.getStats(this)
        statsStreakInline.text = "连续完成 ${stats.consecutiveDays} 天"
        statsRateInline.text = "本月达成 ${stats.monthCompletionRate}%"
    }

    private fun renderCalendar() {
        calendarContainer.removeAllViews()

        val currentMonth = MonthKey.current()
        if (displayedMonth > currentMonth) {
            displayedMonth = currentMonth
        }

        calendarMonthLabel.text = String.format(
            Locale.CHINA,
            "%d年%d月",
            displayedMonth.year,
            displayedMonth.month + 1
        )
        val canGoNext = displayedMonth < currentMonth
        calendarNextMonth.setTextColor(if (canGoNext) COLOR_INK else COLOR_INK_MUTED)
        calendarNextMonth.isEnabled = canGoNext

        val recordsByDate = buildMonthRecords(displayedMonth)
        addMonthCalendar(displayedMonth, recordsByDate)
    }

    private fun buildMonthRecords(month: MonthKey): Map<String, DayRecord> {
        val todayKey = dateFormat.format(Calendar.getInstance().time)
        val cal = Calendar.getInstance().apply {
            clear()
            set(month.year, month.month, 1)
        }
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val map = mutableMapOf<String, DayRecord>()
        for (day in 1..daysInMonth) {
            val key = String.format(Locale.US, "%04d-%02d-%02d", month.year, month.month + 1, day)
            if (key <= todayKey) {
                val progress = MedicineRepository.getDoseProgress(this, key)
                map[key] = DayRecord(
                    dateKey = key,
                    displayDate = String.format(Locale.US, "%02d-%02d", month.month + 1, day),
                    completedDoses = progress.completedDoses,
                    totalDoses = progress.totalDoses,
                    missedDoses = progress.missedDoses
                )
            }
        }
        return map
    }

    private fun addMonthCalendar(
        month: MonthKey,
        recordsByDate: Map<String, DayRecord>
    ) {
        calendarContainer.addView(createWeekHeader())
        addSpacer(calendarContainer, 8)

        val cells = monthCells(month)
        cells.chunked(7).forEach { week ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            week.forEach { day ->
                row.addView(createDayCellContainer(day, month, recordsByDate))
            }
            calendarContainer.addView(row)
            addSpacer(calendarContainer, 6)
        }
    }

    private fun createWeekHeader(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
            row.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(COLOR_INK_MUTED)
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, dp(22), 1f)
            })
        }
        return row
    }

    private fun createDayCellContainer(
        day: Int?,
        month: MonthKey,
        recordsByDate: Map<String, DayRecord>
    ): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
        }

        if (day == null) return wrapper

        val dateKey = String.format(Locale.US, "%04d-%02d-%02d", month.year, month.month + 1, day)
        val record = recordsByDate[dateKey]
        val todayKey = dateFormat.format(Calendar.getInstance().time)
        val isToday = dateKey == todayKey
        val isFuture = dateKey > todayKey

        val circle = TextView(this).apply {
            text = day.toString()
            gravity = Gravity.CENTER
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                if (!isFuture) {
                    showDayRecordDialog(dateKey)
                }
            }
        }

        when {
            record?.checked == true && isToday -> {
                circle.setTextColor(COLOR_INK)
                circle.background = ovalDrawable(COLOR_NEON, COLOR_INK, 1.3f)
            }

            record?.checked == true -> {
                circle.setTextColor(COLOR_CARD)
                circle.background = ovalDrawable(COLOR_INK)
            }

            record?.partiallyChecked == true -> {
                circle.setTextColor(COLOR_INK)
                circle.background = ovalDrawable(
                    color = COLOR_PARTIAL_PAPER,
                    strokeColor = if (record.hasMissed || isToday) COLOR_INK else null,
                    strokeDp = if (record.hasMissed || isToday) 1.2f else 0f
                )
            }

            record?.hasMissed == true -> {
                circle.setTextColor(COLOR_INK_SECONDARY)
                circle.background = ovalDrawable(
                    color = COLOR_CARD,
                    strokeColor = COLOR_INK_MUTED,
                    strokeDp = 1.2f
                )
            }

            isToday -> {
                circle.setTextColor(COLOR_INK)
                circle.background = ovalDrawable(
                    color = COLOR_CARD,
                    strokeColor = COLOR_INK,
                    strokeDp = 1.5f
                )
            }

            record != null -> {
                circle.setTextColor(COLOR_INK_SECONDARY)
                circle.background = null
            }

            else -> {
                circle.setTextColor(COLOR_INK_MUTED)
                circle.background = null
            }
        }

        wrapper.addView(circle)
        return wrapper
    }

    private fun showCancelCurrentTargetDialog(target: DoseTarget) {
        AlertDialog.Builder(this)
            .setTitle(R.string.undo_title)
            .setMessage(R.string.undo_message)
            .setPositiveButton(R.string.undo_confirm) { _, _ ->
                MedicineRepository.clearDoseRecord(this, target.dateKey, target.doseIndex)
                syncAndRefresh()
            }
            .setNegativeButton(R.string.undo_keep, null)
            .show()
    }

    private fun confirmChangeFromMissed(action: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.confirm_change_title)
            .setMessage(R.string.confirm_change_message)
            .setPositiveButton(android.R.string.ok) { _, _ -> action() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDayRecordDialog(dateKey: String) {
        val rows = MedicineRepository.getAllDoseRowsForDate(this, dateKey)
        if (rows.isEmpty()) {
            Toast.makeText(this, R.string.no_slot_medicine_message, Toast.LENGTH_SHORT).show()
            return
        }
        val items = rows.map { row ->
            val stamp = MedicineRepository.getDoseTimestamp(this, row.dateKey, row.doseIndex, row.medicine.id)
            val statusStr = if (row.status == RecordStatus.DONE && stamp != null) {
                "已服 ($stamp)"
            } else {
                statusLabel(row.status)
            }
            getString(
                R.string.record_detail_item_multi,
                row.medicine.displayText().ifBlank { getString(R.string.medicine_not_set) },
                row.doseIndex,
                row.time,
                statusStr
            )
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.record_detail_title, dateKey))
            .setItems(items) { _, which ->
                showDoseRecordActionDialog(rows[which])
            }
            .show()
    }

    private fun showDoseRecordActionDialog(row: MedicineDoseRow) {
        val status = MedicineRepository.getDoseRecordStatus(
            this,
            row.dateKey,
            row.doseIndex,
            row.medicine.id
        )
        val actions = arrayOf(
            getString(R.string.record_action_done),
            getString(R.string.record_action_missed),
            getString(R.string.record_action_clear)
        )

        AlertDialog.Builder(this)
            .setTitle("${row.medicine.displayText().ifBlank { getString(R.string.medicine_not_set) }} 第${row.doseIndex}次")
            .setItems(actions) { _, which ->
                val applyChange = {
                    when (which) {
                        0 -> MedicineRepository.markDoseChecked(
                            this,
                            row.dateKey,
                            row.doseIndex,
                            row.medicine.id
                        )
                        1 -> MedicineRepository.markDoseMissed(
                            this,
                            row.dateKey,
                            row.doseIndex,
                            row.medicine.id
                        )
                        else -> MedicineRepository.clearDoseRecord(
                            this,
                            row.dateKey,
                            row.doseIndex,
                            row.medicine.id
                        )
                    }
                    syncAndRefresh()
                }
                if (status == RecordStatus.MISSED && which != 1) {
                    confirmChangeFromMissed(applyChange)
                } else if (
                    which == 2 &&
                    status != RecordStatus.NONE &&
                    MedicineRepository.isDoseExpired(this, row.dateKey, row.doseIndex)
                ) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.confirm_clear_expired_title)
                        .setMessage(R.string.confirm_clear_expired_message)
                        .setPositiveButton(android.R.string.ok) { _, _ -> applyChange() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                } else {
                    applyChange()
                }
            }
            .show()
    }

    private fun statusLabel(status: RecordStatus): String {
        return when (status) {
            RecordStatus.DONE -> getString(R.string.status_checked_short)
            RecordStatus.MISSED -> getString(R.string.status_missed_short)
            RecordStatus.NONE -> getString(R.string.status_unchecked_short)
        }
    }

    private fun monthCells(month: MonthKey): List<Int?> {
        val calendar = Calendar.getInstance().apply {
            clear()
            set(month.year, month.month, 1)
        }
        val leadingBlanks = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        val cells = MutableList<Int?>(leadingBlanks) { null }
        for (day in 1..daysInMonth) {
            cells.add(day)
        }
        while (cells.size % 7 != 0) {
            cells.add(null)
        }
        return cells
    }

    private fun addSpacer(parent: LinearLayout, heightDp: Int) {
        parent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
        })
    }

    private fun ovalDrawable(
        color: Int,
        strokeColor: Int? = null,
        strokeDp: Float = 0f
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (strokeColor != null && strokeDp > 0f) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private data class MonthKey(val year: Int, val month: Int) : Comparable<MonthKey> {
        override fun compareTo(other: MonthKey): Int {
            return compareValuesBy(this, other, { it.year }, { it.month })
        }

        fun previous(): MonthKey {
            return if (month == 0) MonthKey(year - 1, 11) else MonthKey(year, month - 1)
        }

        fun next(): MonthKey {
            return if (month == 11) MonthKey(year + 1, 0) else MonthKey(year, month + 1)
        }

        companion object {
            fun current(): MonthKey {
                val cal = Calendar.getInstance()
                return MonthKey(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH))
            }
        }
    }

    companion object {
        private const val REQUEST_POST_NOTIFICATIONS = 12_300
        private val COLOR_CARD = Color.parseColor("#FFFFFF")
        private val COLOR_RECESSED = Color.parseColor("#EFEFE8")
        private val COLOR_PARTIAL_PAPER = Color.parseColor("#E4E4DC")
        private val COLOR_MUTED_DOT = Color.parseColor("#D4D4CC")
        private val COLOR_INK = Color.parseColor("#1A1A18")
        private val COLOR_INK_SECONDARY = Color.parseColor("#7C7C74")
        private val COLOR_INK_MUTED = Color.parseColor("#B4B4AA")
        private val COLOR_NEON = Color.parseColor("#C6EE2E")
    }
}
