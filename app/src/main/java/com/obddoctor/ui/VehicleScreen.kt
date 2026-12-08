package com.obddoctor.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.FILTER_ALL
import com.obddoctor.data.Fields
import com.obddoctor.data.JobStatus
import com.obddoctor.data.VehicleProfile
import com.obddoctor.data.VehicleStore
import com.obddoctor.data.matches
import com.obddoctor.obd.Readiness
import com.obddoctor.obd.ReadinessState

/**
 * ملفات السيارات والزبائن: كل سيارة (من رقم الهيكل أو مضافة يدوياً) لها إعداداتها وسجلها،
 * وبيانات زبونها وأمر العمل (المرحلة والملاحظات والأعمال المنجزة).
 */
@Composable
fun VehicleScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val log by vm.faultLog.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<VehicleProfile?>(null) }
    var deleting by remember { mutableStateOf<VehicleProfile?>(null) }
    var jobFor by remember { mutableStateOf<VehicleProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var warnFor by remember { mutableStateOf<VehicleProfile?>(null) }
    var docsFor by remember { mutableStateOf<VehicleProfile?>(null) }

    // جاهزية المراقبات تخص السيارة المتصلة وحدها: لا تُستعمل لغيرها
    val diag by vm.diag.collectAsStateWithLifecycle()
    val car by vm.car.collectAsStateWithLifecycle()
    val connectedVin = car?.vin ?: diag.vin

    fun sameConnected(v: VehicleProfile): Boolean {
        val a = connectedVin?.trim().orEmpty()
        val b = v.vin.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        return VehicleStore.normalize(a) == VehicleStore.normalize(b)
    }

    fun readinessOf(v: VehicleProfile): ReadinessState =
        if (sameConnected(v)) {
            Readiness.evaluate(diag.done && !diag.error, diag.readiness, diag.mil, diag.dtcCount).state
        } else {
            ReadinessState.UNKNOWN
        }

    // مستندات السيارة: تفتح من بطاقة أمر العمل
    docsFor?.let { target ->
        DocumentsScreen(vm, target.vin) { docsFor = null }
        return
    }

    val shown = vehicles.filter { it.matches(query, filter) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.vehicles_title), onBack)

        Button(
            onClick = { adding = true },
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.vehicles_add_manual), fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))

        // البحث والتصفية تظهر فقط حين يوجد ما يُبحث فيه
        if (vehicles.isNotEmpty()) {
            FormField(query, { query = it.take(40) }, stringResource(R.string.vehicles_search))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceChip(
                    stringResource(R.string.job_filter_all), filter == FILTER_ALL, Ink.accent,
                    Modifier.weight(1f), compact = true,
                ) { filter = FILTER_ALL }
                listOf(JobStatus.RECEIVED, JobStatus.INSPECTING, JobStatus.REPAIRED).forEach { s ->
                    ChoiceChip(
                        stringResource(s.labelRes()), filter == s.key, s.color(),
                        Modifier.weight(1f), compact = true,
                    ) { filter = if (filter == s.key) FILTER_ALL else s.key }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (vehicles.isEmpty()) {
            Card { Text(stringResource(R.string.vehicles_empty), fontSize = 14.sp, color = Ink.muted) }
        } else if (shown.isEmpty()) {
            Card { Text(stringResource(R.string.vehicles_no_match), fontSize = 14.sp, color = Ink.muted) }
        } else {
            shown.forEach { v ->
                val vSessions = sessions.count { it.vin == v.vin }
                val vSnaps = log.count { it.vin == v.vin }
                val next = v.jobStatus.next()
                Card(Modifier.padding(bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            v.display,
                            fontSize = 19.sp,
                            color = Ink.text,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (v.jobStatus != JobStatus.NONE) {
                            Pill(stringResource(v.jobStatus.labelRes()), v.jobStatus.color())
                        }
                    }
                    if (!VehicleStore.isManual(v.vin)) {
                        Text(
                            v.vin,
                            fontFamily = Mono,
                            fontSize = 12.sp,
                            color = Ink.muted,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (v.customerName.isNotBlank()) {
                        InfoRow(stringResource(R.string.job_customer), v.customerName)
                    }
                    if (v.customerPhone.isNotBlank()) {
                        InfoRow(stringResource(R.string.job_phone), v.customerPhone, mono = true)
                    }
                    if (v.plate.isNotBlank()) {
                        InfoRow(stringResource(R.string.job_plate), v.plate, mono = true)
                    }
                    if (v.mileageKm > 0L) {
                        InfoRow(stringResource(R.string.job_mileage), v.mileageKm.toString())
                    }
                    if (v.techNotes.isNotBlank()) {
                        Text(
                            v.techNotes,
                            fontSize = 13.sp,
                            color = Ink.muted,
                            maxLines = 2,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    InfoRow(stringResource(R.string.vehicles_sessions_n, vSessions), "")
                    InfoRow(stringResource(R.string.vehicles_snapshots_n, vSnaps), "")
                    if (v.firstSeen > 0) {
                        InfoRow(stringResource(R.string.vehicles_first), stampOf(v.firstSeen), valueColor = Ink.muted)
                    }
                    if (v.lastSeen > 0) {
                        InfoRow(stringResource(R.string.vehicles_last), stampOf(v.lastSeen), valueColor = Ink.muted)
                    }
                    if (v.jobUpdatedAt > 0) {
                        InfoRow(stringResource(R.string.job_updated), stampOf(v.jobUpdatedAt), valueColor = Ink.muted)
                    }
                    Spacer(Modifier.height(8.dp))

                    // أوامر الورشة: تعديل الزبون وأمر العمل، واتصال، ونقل المرحلة بضغطة
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { jobFor = v },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.job_edit), fontSize = 14.sp) }
                        if (v.customerPhone.isNotBlank()) {
                            OutlinedButtonLocal(
                                text = stringResource(R.string.job_call),
                                onClick = { dial(context, v.customerPhone) },
                            )
                        }
                    }
                    if (next != null) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButtonLocal(
                            text = stringResource(R.string.job_move_to, stringResource(next.labelRes())),
                            onClick = {
                                // إنهاء الأمر لا يُنفَّذ قبل التأكيد إن كانت الجاهزية ناقصة
                                if (Readiness.shouldWarnBeforeRepaired(next, readinessOf(v), sameConnected(v))) {
                                    warnFor = v
                                } else {
                                    vm.advanceJob(v.vin)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (next == JobStatus.REPAIRED && readinessOf(v) == ReadinessState.UNKNOWN) {
                            Text(
                                stringResource(R.string.rdy_unknown_note),
                                fontSize = 12.sp,
                                color = Ink.muted,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButtonLocal(
                        text = stringResource(R.string.qt_open_vehicle),
                        onClick = { docsFor = v },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButtonLocal(
                            text = stringResource(R.string.vehicles_rename),
                            onClick = { editing = v },
                        )
                        OutlinedButtonLocal(
                            text = stringResource(R.string.vehicles_apply),
                            onClick = { vm.selectVehicle(v.vin) },
                        )
                        TextButton(onClick = { deleting = v }) {
                            Text(
                                stringResource(R.string.vehicles_delete),
                                fontSize = 14.sp,
                                color = Ink.bad,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    editing?.let { target ->
        var name by remember(target.vin) { mutableStateOf(target.nickname) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.vehicles_rename), color = Ink.text, fontSize = 20.sp) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = Ink.text),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameVehicle(target.vin, name)
                    editing = null
                }) { Text(stringResource(R.string.vehicles_save), color = Ink.accent, fontSize = 17.sp) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.vehicles_delete_title), color = Ink.text, fontSize = 20.sp) },
            text = {
                Text(
                    stringResource(R.string.vehicles_delete_body, target.display),
                    color = Ink.muted,
                    fontSize = 16.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteVehicle(target.vin)
                    deleting = null
                }) { Text(stringResource(R.string.vehicles_delete_confirm), color = Ink.bad, fontSize = 17.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }

    if (adding) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.vehicles_add_manual), color = Ink.text, fontSize = 20.sp) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.vehicles_add_manual_hint),
                        color = Ink.muted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    FormField(title, { title = Fields.line(it, Fields.MAX_NAME) }, stringResource(R.string.vehicles_manual_name))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        // بعد الإنشاء نفتح أمر العمل مباشرة ليُدخل الفني بيانات الزبون
                        vm.addManualVehicle(title) { created -> if (created != null) jobFor = created }
                        adding = false
                    },
                ) { Text(stringResource(R.string.vehicles_save), color = Ink.accent, fontSize = 17.sp) }
            },
            dismissButton = {
                TextButton(onClick = { adding = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }

    warnFor?.let { target ->
        val result = if (sameConnected(target)) {
            Readiness.evaluate(diag.done && !diag.error, diag.readiness, diag.mil, diag.dtcCount)
        } else {
            null
        }
        AlertDialog(
            onDismissRequest = { warnFor = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.rdy_warn_title), color = Ink.text, fontSize = 19.sp) },
            text = {
                Column {
                    Text(stringResource(R.string.rdy_warn_body), color = Ink.muted, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    val notReady = result?.notReady.orEmpty()
                    notReady.forEach { nameRes ->
                        Text("• " + stringResource(nameRes), color = Ink.text, fontSize = 14.sp)
                    }
                    if (notReady.isEmpty()) {
                        if (diag.mil) {
                            Text(stringResource(R.string.faults_mil_on), color = Ink.bad, fontSize = 14.sp)
                        }
                        if (diag.dtcCount > 0) {
                            Text(
                                stringResource(R.string.diag_count) + ": " + diag.dtcCount,
                                color = Ink.warn,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                // «إلغاء» هو الزر الافتراضي: لا يتغيّر شيء إلا بتأكيد صريح
                TextButton(onClick = { warnFor = null }) {
                    Text(stringResource(R.string.rdy_warn_cancel), color = Ink.text, fontSize = 15.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        vm.advanceJob(target.vin)
                        warnFor = null
                    },
                ) { Text(stringResource(R.string.rdy_warn_proceed), color = Ink.warn, fontSize = 15.sp) }
            },
        )
    }

    jobFor?.let { target ->
        JobDialog(
            target = target,
            onDismiss = { jobFor = null },
            onSave = { name, phone, plate, mileage, status, notes, work ->
                vm.updateJob(target.vin, name, phone, plate, mileage, status, notes, work)
                jobFor = null
            },
        )
    }
}

/** حوار الزبون وأمر العمل: الاسم والهاتف والمرحلة وملاحظات الفني والأعمال المنجزة. */
@Composable
private fun JobDialog(
    target: VehicleProfile,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String, plate: String, mileage: Long, status: JobStatus, notes: String, work: String) -> Unit,
) {
    var name by remember(target.vin) { mutableStateOf(target.customerName) }
    var phone by remember(target.vin) { mutableStateOf(target.customerPhone) }
    var plate by remember(target.vin) { mutableStateOf(target.plate) }
    var mileage by remember(target.vin) { mutableStateOf(if (target.mileageKm > 0) target.mileageKm.toString() else "") }
    // سيارة جديدة بلا أمر: نبدأها من «استلام» لأن فتح الحوار يعني أن الورشة استلمتها
    var status by remember(target.vin) {
        mutableStateOf(if (target.jobStatus == JobStatus.NONE) JobStatus.RECEIVED else target.jobStatus)
    }
    var notes by remember(target.vin) { mutableStateOf(target.techNotes) }
    var work by remember(target.vin) { mutableStateOf(target.workDone) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text(target.display, color = Ink.text, fontSize = 20.sp, maxLines = 1) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FormField(name, { name = Fields.line(it, Fields.MAX_NAME) }, stringResource(R.string.job_customer))
                Spacer(Modifier.height(8.dp))
                FormField(
                    phone,
                    { phone = Fields.phone(it) },
                    stringResource(R.string.job_phone),
                    keyboard = KeyboardType.Phone,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField(
                        plate,
                        { plate = Fields.line(it, Fields.MAX_PLATE) },
                        stringResource(R.string.job_plate),
                        modifier = Modifier.weight(1f),
                    )
                    FormField(
                        mileage,
                        { mileage = it.filter { c -> c.isDigit() }.take(9) },
                        stringResource(R.string.job_mileage),
                        modifier = Modifier.weight(1f),
                        keyboard = KeyboardType.Number,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.job_status), fontSize = 14.sp, color = Ink.muted)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(JobStatus.RECEIVED, JobStatus.INSPECTING, JobStatus.REPAIRED).forEach { s ->
                        ChoiceChip(
                            stringResource(s.labelRes()), status == s, s.color(),
                            Modifier.weight(1f), compact = true,
                        ) { status = s }
                    }
                }
                Spacer(Modifier.height(12.dp))
                FormField(
                    notes, { notes = it.take(Fields.MAX_NOTES) }, stringResource(R.string.job_tech_notes),
                    singleLine = false, minLines = 3,
                )
                Spacer(Modifier.height(8.dp))
                FormField(
                    work, { work = it.take(Fields.MAX_NOTES) }, stringResource(R.string.job_work_done),
                    singleLine = false, minLines = 3,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, phone, plate, mileage.toLongOrNull() ?: 0L, status, notes, work) }) {
                Text(stringResource(R.string.vehicles_save), color = Ink.accent, fontSize = 17.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
            }
        },
    )
}

/** يفتح تطبيق الاتصال برقم الزبون (ACTION_DIAL لا يحتاج صلاحية ولا يتصل تلقائياً). */
private fun dial(context: android.content.Context, phone: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))))
    }
}

@Composable
private fun OutlinedButtonLocal(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier,
    ) {
        Text(text, fontSize = 14.sp, color = Ink.text)
    }
}
