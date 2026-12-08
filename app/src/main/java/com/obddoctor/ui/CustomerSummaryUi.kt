package com.obddoctor.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.VehicleStore
import com.obddoctor.obd.BatteryJudge
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Readiness
import com.obddoctor.obd.ReadinessState
import com.obddoctor.report.BeforeAfter
import com.obddoctor.report.CustomerCode
import com.obddoctor.report.CustomerInput
import com.obddoctor.report.CustomerSummary
import com.obddoctor.report.TextResolver
import com.obddoctor.report.compareRepair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * كود عطل كما يُعرض للزبون: شدّته من قاعدة الأكواد (null إن لم يُعرف).
 *
 * العنوان الإنجليزي المستورد لا يظهر للزبون، والعنوان العربي لا يظهر في
 * النسخة الإنجليزية من التطبيق.
 */
private fun customerCode(code: String, pending: Boolean): CustomerCode {
    val info = DtcDb.find(code)
    return CustomerCode(
        system = code.firstOrNull() ?: 'U',
        severity = info?.severity,
        title = if (DtcDb.englishMode) "" else (info?.title ?: ""),
        pending = pending,
    )
}

/** هل السيارة المتصلة هي نفسها؟ (مطابقة رقم الهيكل بعد التطبيع) */
private fun sameCar(connectedVin: String?, fileVin: String): Boolean {
    val a = connectedVin?.trim().orEmpty()
    val b = fileVin.trim()
    if (a.isEmpty() || b.isEmpty()) return false
    return VehicleStore.normalize(a) == VehicleStore.normalize(b)
}

/**
 * ملخص الزبون من شاشة «قبل / بعد الإصلاح»: اللقطتان المختارتان
 * + مقارنة القياسات + ملف السيارة.
 *
 * القراءة من الملفات في خيط IO (لا على خيط الواجهة).
 */
suspend fun repairCustomerInput(
    vm: ObdViewModel,
    before: FaultSnapshot,
    after: FaultSnapshot,
): CustomerInput = withContext(Dispatchers.IO) {
    val vehicles = vm.vehicles.value
    val workshop = vm.workshop.value
    val diag = vm.diag.value
    val car = vm.car.value
    val vin = before.vin.ifBlank { after.vin }
    val cmp = compareRepair(before, after)
    val trimRecords = vm.fuelTrimFor(vin)
    val batteryRecords = vm.batteryFor(vin)
    val trimPair = BeforeAfter.selectTrimPair(trimRecords, before, after)
    val batteryPair = BeforeAfter.selectBatteryPair(batteryRecords, before, after)
    val profile = vehicles.firstOrNull { it.vin.equals(vin, ignoreCase = true) }
    val active = after.codes
    val remaining = cmp.remaining
        .mapNotNull { c -> active.firstOrNull { it.code == c } }
        .map { customerCode(it.code, it.pending) }
    val added = cmp.added
        .mapNotNull { c -> active.firstOrNull { it.code == c } }
        .map { customerCode(it.code, it.pending) }
    // حكم الوقود: من قياس «بعد الإصلاح» إن وُجد، وإلا من أحدث تحليل محفوظ
    val trimVerdict = trimPair?.second?.verdict ?: trimRecords.firstOrNull()?.verdict
    val batteryRecord = batteryPair?.second ?: batteryRecords.firstOrNull()
    val batteryRating = batteryRecord?.let { BatteryJudge.overall(it.resting, it.cranking, it.running) }
    // جاهزية السيارة المتصلة تدخل فقط إن كانت هي نفسها (مطابقة رقم الهيكل)
    val readiness = if (sameCar(car?.vin ?: diag.vin, vin)) {
        Readiness.evaluate(diag.done && !diag.error, diag.readiness, diag.mil, diag.dtcCount).state
    } else {
        ReadinessState.UNKNOWN
    }
    CustomerInput(
        codesRead = true,
        codes = active.map { customerCode(it.code, it.pending) },
        remaining = remaining,
        added = added,
        verdict = cmp.verdict,
        trimVerdict = trimVerdict,
        batteryRating = batteryRating,
        readiness = readiness,
        customerName = profile?.customerName.orEmpty(),
        workshopName = workshop.name,
        workshopPhone = workshop.phone,
    )
}

/**
 * ملخص الزبون من شاشة الفحص الحي: الأكواد المقروءة + قياسات السيارة + جاهزيتها.
 */
suspend fun liveCustomerInput(vm: ObdViewModel): CustomerInput = withContext(Dispatchers.IO) {
    val faults = vm.faults.value
    val diag = vm.diag.value
    val car = vm.car.value
    val vehicles = vm.vehicles.value
    val workshop = vm.workshop.value
    val vin = car?.vin ?: diag.vin ?: ""
    val profile = if (vin.isBlank()) {
        null
    } else {
        vehicles.firstOrNull { it.vin.equals(vin, ignoreCase = true) }
    }
    val codes = ArrayList<CustomerCode>()
    faults.items.forEach { codes += customerCode(it.code, it.pending) }
    faults.permanent?.forEach { codes += customerCode(it, false) }
    val trimRecords = vm.fuelTrimFor(vin)
    val batteryRecords = vm.batteryFor(vin)
    CustomerInput(
        codesRead = faults.done && !faults.error,
        codes = codes,
        verdict = null,
        trimVerdict = trimRecords.firstOrNull()?.verdict,
        batteryRating = batteryRecords.firstOrNull()
            ?.let { BatteryJudge.overall(it.resting, it.cranking, it.running) },
        readiness = Readiness.evaluate(
            diag.done && !diag.error,
            diag.readiness,
            diag.mil,
            diag.dtcCount,
        ).state,
        customerName = profile?.customerName.orEmpty(),
        workshopName = workshop.name,
        workshopPhone = workshop.phone,
    )
}

/** هاتف الزبون للسيارة المتصلة (فارغ إن لم يكن مسجّلاً). */
@Composable
fun customerPhone(vm: ObdViewModel): String {
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val diag by vm.diag.collectAsStateWithLifecycle()
    val car by vm.car.collectAsStateWithLifecycle()
    val vin = car?.vin ?: diag.vin ?: ""
    val profile = if (vin.isBlank()) {
        null
    } else {
        vehicles.firstOrNull { it.vin.equals(vin, ignoreCase = true) }
    }
    return profile?.customerPhone.orEmpty()
}

/**
 * بطاقة معاينة رسالة الزبون: النص قابل للتعديل قبل الإرسال، وزر «أرسل».
 *
 * عند فشل الفتح تظهر رسائل موجودة سلفاً ([R.string.wa_not_installed]
 * و[R.string.wa_share_failed]).
 */
@Composable
fun CustomerSummaryDialog(input: CustomerInput, phone: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val status = remember(input) { CustomerSummary.evaluate(input) }
    val resolver = TextResolver { res, args ->
        context.getString(res, *args.map { it ?: "" }.toTypedArray())
    }
    var text by remember(input) { mutableStateOf(CustomerSummary.message(input, status, resolver)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text(stringResource(R.string.cs_preview_title), color = Ink.text, fontSize = 19.sp) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = Ink.text),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.cs_preview_hint), fontSize = 12.sp, color = Ink.muted)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val ok = WhatsApp.sendText(context, phone, text)
                    if (!ok) {
                        Toast.makeText(context, R.string.wa_share_failed, Toast.LENGTH_SHORT).show()
                    }
                    onDismiss()
                },
            ) { Text(stringResource(R.string.cs_send), color = Ink.accent, fontSize = 16.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
            }
        },
    )
}
