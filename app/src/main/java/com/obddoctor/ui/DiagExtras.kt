package com.obddoctor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.DiagUi
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Pid
import com.obddoctor.obd.Readiness
import com.obddoctor.obd.ReadinessState
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.report.CustomerInput
import java.util.Locale

/** «جاهز للفحص»: لمبة المحرك مطفأة، لا أكواد، وكل المراقبات المدعومة مكتملة. d = null → لا توجد بيانات بعد. */
@Composable
fun InspectionBanner(d: DiagUi?) {
    val known = d != null && d.done && !d.error
    // قاعدة «جاهز للفحص» واحدة في كل التطبيق: [Readiness.evaluate]
    val state = if (d != null && known) {
        Readiness.evaluate(known, d.readiness, d.mil, d.dtcCount).state
    } else {
        ReadinessState.UNKNOWN
    }
    val ready = state == ReadinessState.READY
    val color = when {
        !known -> Ink.muted
        ready -> Ink.ok
        else -> Ink.warn
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(110.dp).border(BorderStroke(7.dp, color), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (!known || ready) R.drawable.ic_check else R.drawable.ic_close),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(56.dp),
            )
        }
        Text(
            stringResource(
                when {
                    !known -> R.string.diag_insp_na
                    state == ReadinessState.READY -> R.string.diag_insp_ready
                    else -> R.string.diag_insp_not_ready
                },
            ),
            fontSize = 22.sp,
            color = Ink.text,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            stringResource(R.string.diag_insp_note),
            fontSize = 14.sp,
            color = Ink.textDim,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
        )
    }
}

fun statusText(s: Int, ready: String, notReady: String, off: String) =
    when (s) { 2 -> ready; 1 -> notReady; else -> off }

@Composable
fun midName(mid: Int): String = when (mid) {
    in 0x01..0x04 -> stringResource(R.string.mid_o2_b1, mid)
    in 0x05..0x08 -> stringResource(R.string.mid_o2_b2, mid - 4)
    0x21 -> stringResource(R.string.mid_cat1)
    0x22 -> stringResource(R.string.mid_cat2)
    0x31 -> stringResource(R.string.mid_egr1)
    0x32 -> stringResource(R.string.mid_egr2)
    0x39 -> stringResource(R.string.mid_evap_0040)
    0x3A -> stringResource(R.string.mid_evap_0020)
    0x3B -> stringResource(R.string.mid_evap_0090)
    0x3C -> stringResource(R.string.mid_evap_0150)
    in 0x41..0x48 -> stringResource(R.string.mid_o2_heat, mid - 0x40)
    0xA1 -> stringResource(R.string.mid_random_general)
    in 0xA2..0xAC -> stringResource(R.string.mid_random_cyl, mid - 0xA1)
    else -> String.format(Locale.US, "MID %02X", mid)
}


/** صفوف جاهزية المراقبات (جاهز / غير جاهز / غير مدعوم). */
@Composable
fun ReadinessRows(list: List<Pair<Int, Int>>?) {
    val na = stringResource(R.string.diag_na)
    val ready = stringResource(R.string.diag_ready)
    val notReady = stringResource(R.string.diag_not_ready)
    val off = stringResource(R.string.diag_not_supported)
    Card {
        if (list.isNullOrEmpty()) {
            Text(na, fontSize = 14.sp, color = Ink.muted)
        } else {
            list.forEach { (name, st) ->
                InfoRow(
                    stringResource(name),
                    statusText(st, ready, notReady, off),
                    when (st) { 2 -> Ink.ok; 1 -> Ink.warn; else -> Ink.muted },
                )
            }
        }
    }
}

/**
 * تفاصيل «مراقبات الجاهزية»: الحالة الملوّنة وعدّاد الجاهزية، ثم شرح كل
 * مراقب غير مكتمل، ثم دورة القيادة الحالية.
 */
