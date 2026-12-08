package com.obddoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.FuelTrimStage
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.data.MeasurePhase
import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.FuelTrimAnalysis
import com.obddoctor.obd.FuelTrimConfig
import com.obddoctor.obd.FuelTrimResult
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimBlockReason
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimSample
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import java.util.Locale

/**
 * تحليل تعديل الوقود: قياس على خطوتين ثم حكم وأسباب محتملة.
 *
 * الواجهة تعرض فقط: المنطق كله في [com.obddoctor.obd.FuelTrimAnalysis]
 * (دوال خالصة)، والقراءة من السيارة في ObdViewModel.
 */
@Composable
fun FuelTrimScreen(vm: ObdViewModel, vin: String, onBack: () -> Unit) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val ui by vm.fuelTrim.collectAsStateWithLifecycle()
    val saved by vm.fuelTrimResults.collectAsStateWithLifecycle()
    // العلم مربوط بالنتيجة الحالية: نتيجة جديدة = غير محفوظة بعد
    var savedNow by remember(ui.result) { mutableStateOf(false) }
    // مرحلة القياس: تُختار عند الحفظ، والقياس بلا تصنيف لا يدخل في المقارنة
    var phase by remember { mutableStateOf(MeasurePhase.UNSET) }

    // الفحص المبدئي (حرارة الماء وحالة الحلقة) مرة واحدة عند الفتح
    LaunchedEffect(conn) {
        if (conn is Conn.Connected) vm.prepareFuelTrim()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.ft_title), onBack)

        if (conn !is Conn.Connected) {
            Card {
                Text(
                    stringResource(R.string.ft_need_connection),
                    fontSize = 14.sp,
                    color = Ink.muted,
                )
            }
            Spacer(Modifier.height(28.dp))
            return@Column
        }

        Card {
            Text(
                stringResource(R.string.ft_intro),
                fontSize = 13.sp,
                color = Ink.textDim,
            )
        }
        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------ شروط القياس
        Card {
            InfoRow(
                stringResource(R.string.ft_coolant_now),
                ui.coolantC?.let { String.format(Locale.US, "%.0f °C", it) } ?: "—",
                mono = true,
            )
            InfoRow(
                stringResource(R.string.ft_loop_title),
                loopStateText(ui.loopState),
                valueColor = when (ui.loopState) {
                    LoopState.CLOSED -> Ink.ok
                    LoopState.NOT_CLOSED -> Ink.bad
                    LoopState.UNKNOWN -> Ink.warn
                },
            )
            InfoRow(
                stringResource(R.string.ft_target_rpm),
                when (ui.step) {
                    TrimStep.IDLE -> String.format(
                        Locale.US, "%.0f – %.0f",
                        FuelTrimConfig.IDLE_RPM_MIN, FuelTrimConfig.IDLE_RPM_MAX,
                    )
                    TrimStep.CRUISE -> String.format(
                        Locale.US, "%.0f – %.0f",
                        FuelTrimConfig.CRUISE_RPM_MIN, FuelTrimConfig.CRUISE_RPM_MAX,
                    )
                },
                mono = true,
            )
        }
        Spacer(Modifier.height(10.dp))

        if (ui.diesel) {
            NoticeCard(stringResource(R.string.ft_diesel), Ink.warn)
            Spacer(Modifier.height(10.dp))
        }
        if (!ui.trimSupported) {
            NoticeCard(stringResource(R.string.ft_unsupported), Ink.warn)
            Spacer(Modifier.height(10.dp))
        }

        when (ui.stage) {
            // ------------------------------------------------ أثناء القياس
            FuelTrimStage.RECORDING -> {
                Card {
                    Text(
                        if (ui.step == TrimStep.IDLE) {
                            stringResource(R.string.ft_step1_title)
                        } else {
                            stringResource(R.string.ft_step2_title)
                        },
                        fontSize = 16.sp,
                        color = Ink.text,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    InfoRow(stringResource(R.string.ft_elapsed), formatElapsed(ui.elapsedMs), mono = true)
                    InfoRow(
                        stringResource(R.string.ft_rpm_now),
                        ui.rpm?.let { String.format(Locale.US, "%.0f", it) } ?: "—",
                        mono = true,
                    )
                    InfoRow(stringResource(R.string.ft_samples), ui.samples.toString(), mono = true)
                    if (ui.discarded > 0) {
                        InfoRow(
                            stringResource(R.string.ft_discarded),
                            ui.discarded.toString(),
                            valueColor = Ink.warn,
                            mono = true,
                        )
                    }
                    HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 8.dp))
                    InfoRow(
                        stringResource(R.string.ft_stft),
                        trimText(ui.stft),
                        mono = true,
                    )
                    InfoRow(
                        stringResource(R.string.ft_ltft),
                        trimText(ui.ltft),
                        mono = true,
                    )
                    if (ui.stftBank2 != null || ui.ltftBank2 != null) {
                        InfoRow(
                            stringResource(R.string.ft_bank2) + " — " + stringResource(R.string.ft_stft),
                            trimText(ui.stftBank2),
                            mono = true,
                        )
                        InfoRow(
                            stringResource(R.string.ft_bank2) + " — " + stringResource(R.string.ft_ltft),
                            trimText(ui.ltftBank2),
                            mono = true,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                ui.warningRes?.let {
                    NoticeCard(stringResource(it), Ink.warn)
                    Spacer(Modifier.height(8.dp))
                }
                if (ui.stepSamples.size > 1) {
                    Card {
                        TrimChart(ui.stepSamples, ui.stepSamples.size)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedButton(
                    onClick = { vm.cancelFuelTrim() },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.ft_stop), fontSize = 14.sp, color = Ink.text)
                }
            }

            // ------------------------------------------------ خطأ
            FuelTrimStage.ERROR -> {
                NoticeCard(
                    ui.errorRes?.let { stringResource(it) } ?: stringResource(R.string.ft_read_failed),
                    Ink.bad,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.cancelFuelTrim() },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.ft_restart), fontSize = 14.sp, color = Ink.text)
                }
            }

            // ------------------------------------------------ النتيجة
            FuelTrimStage.RESULT -> {
                val r = ui.result
                if (r != null) {
                    ResultBlock(r)
                    Spacer(Modifier.height(10.dp))
                    if (ui.allSamples.size > 1) {
                        Card {
                            TrimChart(ui.allSamples, r.idleSamples)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.ba_phase_label), fontSize = 13.sp, color = Ink.muted)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            MeasurePhase.BEFORE to R.string.ba_phase_before,
                            MeasurePhase.AFTER to R.string.ba_phase_after,
                            MeasurePhase.UNSET to R.string.ba_phase_unset,
                        ).forEach { (p, res) ->
                            ChoiceChip(
                                stringResource(res), phase == p, Ink.accent,
                                Modifier.weight(1f), compact = true,
                            ) { phase = p }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            vm.saveFuelTrimResult(vin, phase)
                            savedNow = true
                        },
                        enabled = !savedNow,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ft_save), fontSize = 15.sp) }
                    if (savedNow) {
                        Text(
                            stringResource(R.string.ft_saved),
                            fontSize = 13.sp,
                            color = Ink.ok,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            vm.cancelFuelTrim()
                            savedNow = false
                        },
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.ft_restart), fontSize = 14.sp, color = Ink.text)
                    }
                }
            }

            // ------------------------------------------------ قبل القياس
            FuelTrimStage.IDLE -> {
                val idleDone = ui.step == TrimStep.CRUISE
                Card {
                    Text(
                        if (idleDone) stringResource(R.string.ft_step2_title)
                        else stringResource(R.string.ft_step1_title),
                        fontSize = 16.sp,
                        color = Ink.text,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (idleDone) stringResource(R.string.ft_step2_hint)
                        else stringResource(R.string.ft_step1_hint),
                        fontSize = 13.sp,
                        color = Ink.textDim,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            vm.startFuelTrimStep(if (idleDone) TrimStep.CRUISE else TrimStep.IDLE)
                        },
                        enabled = !ui.diesel && ui.trimSupported,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ft_start), fontSize = 15.sp) }
                }
                if (idleDone) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { vm.cancelFuelTrim() },
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.ft_restart), fontSize = 14.sp, color = Ink.text)
                    }
                }
            }
        }

        // ------------------------------------------------ نتائج سابقة
        val mine = saved.filter { it.vin.equals(vin, ignoreCase = true) }
        if (mine.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.ft_saved_results),
                fontSize = 15.sp,
                color = Ink.accent,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            mine.forEach { rec ->
                SavedRow(rec)
                Spacer(Modifier.height(6.dp))
            }
        } else {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.ft_saved_none),
                fontSize = 13.sp,
                color = Ink.muted,
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** بطاقة تحذير أو ملاحظة بارزة. */
@Composable
private fun NoticeCard(text: String, color: Color) {
    Card {
        Text(text, fontSize = 14.sp, color = color)
    }
}

