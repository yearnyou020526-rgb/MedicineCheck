package com.example.medicinecheck

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class SettingsActivity : Activity() {
    private lateinit var medicineNameInput: EditText
    private lateinit var doseValueInput: EditText
    private lateinit var stockCountInput: EditText
    private lateinit var doseUnitSpinner: Spinner
    private lateinit var dosePeriodSpinner: Spinner
    private lateinit var medicineListContainer: LinearLayout
    private lateinit var doseCountOpt1: TextView
    private lateinit var doseCountOpt2: TextView
    private lateinit var doseCountOpt3: TextView
    private lateinit var doseTimesContainer: LinearLayout
    private lateinit var reminderSwitch: Switch
    private lateinit var silentOnlySwitch: Switch
    private lateinit var missedReminderSpinner: Spinner
    private lateinit var permissionNotificationText: TextView
    private lateinit var permissionExactAlarmText: TextView
    private lateinit var permissionReminderText: TextView

    private var updatingReminderSwitch = false
    private var updatingSilentOnlySwitch = false
    private var updatingMissedReminderSpinner = false
    private var editingMedicineId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        medicineNameInput = findViewById(R.id.medicine_name_input)
        doseValueInput = findViewById(R.id.dose_value_input)
        stockCountInput = findViewById(R.id.stock_count_input)
        doseUnitSpinner = findViewById(R.id.dose_unit_spinner)
        dosePeriodSpinner = findViewById(R.id.dose_period_spinner)
        medicineListContainer = findViewById(R.id.medicine_list_container)
        doseCountOpt1 = findViewById(R.id.dose_count_opt_1)
        doseCountOpt2 = findViewById(R.id.dose_count_opt_2)
        doseCountOpt3 = findViewById(R.id.dose_count_opt_3)
        doseTimesContainer = findViewById(R.id.dose_times_container)
        reminderSwitch = findViewById(R.id.reminder_switch)
        silentOnlySwitch = findViewById(R.id.silent_only_switch)
        missedReminderSpinner = findViewById(R.id.missed_reminder_spinner)
        permissionNotificationText = findViewById(R.id.permission_notification_text)
        permissionExactAlarmText = findViewById(R.id.permission_exact_alarm_text)
        permissionReminderText = findViewById(R.id.permission_reminder_text)

        findViewById<View>(R.id.settings_back_button).setOnClickListener { finish() }

        configureMedicineSpinners()
        configureDoseCountButtons()
        configureReminderSwitch()
        configureSilentOnlySwitch()
        configureMissedReminderSpinner()

        findViewById<Button>(R.id.save_name_button).setOnClickListener {
            saveMedicineForm()
        }

        findViewById<Button>(R.id.test_reminder_button).setOnClickListener {
            if (!MedicineReminderScheduler.canPostNotifications(this)) {
                requestNotificationPermissionAndSchedule()
                Toast.makeText(this, "请先允许通知权限后再试", Toast.LENGTH_SHORT).show()
            } else {
                MedicineReminderScheduler.showTestReminder(this)
                val hasDue = MedicineRepository.hasCurrentDueMedicines(this)
                val tip = if (hasDue) {
                    "已发送！可下拉试右侧「已吃」大按钮，或划掉等 5 秒看它静默回来"
                } else {
                    "已发送（今日已打卡，若要测划掉 5 秒自动回来，请先在首页撤销打卡）"
                }
                Toast.makeText(this, tip, Toast.LENGTH_LONG).show()
            }
        }

        findViewById<Button>(R.id.open_exact_alarm_settings_button).setOnClickListener {
            openExactAlarmSettings()
        }
        findViewById<Button>(R.id.open_notification_settings_button).setOnClickListener {
            openNotificationSettings()
        }
        findViewById<Button>(R.id.open_app_settings_button).setOnClickListener {
            openAppSettings()
        }
    }

    override fun onResume() {
        super.onResume()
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
        } else if (MedicineRepository.isReminderEnabled(this)) {
            Toast.makeText(this, R.string.reminder_permission_needed, Toast.LENGTH_SHORT).show()
        }
        refreshUi()
    }

    private fun saveMedicineForm() {
        val editingId = editingMedicineId
        val parsedStock = stockCountInput.text.toString().trim().toIntOrNull()?.coerceAtLeast(0) ?: -1
        val saved = if (editingId == null) {
            MedicineRepository.createMedicine(
                context = this,
                name = medicineNameInput.text.toString(),
                doseValue = doseValueInput.text.toString(),
                doseUnit = doseUnitSpinner.selectedItem?.toString() ?: "mg",
                dosePeriod = dosePeriodSpinner.selectedItem?.toString() ?: "/天",
                stockCount = parsedStock
            ) != null
        } else {
            val current = MedicineRepository.getMedicines(this)
                .firstOrNull { it.id == editingId }
            current != null && MedicineRepository.saveMedicine(
                this,
                current.copy(
                    name = medicineNameInput.text.toString(),
                    doseValue = doseValueInput.text.toString(),
                    doseUnit = doseUnitSpinner.selectedItem?.toString() ?: "mg",
                    dosePeriod = dosePeriodSpinner.selectedItem?.toString() ?: "/天",
                    stockCount = parsedStock
                )
            )
        }
        if (!saved) {
            Toast.makeText(this, R.string.max_medicine_message, Toast.LENGTH_SHORT).show()
            return
        }
        clearMedicineForm()
        syncAndRefresh()
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
    }

    private fun configureMedicineSpinners() {
        doseUnitSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            MedicineRepository.DOSE_UNITS
        )
        dosePeriodSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            MedicineRepository.DOSE_PERIODS
        )
    }

    private fun configureDoseCountButtons() {
        val options = listOf(doseCountOpt1 to 1, doseCountOpt2 to 2, doseCountOpt3 to 3)
        options.forEach { (view, count) ->
            view.setOnClickListener {
                MedicineRepository.setDoseCount(this, count)
                syncAndRefresh()
            }
        }
    }

    private fun configureReminderSwitch() {
        reminderSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (updatingReminderSwitch) return@setOnCheckedChangeListener
            MedicineRepository.setReminderEnabled(this, isChecked)
            if (isChecked) {
                requestNotificationPermissionAndSchedule()
                if (!MedicineReminderScheduler.canScheduleExactAlarms(this)) {
                    Toast.makeText(this, "请顺手开启「精确闹钟和提醒权限」，保证到点准时出现", Toast.LENGTH_LONG).show()
                }
            } else {
                MedicineReminderScheduler.cancelAll(this)
            }
            refreshUi()
        }
    }

    private fun configureSilentOnlySwitch() {
        silentOnlySwitch.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSilentOnlySwitch) return@setOnCheckedChangeListener
            MedicineRepository.setSilentPersistentOnly(this, isChecked)
            MedicineReminderScheduler.scheduleAllIfEnabled(this)
        }
    }

    private fun configureMissedReminderSpinner() {
        missedReminderSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                getString(R.string.missed_reminder_off),
                getString(R.string.missed_reminder_30),
                getString(R.string.missed_reminder_60)
            )
        )
        missedReminderSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                if (updatingMissedReminderSpinner) return
                val delay = when (position) {
                    1 -> 30
                    2 -> 60
                    else -> 0
                }
                MedicineRepository.setMissedReminderDelayMinutes(this@SettingsActivity, delay)
                MedicineReminderScheduler.scheduleAllIfEnabled(this@SettingsActivity)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun syncAndRefresh() {
        WidgetUpdateHelper.updateAllWidgets(this)
        refreshUi()
    }

    private fun refreshUi() {
        renderMedicineCards()
        renderDoseCountButtons()
        renderDoseTimes()

        updatingReminderSwitch = true
        reminderSwitch.isChecked = MedicineRepository.isReminderEnabled(this)
        updatingReminderSwitch = false

        updatingSilentOnlySwitch = true
        silentOnlySwitch.isChecked = MedicineRepository.isSilentPersistentOnly(this)
        updatingSilentOnlySwitch = false

        updatingMissedReminderSpinner = true
        missedReminderSpinner.setSelection(
            when (MedicineRepository.getMissedReminderDelayMinutes(this)) {
                30 -> 1
                60 -> 2
                else -> 0
            }
        )
        updatingMissedReminderSpinner = false

        val enabled = getString(R.string.permission_enabled)
        val disabled = getString(R.string.permission_disabled)
        permissionNotificationText.text = getString(
            R.string.permission_notification,
            if (MedicineReminderScheduler.canPostNotifications(this)) enabled else disabled
        )
        val exactOk = MedicineReminderScheduler.canScheduleExactAlarms(this)
        permissionExactAlarmText.text = "系统准时触发权限：${if (exactOk) "已授权" else "未授权（点下方按钮开启）"}"
        permissionReminderText.text = getString(
            R.string.permission_reminder_switch,
            if (MedicineRepository.isReminderEnabled(this)) enabled else disabled
        )
    }

    private fun renderDoseCountButtons() {
        val current = MedicineRepository.getDoseCount(this)
        val pairs = listOf(doseCountOpt1 to 1, doseCountOpt2 to 2, doseCountOpt3 to 3)
        pairs.forEach { (view, count) ->
            if (count == current) {
                view.background = roundedDrawable(COLOR_INK, 12f)
                view.setTextColor(COLOR_CARD)
            } else {
                view.background = null
                view.setTextColor(COLOR_INK_SECONDARY)
            }
        }
    }

    private fun renderMedicineCards() {
        medicineListContainer.removeAllViews()
        val medicines = MedicineRepository.getMedicines(this)
        medicines.forEachIndexed { index, medicine ->
            if (index > 0) addSpacer(medicineListContainer, 10)
            medicineListContainer.addView(createMedicineCard(medicine))
        }
    }

    private fun createMedicineCard(medicine: MedicineItem): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(COLOR_RECESSED, 16f)
            setPadding(dp(14), dp(12), dp(14), dp(12))

            addView(TextView(this@SettingsActivity).apply {
                val baseTitle = medicine.displayText().ifBlank { getString(R.string.medicine_not_set) }
                text = when {
                    medicine.stockCount == 0 -> "$baseTitle  ·  已吃完，记得补药"
                    medicine.stockCount in 1..3 -> "$baseTitle  ·  仅剩 ${medicine.stockCount} 次"
                    medicine.stockCount > 3 -> "$baseTitle  ·  余量 ${medicine.stockCount} 次"
                    else -> baseTitle
                }
                setTextColor(if (medicine.enabled) COLOR_INK else COLOR_INK_MUTED)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            })

            val actions = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
            }
            actions.addView(cardActionButton(getString(R.string.edit_medicine), COLOR_INK) {
                startEditMedicine(medicine)
            })
            actions.addView(cardActionButton(
                if (medicine.enabled) getString(R.string.pause_medicine)
                else getString(R.string.enable_medicine),
                COLOR_INK_SECONDARY
            ) {
                MedicineRepository.saveMedicine(
                    this@SettingsActivity,
                    medicine.copy(enabled = !medicine.enabled)
                )
                syncAndRefresh()
            })
            actions.addView(cardActionButton(getString(R.string.delete_medicine), COLOR_INK_SECONDARY) {
                confirmDeleteMedicine(medicine)
            })
            addView(actions)
        }
    }

    private fun cardActionButton(label: String, color: Int, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12.5f
            setTextColor(color)
            setAllCaps(false)
            minHeight = 0
            stateListAnimator = null
            background = roundedDrawable(COLOR_CARD, 12f)
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            }
            setOnClickListener { action() }
        }
    }

    private fun renderDoseTimes() {
        doseTimesContainer.removeAllViews()
        MedicineRepository.getDoseTimes(this).forEachIndexed { index, doseTime ->
            if (index > 0) addSpacer(doseTimesContainer, 12)

            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedDrawable(COLOR_RECESSED, 16f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            row.addView(TextView(this).apply {
                text = String.format(Locale.US, "SLOT %02d", doseTime.doseIndex)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(COLOR_INK_SECONDARY)
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })

            row.addView(Button(this).apply {
                text = doseTime.time
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 14.5f
                setTextColor(COLOR_INK)
                setAllCaps(false)
                minHeight = 0
                stateListAnimator = null
                background = roundedDrawable(COLOR_CARD, 12f)
                layoutParams = LinearLayout.LayoutParams(dp(92), dp(38))
                setOnClickListener { showTimePicker(doseTime) }
            })
            block.addView(row)

            val medicines = MedicineRepository.getMedicines(this)
            val selectedIds = MedicineRepository.getSlotMedicineIds(this, doseTime.doseIndex).toSet()
            if (medicines.isEmpty()) {
                block.addView(TextView(this).apply {
                    text = getString(R.string.no_medicine_saved)
                    setTextColor(COLOR_INK_MUTED)
                    textSize = 12.5f
                    setPadding(0, dp(6), 0, 0)
                })
            } else {
                medicines.forEach { medicine ->
                    block.addView(CheckBox(this).apply {
                        text = medicine.displayText().ifBlank { getString(R.string.medicine_not_set) }
                        textSize = 13.5f
                        setTextColor(if (medicine.enabled) COLOR_INK else COLOR_INK_MUTED)
                        isChecked = selectedIds.contains(medicine.id)
                        isEnabled = medicine.enabled
                        setOnCheckedChangeListener { _, checked ->
                            val current = MedicineRepository.getSlotMedicineIds(
                                this@SettingsActivity,
                                doseTime.doseIndex
                            ).toMutableList()
                            if (checked && !current.contains(medicine.id)) {
                                current.add(medicine.id)
                            } else if (!checked) {
                                current.remove(medicine.id)
                            }
                            MedicineRepository.setSlotMedicineIds(
                                this@SettingsActivity,
                                doseTime.doseIndex,
                                current
                            )
                            syncAndRefresh()
                        }
                    })
                }
            }

            doseTimesContainer.addView(block)
        }
    }

    private fun showTimePicker(doseTime: DoseTime) {
        TimePickerDialog(
            this,
            { _, hourOfDay, minute ->
                val time = String.format(Locale.US, "%02d:%02d", hourOfDay, minute)
                MedicineRepository.setDoseTime(this, doseTime.doseIndex, time)
                syncAndRefresh()
            },
            doseTime.hour,
            doseTime.minute,
            true
        ).show()
    }

    private fun startEditMedicine(medicine: MedicineItem) {
        editingMedicineId = medicine.id
        medicineNameInput.setText(medicine.name)
        doseValueInput.setText(medicine.doseValue)
        stockCountInput.setText(if (medicine.stockCount >= 0) medicine.stockCount.toString() else "")
        setSpinnerSelection(doseUnitSpinner, medicine.doseUnit)
        setSpinnerSelection(dosePeriodSpinner, medicine.dosePeriod)
    }

    private fun clearMedicineForm() {
        editingMedicineId = null
        medicineNameInput.setText("")
        doseValueInput.setText("")
        stockCountInput.setText("")
        setSpinnerSelection(doseUnitSpinner, "mg")
        setSpinnerSelection(dosePeriodSpinner, "/天")
    }

    private fun setSpinnerSelection(spinner: Spinner, value: String) {
        val adapter = spinner.adapter ?: return
        for (index in 0 until adapter.count) {
            if (adapter.getItem(index)?.toString() == value) {
                if (spinner.selectedItemPosition != index) {
                    spinner.setSelection(index)
                }
                return
            }
        }
    }

    private fun confirmDeleteMedicine(medicine: MedicineItem) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_medicine)
            .setMessage(R.string.delete_medicine_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                MedicineRepository.deleteMedicine(this, medicine.id)
                if (editingMedicineId == medicine.id) clearMedicineForm()
                syncAndRefresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun requestNotificationPermissionAndSchedule() {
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

    private fun openExactAlarmSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        } else {
            appSettingsIntent()
        }
        startActivitySafely(intent)
    }

    private fun openNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            appSettingsIntent()
        }
        startActivitySafely(intent)
    }

    private fun openAppSettings() {
        startActivitySafely(appSettingsIntent())
    }

    private fun appSettingsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
    }

    private fun startActivitySafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            startActivity(appSettingsIntent())
        }
    }

    private fun addSpacer(parent: LinearLayout, heightDp: Int) {
        parent.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
        })
    }

    private fun roundedDrawable(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val REQUEST_POST_NOTIFICATIONS = 12_301
        private val COLOR_CARD = Color.parseColor("#FFFDF9")
        private val COLOR_RECESSED = Color.parseColor("#EAE4D7")
        private val COLOR_INK = Color.parseColor("#1C1B18")
        private val COLOR_INK_SECONDARY = Color.parseColor("#706C63")
        private val COLOR_INK_MUTED = Color.parseColor("#ABA599")
    }
}