@Composable
fun ReadinessDetail(d: DiagUi, vm: ObdViewModel) {
    var showSummary by remember { mutableStateOf(false) }
    val known = d.done && !d.error
    val result = Readiness.evaluate(known, if (known) d.readiness else emptyList(), d.mil, d.dtcCount)
    val color = when (result.state) {
        ReadinessState.READY -> Ink.ok
        // اللمبة المضاءة أو الأكواد: سبب أحمر، وإلا فمراقب غير مكتمل (أصفر)
        ReadinessState.NOT_READY -> if (known && (d.mil || d.dtcCount > 0)) Ink.bad else Ink.warn
        ReadinessState.UNKNOWN -> Ink.muted
    }
    SectionTitle(stringResource(R.string.diag_readiness))
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(
                    when (result.state) {
                        ReadinessState.READY -> R.string.rdy_state_ready
                        ReadinessState.NOT_READY -> R.string.rdy_state_not_ready
                        ReadinessState.UNKNOWN -> R.string.rdy_state_unknown
                    },
                ),
                fontSize = 18.sp,
                color = color,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        val supported = result.ready.size + result.notReady.size
        InfoRow(
            stringResource(R.string.rdy_count_label),
            if (known && supported > 0) {
                stringResource(R.string.diag_ready_of, result.ready.size, supported)
            } else {
                stringResource(R.string.diag_na)
            },
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(
                stringResource(if (d.mil) R.string.faults_mil_on else R.string.faults_mil_off),
                if (known && d.mil) Ink.bad else Ink.muted,
            )
            Pill(
                stringResource(R.string.diag_count) + ": " + d.dtcCount,
                if (known && d.dtcCount > 0) Ink.warn else Ink.muted,
            )
        }
    }

    if (result.notReady.isNotEmpty()) {
        SectionTitle(stringResource(R.string.rdy_not_ready_section))
        Card {
            result.notReady.forEach { nameRes ->
                Text(stringResource(nameRes), fontSize = 14.sp, color = Ink.text)
                Readiness.readinessHint(nameRes)?.let { hint ->
                    Text(
                        stringResource(hint),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
        }
    }

    Text(
        stringResource(R.string.rdy_clear_note),
        fontSize = 12.sp,
        color = Ink.muted,
        modifier = Modifier.padding(top = 8.dp),
    )

    SectionTitle(stringResource(R.string.diag_cycle))
    ReadinessRows(if (known) d.thisCycle else null)

    Spacer(Modifier.height(12.dp))
    OutlinedButton(
        onClick = { showSummary = true },
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.rdy_send_customer), fontSize = 14.sp, color = Ink.text) }

    if (showSummary) {
        var summaryInput by remember { mutableStateOf<CustomerInput?>(null) }
        LaunchedEffect(Unit) {
            summaryInput = liveCustomerInput(vm)
        }
        summaryInput?.let {
            CustomerSummaryDialog(
                input = it,
                phone = customerPhone(vm),
                onDismiss = { showSummary = false },
            )
        }
    }
}

/** تفاصيل «المراقبات التشخيصية» (الوضع 06). */
@Composable
fun MonitorsDetail(d: DiagUi) {
    val tests = d.tests
    Card {
        if (tests.isNullOrEmpty()) {
            Text(stringResource(R.string.diag_na), fontSize = 14.sp, color = Ink.muted)
        } else {
            Text(stringResource(R.string.diag_mode06_note), fontSize = 12.sp, color = Ink.muted)
            tests.forEach { t ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            midName(t.mid) + String.format(Locale.US, "  (TID %02X)", t.tid),
                            fontSize = 14.sp,
                            color = Ink.textDim,
                            modifier = Modifier.weight(1f),
                        )
                        Pill(
                            stringResource(if (t.failed) R.string.diag_fail else R.string.diag_pass),
                            if (t.failed) Ink.bad else Ink.ok,
                        )
                    }
                    Text(
                        "${t.value}  •  " + stringResource(R.string.diag_min_max, t.min, t.max),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        fontFamily = Mono,
                    )
                }
            }
        }
    }
}

