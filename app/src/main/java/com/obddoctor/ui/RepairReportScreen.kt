package com.obddoctor.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.obd.Pid
import com.obddoctor.obd.TrimStep
import com.obddoctor.report.BeforeAfter
import com.obddoctor.report.BatteryMetric
import com.obddoctor.report.CompareStatus
import com.obddoctor.report.CustomerInput
import com.obddoctor.report.RepairComparison
import com.obddoctor.report.RepairReport
import com.obddoctor.report.RepairVerdict
import com.obddoctor.report.compareRepair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * شاشة «قبل / بعد الإصلاح»: الحكم على العطل، ثم إنشاء PDF ومشاركته مع الزبون.
 */
@Composable
fun RepairReportScreen(vm: ObdViewModel, beforeId: String, afterId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val log by vm.faultLog.collectAsStateWithLifecycle()
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val before = log.firstOrNull { it.id == beforeId }
    val after = log.firstOrNull { it.id == afterId }
    var busy by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.rep2_screen_title), onBack)

        if (before == null || after == null) {
            Card {
                Text(
                    stringResource(R.string.rep2_missing_snapshot),
                    fontSize = 14.sp,
                    color = Ink.muted,
                )
            }
            return@Column
        }

        val cmp = compareRepair(before, after)
        val vin = before.vin.ifBlank { after.vin }
        val profile = vehicles.firstOrNull { it.vin.equals(vin, ignoreCase = true) }

        // ------------------------------------------------------ الحكم
        val verdictColor = when (cmp.verdict) {
            RepairVerdict.FIXED -> Ink.ok
            RepairVerdict.NOT_FIXED -> Ink.bad
            RepairVerdict.NO_FAULTS_BEFORE -> Ink.muted
        }
        val verdictText = when (cmp.verdict) {
            RepairVerdict.FIXED -> stringResource(R.string.rep2_verdict_fixed)
            RepairVerdict.NOT_FIXED -> stringResource(R.string.rep2_verdict_not_fixed)
            RepairVerdict.NO_FAULTS_BEFORE -> stringResource(R.string.rep2_verdict_no_faults)
        }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(verdictColor),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    verdictText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = verdictColor,
                )
            }
            if (cmp.hasRemaining) {
                Text(
                    stringResource(R.string.rep2_remaining_codes, cmp.remaining.joinToString(" , ")),
                    fontSize = 14.sp,
                    color = Ink.bad,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (cmp.hasAdded) {
                Text(
                    stringResource(R.string.rep2_new_codes, cmp.added.joinToString(" , ")),
                    fontSize = 14.sp,
                    color = Ink.warn,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (cmp.cleared.isNotEmpty()) {
                Text(
                    stringResource(R.string.rep2_cleared_codes, cmp.cleared.joinToString(" , ")),
                    fontSize = 14.sp,
                    color = Ink.ok,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // ----------------------------------------- مقارنة القياسات قبل / بعد
        val trimCompare = BeforeAfter.trimCompareFor(vm.fuelTrimFor(vin), before, after)
        val batteryCompare = BeforeAfter.batteryCompareFor(vm.batteryFor(vin), before, after)
        if (trimCompare != null || batteryCompare != null) {
            SectionTitle(stringResource(R.string.ba_section))
            Card {
                trimCompare?.let { t ->
                    InfoRow(
                        stringResource(R.string.ba_trim_label),
                        stringResource(
                            R.string.ba_trim_row,
                            trimValue(t.beforeTotal),
                            trimValue(t.afterTotal),
                        ),
                        valueColor = when (t.status) {
                            CompareStatus.IMPROVED -> Ink.ok
                            CompareStatus.WORSE -> Ink.bad
                            CompareStatus.SAME -> Ink.muted
                        },
                    )
                    Text(
                        stringResource(
                            R.string.ba_ctx,
                            stringResource(if (t.bank == 2) R.string.ft_bank2 else R.string.ft_bank1),
                            stringResource(if (t.step == TrimStep.CRUISE) R.string.ft_step_cruise else R.string.ft_step_idle),
                        ),
                        fontSize = 12.sp,
                        color = Ink.muted,
                    )
                    Text(
                        stringResource(
                            R.string.ba_status,
                            stringResource(
                                when (t.status) {
                                    CompareStatus.IMPROVED -> R.string.ba_status_improved
                                    CompareStatus.SAME -> R.string.ba_status_same
                                    CompareStatus.WORSE -> R.string.ba_status_worse
                                },
                            ),
                        ),
                        fontSize = 12.sp,
                        color = Ink.muted,
                    )
                }
                batteryCompare?.rows?.forEach { row ->
                    InfoRow(
                        stringResource(
                            when (row.metric) {
                                BatteryMetric.CRANKING -> R.string.rep2_battery_cranking
                                BatteryMetric.RUNNING -> R.string.rep2_battery_running
                                BatteryMetric.RUNNING_FAST -> R.string.rep2_battery_running_fast
                            },
                        ),
                        stringResource(
                            R.string.ba_battery_row,
                            String.format(Locale.US, "%.2f V", row.before),
                            String.format(Locale.US, "%.2f V", row.after),
                        ),
                        mono = true,
                    )
                }
            }
        } else if (vm.fuelTrimFor(vin).isNotEmpty() || vm.batteryFor(vin).isNotEmpty()) {
            // ملاحظة للفني فقط: في PDF لا تُعرض (لا مقارنة = لا سطر)
            Card {
                Text(stringResource(R.string.ba_none), fontSize = 13.sp, color = Ink.muted)
            }
        }

        // ------------------------------------------------ معلومات السيارة
        SectionTitle(stringResource(R.string.rep2_vehicle))
        Card {
            if (before.carTitle.isNotBlank()) InfoRow(stringResource(R.string.rep2_car_title), before.carTitle)
            if (vin.isNotBlank()) InfoRow(stringResource(R.string.rep_vin), vin, mono = true)
            profile?.plate?.takeIf { it.isNotBlank() }?.let {
                InfoRow(stringResource(R.string.job_plate), it, mono = true)
            }
            profile?.mileageKm?.takeIf { it > 0L }?.let {
                InfoRow(stringResource(R.string.job_mileage), it.toString())
            }
            profile?.customerName?.takeIf { it.isNotBlank() }?.let {
                InfoRow(stringResource(R.string.rep_customer), it)
            }
        }

        // -------------------------------------------------- أكواد الأعطال
        SectionTitle(stringResource(R.string.rep2_codes_section))
        Card {
            InfoRow(
                stringResource(R.string.rep2_col_before),
                before.codes.joinToString(" , ") { it.code }.ifBlank { stringResource(R.string.rep2_no_codes) },
                mono = true,
            )
            InfoRow(
                stringResource(R.string.rep2_col_after),
                after.codes.joinToString(" , ") { it.code }.ifBlank { stringResource(R.string.rep2_no_codes) },
                mono = true,
            )
        }

        // ----------------------------------------------------- القيم الحية
        val keys = (before.live.keys + after.live.keys).distinct()
        if (keys.isNotEmpty()) {
            SectionTitle(stringResource(R.string.rep2_live_section))
            Card {
                keys.forEach { key ->
                    val pid = Pid.entries.firstOrNull { it.name == key }
                    val name = if (pid != null) stringResource(pid.labelRes) else key
                    InfoRow(
                        name + " — " + stringResource(R.string.rep2_col_before),
                        liveText(pid, before.live[key]),
                        mono = true,
                    )
                    InfoRow(
                        name + " — " + stringResource(R.string.rep2_col_after),
                        liveText(pid, after.live[key]),
                        mono = true,
                    )
                }
            }
        }

        // ------------------------------------------------------- الأزرار
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    val file = buildRepairPdf(context, vm, before, after)
                    busy = false
                    if (file == null) {
                        Toast.makeText(context, R.string.report_failed, Toast.LENGTH_SHORT).show()
                    } else {
                        sharePdf(context, file)
                        Toast.makeText(context, R.string.rep2_pdf_ready, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.rep2_make_pdf), fontSize = 15.sp) }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                scope.launch {
                    busy = true
                    val file = buildRepairPdf(context, vm, before, after)
                    busy = false
                    if (file == null) {
                        Toast.makeText(context, R.string.report_failed, Toast.LENGTH_SHORT).show()
                    } else {
                        val ok = WhatsApp.sharePdf(context, file, shareText(context, cmp), context.getString(R.string.rep2_share_wa))
                        if (!ok) Toast.makeText(context, R.string.wa_share_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.rep2_share_wa), fontSize = 15.sp, color = Ink.text) }

        val phone = profile?.customerPhone.orEmpty()
        if (phone.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    if (!WhatsApp.openChat(context, phone)) {
                        Toast.makeText(context, R.string.wa_not_installed, Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.rep2_open_chat), fontSize = 15.sp, color = Ink.text) }
        }

        // ------------------------------------------- ملخص مبسّط للزبون
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { showSummary = true },
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.cs_button), fontSize = 15.sp, color = Ink.text) }
        Spacer(Modifier.height(28.dp))

        if (showSummary) {
            var summaryInput by remember { mutableStateOf<CustomerInput?>(null) }
            LaunchedEffect(before.id, after.id) {
                summaryInput = repairCustomerInput(vm, before, after)
            }
            summaryInput?.let {
                CustomerSummaryDialog(
                    input = it,
                    phone = phone,
                    onDismiss = { showSummary = false },
                )
            }
        }
    }
}

