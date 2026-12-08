package com.obddoctor.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.Fields
import com.obddoctor.data.Ids
import com.obddoctor.data.MaintenanceCategory
import com.obddoctor.data.OdometerPolicy
import com.obddoctor.data.Reminder
import com.obddoctor.data.ReminderDefaults
import com.obddoctor.data.ReminderEngine
import com.obddoctor.data.ReminderKind
import com.obddoctor.data.ReminderStatus
import com.obddoctor.data.ReminderUrgency
import com.obddoctor.data.WorkDocLimits
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * تذكيرات الورشة: متابعة الزبائن وصيانة الدورية.
 *
 * القائمة داخل التطبيق هي **مصدر الحقيقة** وتعمل بلا أي إذن؛ الإشعار
 * طبقة إضافية اختيارية فوقها.
 */
@Composable
fun RemindersScreen(vm: ObdViewModel, vin: String? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val readings by vm.odometerReadings.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    var odometerFor by remember { mutableStateOf<String?>(null) }
    var notices by remember { mutableStateOf<Int?>(null) }
    var deniedNotice by remember { mutableStateOf(false) }
    val notificationsOn by vm.reminderNotificationsEnabled.collectAsStateWithLifecycle()

    // إذن الإشعارات يُطلب عند تفعيل التذكير فقط (أندرويد 13+)
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            deniedNotice = false
            vm.setReminderNotifications(true)
        } else {
            // رُفض الإذن: تبقى القائمة داخل التطبيق كما هي بلا إلحاح
            deniedNotice = true
            vm.setReminderNotifications(false)
        }
    }

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone).toEpochDay() }
    val dateFmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd") }

    val shown = reminders.filter { vin == null || it.vin.equals(vin, ignoreCase = true) }
    val evaluated = shown.map { r ->
        r to ReminderEngine.evaluate(r, readings.firstOrNull { it.vin.equals(r.vin, ignoreCase = true) }, today, zone)
    }
    val dueNow = evaluated.filter { it.second.urgency == ReminderUrgency.OVERDUE || it.second.urgency == ReminderUrgency.DUE }
    val upcoming = evaluated.filter { it.second.urgency == ReminderUrgency.SOON }
    val later = evaluated.filter { it.second.urgency == ReminderUrgency.OK }
    val finished = evaluated.filter { it.first.status != ReminderStatus.OPEN }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.rem_title), onBack)

        Button(
            onClick = { adding = true },
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.rem_new), fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))

        if (shown.isEmpty()) {
            Card { Text(stringResource(R.string.rem_empty), fontSize = 14.sp, color = Ink.muted) }
        } else {
            if (dueNow.isNotEmpty()) {
                SectionTitle(stringResource(R.string.rem_due_now))
                dueNow.forEach { (r, e) ->
                    ReminderCard(
                        reminder = r,
                        evaluation = e,
                        zone = zone,
                        dateFormat = dateFmt,
                        phone = vehicles.firstOrNull { it.vin == r.vin }?.customerPhone.orEmpty(),
                        onSnooze = { days -> vm.snoozeReminder(r, days) },
                        onRenew = { km -> vm.renewReminder(r, km) },
                        onDismiss = { vm.dismissReminder(r) },
                        onDelete = { vm.deleteReminder(r.id) },
                        onCall = { phone -> dialPhone(context, phone) },
                        onWhatsApp = { phone -> WhatsApp.openChat(context, phone) },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
            if (upcoming.isNotEmpty()) {
                SectionTitle(stringResource(R.string.rem_upcoming))
                upcoming.forEach { (r, e) ->
                    ReminderCard(
                        reminder = r,
                        evaluation = e,
                        zone = zone,
                        dateFormat = dateFmt,
                        phone = vehicles.firstOrNull { it.vin == r.vin }?.customerPhone.orEmpty(),
                        onSnooze = { days -> vm.snoozeReminder(r, days) },
                        onRenew = { km -> vm.renewReminder(r, km) },
                        onDismiss = { vm.dismissReminder(r) },
                        onDelete = { vm.deleteReminder(r.id) },
                        onCall = { phone -> dialPhone(context, phone) },
                        onWhatsApp = { phone -> WhatsApp.openChat(context, phone) },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
            if (later.isNotEmpty()) {
                SectionTitle(stringResource(R.string.rem_upcoming))
                later.forEach { (r, e) ->
                    ReminderCard(
                        reminder = r,
                        evaluation = e,
                        zone = zone,
                        dateFormat = dateFmt,
                        phone = vehicles.firstOrNull { it.vin == r.vin }?.customerPhone.orEmpty(),
                        onSnooze = { days -> vm.snoozeReminder(r, days) },
                        onRenew = { km -> vm.renewReminder(r, km) },
                        onDismiss = { vm.dismissReminder(r) },
                        onDelete = { vm.deleteReminder(r.id) },
                        onCall = { phone -> dialPhone(context, phone) },
                        onWhatsApp = { phone -> WhatsApp.openChat(context, phone) },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
            if (finished.isNotEmpty()) {
                SectionTitle(stringResource(R.string.rem_finished))
                finished.forEach { (r, e) ->
                    ReminderCard(
                        reminder = r,
                        evaluation = e,
                        zone = zone,
                        dateFormat = dateFmt,
                        phone = vehicles.firstOrNull { it.vin == r.vin }?.customerPhone.orEmpty(),
                        onSnooze = { days -> vm.snoozeReminder(r, days) },
                        onRenew = { km -> vm.renewReminder(r, km) },
                        onDismiss = { vm.dismissReminder(r) },
                        onDelete = { vm.deleteReminder(r.id) },
                        onCall = { phone -> dialPhone(context, phone) },
                        onWhatsApp = { phone -> WhatsApp.openChat(context, phone) },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
        }

        // ------------------------------------------------------- العدّاد
        SectionTitle(stringResource(R.string.rem_odometer_add))
        Card {
            val targetVin = vin ?: vehicles.firstOrNull()?.vin.orEmpty()
            if (targetVin.isBlank()) {
                Text(stringResource(R.string.rem_empty), fontSize = 13.sp, color = Ink.muted)
            } else {
                val last = readings.firstOrNull { it.vin.equals(targetVin, ignoreCase = true) }
                if (last != null) {
                    InfoRow(
                        stringResource(R.string.rem_odometer_km),
                        last.km.toString(),
                        mono = true,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { odometerFor = targetVin },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.rem_odometer_add), fontSize = 14.sp, color = Ink.text) }
            }
        }

        // ------------------------------------------------ تذكير بالإشعار
        SectionTitle(stringResource(R.string.rem_notifications))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rem_notifications), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.rem_notifications_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = notificationsOn,
                    onCheckedChange = { enabled ->
                        when {
                            !enabled -> vm.setReminderNotifications(false)
                            Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED ->
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> vm.setReminderNotifications(true)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
        }
        if (deniedNotice) {
            Text(
                stringResource(R.string.rem_notifications_denied),
                fontSize = 13.sp,
                color = Ink.warn,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        notices?.let { res ->
            Text(
                stringResource(res),
                fontSize = 13.sp,
                color = Ink.warn,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
    }

    if (adding) {
        ReminderEditor(
            reminder = null,
            vin = vin ?: vehicles.firstOrNull()?.vin.orEmpty(),
            today = today,
            onDismiss = { adding = false },
            onSave = { r ->
                vm.saveReminder(r)
                adding = false
            },
        )
    }

    editing?.let { r ->
        ReminderEditor(
            reminder = r,
            vin = r.vin,
            today = today,
            onDismiss = { editing = null },
            onSave = { updated ->
                vm.saveReminder(updated)
                editing = null
            },
        )
    }

    odometerFor?.let { targetVin ->
        OdometerDialog(
            lastKm = readings.firstOrNull { it.vin.equals(targetVin, ignoreCase = true) }?.km,
            onDismiss = { odometerFor = null },
            onSave = { km, approve ->
                vm.saveOdometerReading(targetVin, km, approve)
                odometerFor = null
            },
        )
    }
}

/** بطاقة تذكير: حالته واستحقاقه وآخر قراءة وإجراءاته. */
@Composable
private fun ReminderCard(
    reminder: Reminder,
    evaluation: com.obddoctor.data.ReminderEvaluation,
    zone: ZoneId,
    dateFormat: DateTimeFormatter,
    phone: String,
    onSnooze: (Long) -> Unit,
    onRenew: (Long?) -> Unit,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onCall: (String) -> Unit,
    onWhatsApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDelete by remember { mutableStateOf(false) }

    Card(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    if (reminder.kind == ReminderKind.FOLLOW_UP) R.string.rem_kind_follow_up else R.string.rem_kind_maintenance,
                ),
                fontSize = 15.sp,
                color = Ink.text,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Pill(
                stringResource(urgencyRes(evaluation.urgency)),
                urgencyColor(evaluation.urgency),
            )
        }
        if (reminder.note.isNotBlank()) {
            Text(
                reminder.note,
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (reminder.kind == ReminderKind.MAINTENANCE && reminder.customLabel.isNotBlank()) {
            Text(
                reminder.customLabel,
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        evaluation.dueEpochDay?.let { due ->
            InfoRow(
                stringResource(R.string.rem_due_date),
                dateFormat.format(LocalDate.ofEpochDay(due)),
                valueColor = if (evaluation.urgency == ReminderUrgency.OVERDUE) Ink.bad else Ink.text,
                mono = true,
            )
        }
        evaluation.dueKm?.let { due ->
            InfoRow(
                stringResource(R.string.rem_interval_km),
                due.toString(),
                mono = true,
            )
        }
        reminder.snoozedUntilEpochDay?.let { until ->
            Text(
                stringResource(
                    R.string.rem_snoozed_until,
                    dateFormat.format(LocalDate.ofEpochDay(until)),
                ),
                fontSize = 12.sp,
                color = Ink.warn,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        evaluation.latestReading?.let { reading ->
            Text(
                stringResource(
                    R.string.rem_last_reading,
                    reading.km.toString(),
                    dateFormat.format(
                        Instant.ofEpochMilli(reading.at).atZone(zone).toLocalDate(),
                    ),
                ) + if (evaluation.readingStale) " (" + stringResource(R.string.rem_reading_old) + ")" else "",
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (evaluation.noNewReading) {
            Text(
                stringResource(R.string.rem_state_no_reading),
                fontSize = 12.sp,
                color = Ink.warn,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (reminder.status != ReminderStatus.OPEN) {
            Text(
                stringResource(
                    if (reminder.status == ReminderStatus.DONE) R.string.rem_status_done else R.string.rem_status_dismissed,
                ),
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        if (reminder.status == ReminderStatus.OPEN) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onSnooze(1L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.rem_snooze_day), fontSize = 12.sp, color = Ink.text) }
                OutlinedButton(
                    onClick = { onSnooze(7L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.rem_snooze_week), fontSize = 12.sp, color = Ink.text) }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (reminder.kind == ReminderKind.MAINTENANCE) {
                    OutlinedButton(
                        onClick = { onRenew(evaluation.latestReading?.km) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.rem_done_renew), fontSize = 12.sp, color = Ink.ok) }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.rem_dismiss), fontSize = 12.sp, color = Ink.warn) }
            }
        }
        if (phone.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onCall(phone) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.rem_call), fontSize = 12.sp, color = Ink.text) }
                OutlinedButton(
                    onClick = { onWhatsApp(phone) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.rem_whatsapp), fontSize = 12.sp, color = Ink.text) }
            }
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { confirmDelete = true }) {
            Text(stringResource(R.string.qt_delete), fontSize = 12.sp, color = Ink.bad)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.qt_delete), color = Ink.text, fontSize = 19.sp) },
            text = { Text(stringResource(R.string.rem_empty), color = Ink.muted, fontSize = 15.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.qt_delete), color = Ink.bad, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
                }
            },
        )
    }
}

/** نص الحالة بلغة الواجهة. */
private fun urgencyRes(urgency: ReminderUrgency): Int = when (urgency) {
    ReminderUrgency.OVERDUE -> R.string.rem_state_overdue
    ReminderUrgency.DUE -> R.string.rem_state_due
    ReminderUrgency.SOON -> R.string.rem_state_soon
    ReminderUrgency.OK -> R.string.rem_state_ok
}

/** لون حالة التذكير. */
private fun urgencyColor(urgency: ReminderUrgency): androidx.compose.ui.graphics.Color = when (urgency) {
    ReminderUrgency.OVERDUE -> Ink.bad
    ReminderUrgency.DUE -> Ink.warn
    ReminderUrgency.SOON -> Ink.accent
    ReminderUrgency.OK -> Ink.ok
}

/**
 * محرّر التذكير: متابعة (نص + تاريخ سريع) أو صيانة (فاصل وأشهر).
 *
 * قيم الصيانة المعروضة **اقتراح** قابل للتعديل، لا حقائق.
 */
@Composable
private fun ReminderEditor(
    reminder: Reminder?,
    vin: String,
    today: Long,
    onDismiss: () -> Unit,
    onSave: (Reminder) -> Unit,
) {
    var kind by remember { mutableStateOf(reminder?.kind ?: ReminderKind.FOLLOW_UP) }
    var note by remember { mutableStateOf(reminder?.note.orEmpty()) }
    var dueOffset by remember {
        mutableStateOf(
            if (reminder?.dueEpochDay != null) (reminder.dueEpochDay - today).toInt() else 7,
        )
    }
    var category by remember { mutableStateOf(reminder?.category ?: MaintenanceCategory.OIL) }
    var label by remember { mutableStateOf(reminder?.customLabel.orEmpty()) }
    var intervalKm by remember {
        mutableStateOf(
            reminder?.intervalKm?.toString()
                ?: if (category == MaintenanceCategory.OIL) ReminderDefaults.OIL_KM.toString() else "",
        )
    }
    var intervalMonths by remember {
        mutableStateOf(
            reminder?.intervalMonths?.toString()
                ?: if (category == MaintenanceCategory.OIL) ReminderDefaults.OIL_MONTHS.toString() else "",
        )
    }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text(stringResource(R.string.rem_new), color = Ink.text, fontSize = 19.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(
                        stringResource(R.string.rem_kind_follow_up), kind == ReminderKind.FOLLOW_UP,
                        Ink.accent, Modifier.weight(1f), compact = true,
                    ) {
                        kind = ReminderKind.FOLLOW_UP
                        intervalKm = ""
                        intervalMonths = ""
                    }
                    ChoiceChip(
                        stringResource(R.string.rem_kind_maintenance), kind == ReminderKind.MAINTENANCE,
                        Ink.accent, Modifier.weight(1f), compact = true,
                    ) {
                        kind = ReminderKind.MAINTENANCE
                        if (intervalKm.isBlank() && intervalMonths.isBlank()) {
                            intervalKm = ReminderDefaults.OIL_KM.toString()
                            intervalMonths = ReminderDefaults.OIL_MONTHS.toString()
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                FormField(
                    note,
                    { note = Fields.line(it, 200) },
                    stringResource(R.string.rem_note),
                )
                Spacer(Modifier.height(10.dp))

                if (kind == ReminderKind.FOLLOW_UP) {
                    Text(
                        stringResource(R.string.rem_due_date),
                        fontSize = 13.sp,
                        color = Ink.muted,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 7, 14, 30).forEach { days ->
                            ChoiceChip(
                                contextLabel(days),
                                dueOffset == days,
                                Ink.accent,
                                Modifier.weight(1f),
                                compact = true,
                            ) { dueOffset = days }
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.rem_category),
                        fontSize = 13.sp,
                        color = Ink.muted,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoiceChip(
                            stringResource(R.string.rem_cat_oil), category == MaintenanceCategory.OIL,
                            Ink.accent, Modifier.weight(1f), compact = true,
                        ) {
                            category = MaintenanceCategory.OIL
                            intervalKm = ReminderDefaults.OIL_KM.toString()
                            intervalMonths = ReminderDefaults.OIL_MONTHS.toString()
                            label = ""
                        }
                        ChoiceChip(
                            stringResource(R.string.rem_cat_battery), category == MaintenanceCategory.BATTERY,
                            Ink.accent, Modifier.weight(1f), compact = true,
                        ) {
                            category = MaintenanceCategory.BATTERY
                            intervalKm = ""
                            intervalMonths = ReminderDefaults.BATTERY_MONTHS.toString()
                            label = ""
                        }
                        ChoiceChip(
                            stringResource(R.string.rem_cat_other), category == MaintenanceCategory.OTHER,
                            Ink.accent, Modifier.weight(1f), compact = true,
                        ) {
                            category = MaintenanceCategory.OTHER
                            intervalKm = ""
                            intervalMonths = ""
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.rem_suggestion),
                        fontSize = 12.sp,
                        color = Ink.muted,
                    )
                    Spacer(Modifier.height(4.dp))
                    FormField(
                        intervalKm,
                        { intervalKm = it.filter { c -> c.isDigit() }.take(7) },
                        stringResource(R.string.rem_interval_km),
                        keyboard = KeyboardType.Number,
                    )
                    Spacer(Modifier.height(8.dp))
                    FormField(
                        intervalMonths,
                        { intervalMonths = it.filter { c -> c.isDigit() }.take(3) },
                        stringResource(R.string.rem_interval_months),
                        keyboard = KeyboardType.Number,
                    )
                    Spacer(Modifier.height(8.dp))
                    FormField(
                        label,
                        { label = Fields.line(it, WorkDocLimits.TITLE_MAX) },
                        stringResource(R.string.rem_custom_label),
                    )
                }
                if (error) {
                    Text(
                        stringResource(R.string.rem_interval_required),
                        fontSize = 12.sp,
                        color = Ink.bad,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val km = intervalKm.toIntOrNull()
                val months = intervalMonths.toIntOrNull()
                val valid = if (kind == ReminderKind.FOLLOW_UP) {
                    true
                } else {
                    (km != null && km > 0) || (months != null && months > 0)
                }
                if (!valid) {
                    error = true
                    return@TextButton
                }
                val now = System.currentTimeMillis()
                val built = reminder?.copy(
                    kind = kind,
                    note = note,
                    dueEpochDay = if (kind == ReminderKind.FOLLOW_UP) today + dueOffset else null,
                    category = category,
                    customLabel = label,
                    baseKm = reminder.baseKm,
                    baseEpochDay = reminder.baseEpochDay,
                    intervalKm = km,
                    intervalMonths = months,
                ) ?: Reminder(
                    id = Ids.newId("rem", now),
                    vin = vin,
                    kind = kind,
                    note = note,
                    dueEpochDay = if (kind == ReminderKind.FOLLOW_UP) today + dueOffset else null,
                    category = category,
                    customLabel = label,
                    baseKm = null,
                    baseEpochDay = today,
                    intervalKm = km,
                    intervalMonths = months,
                    status = ReminderStatus.OPEN,
                    snoozedUntilEpochDay = null,
                    createdAt = now,
                    doneAt = null,
                )
                onSave(built)
            }) { Text(stringResource(R.string.qt_save), color = Ink.accent, fontSize = 16.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
            }
        },
    )
}

/** نص الزر السريع للتاريخ. */
@Composable
private fun contextLabel(days: Int): String = when (days) {
    3 -> stringResource(R.string.rem_quick_3d)
    7 -> stringResource(R.string.rem_quick_7d)
    14 -> stringResource(R.string.rem_quick_14d)
    else -> stringResource(R.string.rem_quick_30d)
}

/**
 * حوار إضافة قراءة عداد.
 *
 * القراءة الأقل من آخر قراءة لا تُحفظ إلا بموافقة صريحة (تصحيح).
 */
@Composable
private fun OdometerDialog(
    lastKm: Long?,
    onDismiss: () -> Unit,
    onSave: (Long, Boolean) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var needsApproval by remember { mutableStateOf(false) }

    val parsed = text.filter { c -> c.isDigit() }.toLongOrNull()
    val lower = parsed != null && lastKm != null && parsed < lastKm

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text(stringResource(R.string.rem_odometer_add), color = Ink.text, fontSize = 19.sp) },
        text = {
            Column {
                FormField(
                    text,
                    { text = it.filter { c -> c.isDigit() }.take(9) },
                    stringResource(R.string.rem_odometer_km),
                    keyboard = KeyboardType.Number,
                )
                if (needsApproval) {
                    Text(
                        stringResource(R.string.rem_odometer_lower_body, lastKm.toString()),
                        fontSize = 13.sp,
                        color = Ink.warn,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (lower && !needsApproval) {
                    needsApproval = true
                    return@TextButton
                }
                val km = parsed ?: return@TextButton
                onSave(km, needsApproval)
            }) { Text(stringResource(R.string.qt_save), color = Ink.accent, fontSize = 16.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
            }
        },
    )
}

/** يفتح تطبيق الاتصال (ACTION_DIAL بلا صلاحية اتصال). */
private fun dialPhone(context: android.content.Context, phone: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))))
    }
}