/** تفاصيل «عدّادات الأداء». */
@Composable
fun CountersDetail(d: DiagUi) {
    val counters = d.counters
    Card {
        if (counters.isNullOrEmpty()) {
            Text(stringResource(R.string.diag_na), fontSize = 14.sp, color = Ink.muted)
        } else {
            counters.forEach { (name, v) -> InfoRow(stringResource(name), v.toString(), mono = true) }
        }
    }
}

/** تفاصيل «بيانات تشغيل السيارة». */
@Composable
fun OpDataDetail(d: DiagUi, prefs: UnitPrefs = UnitPrefs()) {
    Card {
        if (d.opData.isEmpty()) {
            Text(stringResource(R.string.diag_na), fontSize = 14.sp, color = Ink.muted)
        } else {
            d.opData.forEach { (p: Pid, v) ->
                InfoRow(
                    stringResource(p.labelRes),
                    String.format(
                        Locale.US, "%.0f %s",
                        displayValue(p, v, prefs) ?: v, displayUnit(p, prefs),
                    ).trim(),
                    mono = true,
                )
            }
        }
    }
}

/** تفاصيل «روتينات الخدمة» (للعرض فقط). */
@Composable
fun ServiceDetail(d: DiagUi) {
    val svc = d.serviceCount
    Card {
        InfoRow(
            stringResource(R.string.diag_t_service),
            svc?.toString() ?: stringResource(R.string.diag_na),
            mono = true,
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.diag_service_note), fontSize = 13.sp, color = Ink.muted)
    }
}

/** تفاصيل «معلومات وحدة التحكم»: لمبة المحرك، الأكواد، الجهد، VIN، وإطار التجميد. */
@Composable
fun UnitDetail(d: DiagUi, prefs: UnitPrefs = UnitPrefs()) {
    Card {
        if (!d.done) {
            Text(stringResource(R.string.diag_na), fontSize = 14.sp, color = Ink.muted)
        } else {
            if (d.error) {
                Text(stringResource(R.string.read_failed), fontSize = 14.sp, color = Ink.warn)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.diag_status),
                        fontSize = 16.sp,
                        color = Ink.text,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Pill(
                        if (d.mil) stringResource(R.string.faults_mil_on) else stringResource(R.string.faults_mil_off),
                        if (d.mil) Ink.bad else Ink.ok,
                    )
                }
                Spacer(Modifier.height(4.dp))
                InfoRow(stringResource(R.string.diag_count), d.dtcCount.toString(), mono = true)
                InfoRow(
                    stringResource(R.string.diag_complete),
                    if (d.monitorsComplete) stringResource(R.string.yes) else stringResource(R.string.no),
                    if (d.monitorsComplete) Ink.ok else Ink.warn,
                )
                InfoRow(
                    stringResource(R.string.diag_incomplete),
                    if (d.monitorsIncomplete) stringResource(R.string.yes) else stringResource(R.string.no),
                    if (d.monitorsIncomplete) Ink.warn else Ink.muted,
                )
            }
            d.voltage?.let { InfoRow(stringResource(R.string.diag_voltage), String.format(Locale.US, "%.2f V", it), mono = true) }
            d.vin?.let { InfoRow(stringResource(R.string.diag_vin), it, mono = true) }
        }
    }
    SectionTitle(stringResource(R.string.diag_freeze))
    Card {
        val frameCode = d.freezeDtc
        if (frameCode != null) {
            InfoRow(stringResource(R.string.freeze_trigger_code), frameCode, valueColor = Ink.warn, mono = true)
            DtcDb.find(frameCode)?.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, fontSize = 13.sp, color = Ink.muted)
            }
        }
        if (d.freeze.isEmpty()) {
            if (frameCode == null) Text(stringResource(R.string.diag_empty), fontSize = 13.sp, color = Ink.muted)
        } else {
            d.freeze.forEach { (p, v) ->
                InfoRow(
                    stringResource(p.labelRes),
                    String.format(
                        Locale.US, "%.1f %s",
                        displayValue(p, v, prefs) ?: v, displayUnit(p, prefs),
                    ),
                    mono = true,
                )
            }
        }
    }
}
