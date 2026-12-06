package com.obddoctor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.DiagUi
import com.obddoctor.R
import com.obddoctor.obd.Pid
import com.obddoctor.obd.UnitPrefs
import java.util.Locale

/** «جاهز للفحص»: لمبة المحرك مطفأة، لا أكواد، وكل المراقبات المدعومة مكتملة. d = null → لا توجد بيانات بعد. */
@Composable
fun InspectionBanner(d: DiagUi?) {
    val known = d != null && d.done && !d.error
    val ready = known && !d!!.mil && d.dtcCount == 0 && d.monitorsComplete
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
                    ready -> R.string.diag_insp_ready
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

/** تفاصيل «مراقبات الجاهزية»: منذ آخر مسح + دورة القيادة الحالية. */
@Composable
fun ReadinessDetail(d: DiagUi) {
    SectionTitle(stringResource(R.string.diag_readiness))
    ReadinessRows(if (d.done && !d.error) d.readiness else null)
    SectionTitle(stringResource(R.string.diag_cycle))
    ReadinessRows(if (d.done && !d.error) d.thisCycle else null)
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
        if (d.freeze.isEmpty()) {
            Text(stringResource(R.string.diag_empty), fontSize = 13.sp, color = Ink.muted)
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