/** نص تعديل: «+12.3%» أو «—» إن لم يُقرأ. */
private fun trimText(v: Float?): String =
    if (v == null) "—" else String.format(Locale.US, "%+.1f%%", v)

/** نص المدة المنقضية (دقيقة:ثانية). */
private fun formatElapsed(ms: Long): String {
    val total = ms / 1000
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

/** نص حالة الحلقة المغلقة. */
@Composable
private fun loopStateText(state: LoopState): String = when (state) {
    LoopState.CLOSED -> stringResource(R.string.ft_loop_closed)
    LoopState.NOT_CLOSED -> stringResource(R.string.ft_loop_not_closed)
    LoopState.UNKNOWN -> stringResource(R.string.ft_loop_unknown)
}

/** نص الحكم. */
@Composable
private fun verdictText(v: FuelTrimVerdict): String = when (v) {
    FuelTrimVerdict.NORMAL -> stringResource(R.string.ft_verdict_normal)
    FuelTrimVerdict.ATTENTION -> stringResource(R.string.ft_verdict_attention)
    FuelTrimVerdict.PROBLEM -> stringResource(R.string.ft_verdict_problem)
    FuelTrimVerdict.UNCERTAIN -> stringResource(R.string.ft_verdict_uncertain)
    FuelTrimVerdict.BLOCKED -> stringResource(R.string.ft_verdict_blocked)
    FuelTrimVerdict.NOT_APPLICABLE -> stringResource(R.string.ft_verdict_na)
}

/** لون الحكم. */
private fun verdictColor(v: FuelTrimVerdict): Color = when (v) {
    FuelTrimVerdict.NORMAL -> Ink.ok
    FuelTrimVerdict.ATTENTION -> Ink.warn
    FuelTrimVerdict.PROBLEM -> Ink.bad
    FuelTrimVerdict.UNCERTAIN -> Ink.warn
    FuelTrimVerdict.BLOCKED -> Ink.muted
    FuelTrimVerdict.NOT_APPLICABLE -> Ink.muted
}

/** نص درجة الخطورة الرقمية. */
@Composable
private fun severityText(s: TrimSeverity): String = when (s) {
    TrimSeverity.NORMAL -> stringResource(R.string.ft_severity_normal)
    TrimSeverity.ATTENTION -> stringResource(R.string.ft_severity_attention)
    TrimSeverity.PROBLEM -> stringResource(R.string.ft_severity_problem)
}

/** نص سبب عدم الحكم. */
@Composable
private fun blockText(reason: TrimBlockReason?): String = when (reason) {
    TrimBlockReason.COOLANT_COLD -> stringResource(R.string.ft_coolant_cold)
    TrimBlockReason.COOLANT_UNKNOWN -> stringResource(R.string.ft_coolant_unknown)
    TrimBlockReason.LOOP_OPEN_COLD -> stringResource(R.string.ft_loop_open_cold)
    TrimBlockReason.LOOP_NOT_CLOSED -> stringResource(R.string.ft_loop_not_closed_msg)
    TrimBlockReason.LOOP_FAULT -> stringResource(R.string.ft_loop_fault)
    TrimBlockReason.ENGINE_OFF -> stringResource(R.string.ft_engine_off)
    TrimBlockReason.INSUFFICIENT_SAMPLES -> stringResource(R.string.ft_insufficient_samples)
    TrimBlockReason.STEP_MISSING -> stringResource(R.string.ft_step_missing)
    TrimBlockReason.DIESEL -> stringResource(R.string.ft_diesel)
    TrimBlockReason.UNSUPPORTED -> stringResource(R.string.ft_unsupported)
    TrimBlockReason.NO_TRIM_DATA -> stringResource(R.string.ft_no_trim_data)
    null -> ""
}

/** نص السبب المحتمل وسطر «افحص أولاً». */
@Composable
private fun causeText(id: TrimCauseId, bank: Int): Pair<String, String> = when (id) {
    TrimCauseId.VACUUM_LEAK ->
        stringResource(R.string.ft_cause_vacuum_leak) to stringResource(R.string.ft_check_vacuum_leak)
    TrimCauseId.WEAK_FUEL ->
        stringResource(R.string.ft_cause_weak_fuel) to stringResource(R.string.ft_check_weak_fuel)
    TrimCauseId.RICH ->
        stringResource(R.string.ft_cause_rich) to stringResource(R.string.ft_check_rich)
    TrimCauseId.BANK_SPECIFIC ->
        stringResource(R.string.ft_cause_bank_specific, bank) to
            stringResource(R.string.ft_check_bank_specific, bank)
    TrimCauseId.UNCLEAR ->
        stringResource(R.string.ft_cause_unclear) to stringResource(R.string.ft_check_unclear)
    TrimCauseId.STORED_DTC ->
        stringResource(R.string.ft_cause_stored_dtc) to stringResource(R.string.ft_check_stored_dtc)
}

/** اسم البنك: 1 أو 2. */
@Composable
private fun bankLabel(bank: Int): String =
    if (bank == 1) stringResource(R.string.ft_bank1) else stringResource(R.string.ft_bank2)

/** اسم الخطوة. */
@Composable
private fun stepLabel(step: TrimStep): String = when (step) {
    TrimStep.IDLE -> stringResource(R.string.ft_step_idle)
    TrimStep.CRUISE -> stringResource(R.string.ft_step_cruise)
}

/** بطاقة النتيجة: الحكم والأرقام والأسباب. */
@Composable
private fun ResultBlock(r: FuelTrimResult) {
    Card {
        Text(
            stringResource(R.string.ft_result_title),
            fontSize = 15.sp,
            color = Ink.muted,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            verdictText(r.verdict),
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            color = verdictColor(r.verdict),
        )
        // سبب عدم الحكم أو تحذير الحلقة غير المؤكدة
        val note = when {
            r.blockReason != null -> blockText(r.blockReason)
            r.verdict == FuelTrimVerdict.UNCERTAIN -> stringResource(R.string.ft_loop_unknown_msg)
            else -> ""
        }
        if (note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(note, fontSize = 14.sp, color = Ink.warn)
        }
        if (r.verdict == FuelTrimVerdict.UNCERTAIN) {
            Spacer(Modifier.height(4.dp))
            Text(
                severityText(r.severity),
                fontSize = 13.sp,
                color = Ink.textDim,
            )
        }
        // كود خليط فقير مخزّن + تعديل موجب عالٍ: يُذكر السبب المحتمل صراحةً في الحكم
        FuelTrimAnalysis.leanCodeLinks(r.banks, r.dtcCodes).forEach { link ->
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.ft_lean_link, link.code, trimText(link.totalPct), bankLabel(link.bank)),
                fontSize = 14.sp,
                color = Ink.bad,
                fontWeight = FontWeight.Medium,
            )
            val hint = when (link.pattern) {
                TrimCauseId.VACUUM_LEAK -> stringResource(R.string.ft_lean_link_vacuum)
                TrimCauseId.WEAK_FUEL -> stringResource(R.string.ft_lean_link_fuel)
                else -> ""
            }
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(hint, fontSize = 13.sp, color = Ink.textDim)
            }
        }
        Spacer(Modifier.height(8.dp))
        InfoRow(
            stringResource(R.string.ft_loop_title),
            loopStateText(r.loopState),
            valueColor = when (r.loopState) {
                LoopState.CLOSED -> Ink.ok
                LoopState.NOT_CLOSED -> Ink.bad
                LoopState.UNKNOWN -> Ink.warn
            },
        )
        r.coolantC?.let {
            InfoRow(stringResource(R.string.ft_coolant_now), String.format(Locale.US, "%.0f °C", it), mono = true)
        }
        r.dtcCount?.let {
            // النص نفسه يحمل العدد (%1$d): لا نكرره كقيمة في السطر
            Text(
                stringResource(R.string.ft_dtc_count, it),
                fontSize = 17.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(vertical = 9.dp),
            )
        }
    }

    // الأرقام: لكل بنك في كل خطوة
    val banks = r.banks.groupBy { it.bank }
    banks.forEach { (bank, rows) ->
        Spacer(Modifier.height(10.dp))
        Card {
            Text(
                bankLabel(bank),
                fontSize = 15.sp,
                color = Ink.accent,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            rows.sortedBy { it.step.ordinal }.forEach { row ->
                TrimRow(row)
                HorizontalDivider(color = Ink.line)
            }
        }
    }

    // الأسباب المحتملة
    if (r.causes.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.ft_causes_title),
            fontSize = 15.sp,
            color = Ink.accent,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        r.causes.forEach { id ->
            val bank = r.banks.firstOrNull { it.severity != TrimSeverity.NORMAL }?.bank ?: 1
            val (cause, check) = causeText(id, bank)
            Card {
                Text(cause, fontSize = 14.sp, color = Ink.text)
                Spacer(Modifier.height(4.dp))
                Text(check, fontSize = 13.sp, color = Ink.textDim)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** سطر أرقام بنك واحد في خطوة واحدة. */
@Composable
private fun TrimRow(row: BankTrim) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stepLabel(row.step),
                fontSize = 14.sp,
                color = Ink.textDim,
                modifier = Modifier.weight(1f),
            )
            Text(
                severityText(row.severity),
                fontSize = 12.sp,
                color = when (row.severity) {
                    TrimSeverity.NORMAL -> Ink.ok
                    TrimSeverity.ATTENTION -> Ink.warn
                    TrimSeverity.PROBLEM -> Ink.bad
                },
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(
                stringResource(R.string.ft_stft) + ": " + trimText(row.stft),
                fontFamily = Mono,
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.ft_ltft) + ": " + trimText(row.ltft),
                fontFamily = Mono,
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(
                stringResource(R.string.ft_total) + ": " + trimText(row.total),
                fontFamily = Mono,
                fontSize = 14.sp,
                color = when (row.severity) {
                    TrimSeverity.NORMAL -> Ink.ok
                    TrimSeverity.ATTENTION -> Ink.warn
                    TrimSeverity.PROBLEM -> Ink.bad
                },
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.ft_samples) + ": " + row.samples,
                fontFamily = Mono,
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** سطر نتيجة محفوظة. */
@Composable
private fun SavedRow(rec: FuelTrimRecord) {
    Card {
        Text(
            verdictText(rec.verdict),
            fontSize = 15.sp,
            color = verdictColor(rec.verdict),
            fontWeight = FontWeight.Medium,
        )
        Text(
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(rec.timestamp),
            fontFamily = Mono,
            fontSize = 12.sp,
            color = Ink.muted,
        )
        rec.banks.filter { it.total != null }.forEach { row ->
            Text(
                bankLabel(row.bank) + " — " + stepLabel(row.step) + ": " + trimText(row.total),
                fontFamily = Mono,
                fontSize = 12.sp,
                color = Ink.textDim,
            )
        }
    }
}

/**
 * مخطط تعديل الوقود أثناء القياس.
 *
 * محور الزمن أفقي (يمين ← يسار مع اتجاه القراءة العربي: الخطوة الثانية بعد
 * الأولى) والمحور الرأسي نسبة التعديل، مع تظليل المدى الطبيعي (±10%).
 */
@Composable
private fun TrimChart(samples: List<TrimSample>, idleCount: Int, modifier: Modifier = Modifier) {
    val idle = samples.take(idleCount)
    val cruise = samples.drop(idleCount)
    val idleEnd = idle.maxOfOrNull { it.elapsedMs } ?: 0L
    val gap = 3000L

    // نقاط كل بنك (المجموع = القصير + الطويل)
    val p1 = ArrayList<Pair<Long, Float>>()
    val p2 = ArrayList<Pair<Long, Float>>()
    idle.forEach { s ->
        val t = s.stft?.let { st -> s.ltft?.let { lt -> st + lt } }
        if (t != null) p1 += s.elapsedMs to t
        val t2 = s.stftBank2?.let { st -> s.ltftBank2?.let { lt -> st + lt } }
        if (t2 != null) p2 += s.elapsedMs to t2
    }
    cruise.forEach { s ->
        val t = s.stft?.let { st -> s.ltft?.let { lt -> st + lt } }
        if (t != null) p1 += (idleEnd + gap + s.elapsedMs) to t
        val t2 = s.stftBank2?.let { st -> s.ltftBank2?.let { lt -> st + lt } }
        if (t2 != null) p2 += (idleEnd + gap + s.elapsedMs) to t2
    }

    if (p1.size < 2) {
        Text(
            stringResource(R.string.ft_chart_empty),
            fontSize = 12.sp,
            color = Ink.muted,
        )
        return
    }

    val all = p1 + p2
    val tMin = all.minOf { it.first }
    val tMax = all.maxOf { it.first }.coerceAtLeast(tMin + 1L)
    var vMin = all.minOf { it.second }
    var vMax = all.maxOf { it.second }
    // المدى الطبيعي داخل الرسم دائماً
    vMin = minOf(vMin, -FuelTrimConfig.TRIM_NORMAL_MAX)
    vMax = maxOf(vMax, FuelTrimConfig.TRIM_NORMAL_MAX)
    val pad = ((vMax - vMin) * 0.15f).coerceAtLeast(1f)
    vMin -= pad
    vMax += pad
    val span = (vMax - vMin).coerceAtLeast(0.001f)

    Column(modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.ft_chart_title),
            fontSize = 14.sp,
            color = Ink.text,
            fontWeight = FontWeight.Medium,
        )
        Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 6.dp)) {
            val w = size.width
            val h = size.height
            fun yOf(v: Float): Float = h - (v - vMin) / span * h

            // شريط المدى الطبيعي
            val yTop = yOf(FuelTrimConfig.TRIM_NORMAL_MAX)
            val yBottom = yOf(-FuelTrimConfig.TRIM_NORMAL_MAX)
            drawRect(
                color = Ink.ok.copy(alpha = 0.10f),
                topLeft = Offset(0f, yTop),
                size = androidx.compose.ui.geometry.Size(w, (yBottom - yTop).coerceAtLeast(1f)),
            )
            // خطوط الشبكة وصفر
            for (i in 0..3) {
                val y = h * i / 3f
                drawLine(Ink.line, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val yZero = yOf(0f)
            drawLine(Ink.muted, Offset(0f, yZero), Offset(w, yZero), strokeWidth = 1.5f)

            fun drawSeries(points: List<Pair<Long, Float>>, color: Color) {
                if (points.size < 2) return
                val path = Path()
                points.forEachIndexed { i, (t, v) ->
                    val x = (t - tMin) / (tMax - tMin).toFloat() * w
                    val y = yOf(v)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3f, cap = StrokeCap.Round))
            }
            drawSeries(p1, Ink.accent)
            drawSeries(p2, Ink.warn)
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(
                String.format(Locale.US, "%.1f%%", vMin),
                fontFamily = Mono,
                fontSize = 11.sp,
                color = Ink.muted,
            )
            Spacer(Modifier.weight(1f))
            Text(
                String.format(Locale.US, "%.1f%%", vMax),
                fontFamily = Mono,
                fontSize = 11.sp,
                color = Ink.muted,
            )
        }
    }
}