/** يبني ملف PDF في خيط منفصل (الطباعة لا تعطّل الواجهة). */
private suspend fun buildRepairPdf(
    context: Context,
    vm: ObdViewModel,
    before: FaultSnapshot,
    after: FaultSnapshot,
): File? = withContext(Dispatchers.IO) {
    runCatching { RepairReport.build(context, buildRepairReportData(context, vm, before, after)) }.getOrNull()
}

/** نص قصير يرافق الملف في واتساب. */
private fun shareText(context: Context, cmp: RepairComparison): String {
    val verdict = when (cmp.verdict) {
        RepairVerdict.FIXED -> context.getString(R.string.rep2_verdict_fixed)
        RepairVerdict.NOT_FIXED -> context.getString(R.string.rep2_verdict_not_fixed)
        RepairVerdict.NO_FAULTS_BEFORE -> context.getString(R.string.rep2_verdict_no_faults)
    }
    val codes = if (cmp.hasRemaining) {
        context.getString(R.string.rep2_remaining_codes, cmp.remaining.joinToString(" , "))
    } else {
        context.getString(R.string.rep2_cleared_codes, cmp.cleared.joinToString(" , "))
    }
    return context.getString(R.string.rep2_share_body, verdict, codes)
}

/** قيمة تعديل بنسبة مئوية: إشارة ثم منزلة عشرية واحدة (رمز النسبة من الموارد). */
private fun trimValue(v: Float): String = String.format(Locale.US, "%+.1f", v)

/** قيمة حساس كنص، أو «غير مسجّل» إن لم تُسجَّل في اللقطة. */
private fun liveText(pid: Pid?, value: Float?): String {
    if (value == null) return "—"
    val digits = pid?.digits ?: 2
    val unit = pid?.unit ?: ""
    return String.format(Locale.US, "%." + digits + "f %s", value, unit).trim()
}
