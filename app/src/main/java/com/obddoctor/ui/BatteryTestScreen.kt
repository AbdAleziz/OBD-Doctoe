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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.BatteryResult
import com.obddoctor.data.MeasurePhase
import com.obddoctor.obd.BatteryCause
import com.obddoctor.obd.BatteryJudge
import com.obddoctor.obd.BatteryRating
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * اختبار البطارية والمولد: ثلاث خطوات بتعليمات واضحة، ونتيجة تُحفظ مع السيارة.
 *
 * الخطوة الثانية أثناء التقليب: devices ELM327 البطيئة قد تنقطع، فيبقى
 * أدنى voltage الذي رأيناه، ويمكن دائماً إدخال القيمة يدوياً من الأفوميتر.
 */
@Composable
fun BatteryTestScreen(vm: ObdViewModel, vin: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val conn by vm.conn.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(0) }
    // مرحلة القياس: تُختار عند الحفظ، والقياس بلا تصنيف لا يدخل في المقارنة
    var phase by remember { mutableStateOf(MeasurePhase.UNSET) }
    var resting by remember { mutableStateOf<Float?>(null) }
    var cranking by remember { mutableStateOf<Float?>(null) }
    var running by remember { mutableStateOf<Float?>(null) }
    var runningFast by remember { mutableStateOf<Float?>(null) }
    var crankingManual by remember { mutableStateOf(false) }
    var runningManual by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var samples by remember { mutableStateOf<List<Pair<Long, Float>>>(emptyList()) }
    var watching by remember { mutableStateOf(false) }
    var watchJob by remember { mutableStateOf<Job?>(null) }
    var notes by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }

    val connected = conn is Conn.Connected

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.bat_title), onBack)

        if (!connected) {
            Card {
                Text(
                    stringResource(R.string.bat_need_connection),
                    fontSize = 14.sp,
                    color = Ink.muted,
                )
            }
        }

        when (step) {
            // -------------------------------------------- 1: الجهد الساكن
            0 -> {
                SectionTitle(stringResource(R.string.bat_step1_title))
                Card {
                    Text(
                        stringResource(R.string.bat_step1_hint),
                        fontSize = 14.sp,
                        color = Ink.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            voltsText(resting),
                            fontFamily = Mono,
                            fontSize = 22.sp,
                            color = Ink.text,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            ratingText(resting?.let { BatteryJudge.rateResting(it) } ?: BatteryRating.UNKNOWN),
                            fontSize = 15.sp,
                            color = ratingColor(resting?.let { BatteryJudge.rateResting(it) } ?: BatteryRating.UNKNOWN),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { scope.launch { resting = vm.readVolts() } },
                    enabled = connected,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bat_read), fontSize = 15.sp) }
            }

            // -------------------------------------------- 2: أثناء التقليب
            1 -> {
                SectionTitle(stringResource(R.string.bat_step2_title))
                Card {
                    Text(
                        stringResource(R.string.bat_step2_hint),
                        fontSize = 14.sp,
                        color = Ink.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            voltsText(cranking),
                            fontFamily = Mono,
                            fontSize = 22.sp,
                            color = Ink.text,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            ratingText(cranking?.let { BatteryJudge.rateCranking(it) } ?: BatteryRating.UNKNOWN),
                            fontSize = 15.sp,
                            color = ratingColor(cranking?.let { BatteryJudge.rateCranking(it) } ?: BatteryRating.UNKNOWN),
                        )
                    }
                    if (crankingManual) {
                        Text(
                            stringResource(R.string.bat_manual_value),
                            fontSize = 12.sp,
                            color = Ink.warn,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (samples.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        VoltageChart(samples)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (watching) {
                                watchJob?.cancel()
                                watchJob = null
                                watching = false
                            } else {
                                samples = emptyList()
                                watchJob = scope.launch {
                                    vm.sampleVolts { v ->
                                        if (v != null) {
                                            samples = samples + (System.currentTimeMillis() to v)
                                        }
                                    }
                                }
                                watching = true
                            }
                        },
                        enabled = connected,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (watching) Ink.surfaceHigh else Ink.accent,
                            contentColor = if (watching) Ink.text else Ink.bg,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (watching) stringResource(R.string.bat_stop_watch) else stringResource(R.string.bat_start_watch),
                            fontSize = 14.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                FormField(
                    manualText,
                    { manualText = it.filter { c -> c.isDigit() || c == '.' }.take(6) },
                    stringResource(R.string.bat_manual_hint),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        val v = manualText.toFloatOrNull()
                        if (v != null) {
                            cranking = v
                            crankingManual = true
                            watchJob?.cancel()
                            watchJob = null
                            watching = false
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bat_use_manual), fontSize = 14.sp, color = Ink.text) }
            }

            // --------------------------------------------- 3: المحرك دائر
            2 -> {
                SectionTitle(stringResource(R.string.bat_step3_title))
                Card {
                    Text(
                        stringResource(R.string.bat_step3_hint),
                        fontSize = 14.sp,
                        color = Ink.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    InfoRow(stringResource(R.string.bat_running_idle), voltsText(running), mono = true)
                    InfoRow(
                        stringResource(R.string.bat_running_fast),
                        voltsText(runningFast),
                        mono = true,
                    )
                    Text(
                        ratingText(running?.let { BatteryJudge.rateRunning(it) } ?: BatteryRating.UNKNOWN),
                        fontSize = 15.sp,
                        color = ratingColor(running?.let { BatteryJudge.rateRunning(it) } ?: BatteryRating.UNKNOWN),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { scope.launch { running = vm.readVolts() } },
                    enabled = connected,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bat_read_idle), fontSize = 15.sp) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { scope.launch { runningFast = vm.readVolts() } },
                    enabled = connected,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bat_read_fast), fontSize = 14.sp, color = Ink.text) }
            }

            // ---------------------------------------------------- النتيجة
            else -> {
                SectionTitle(stringResource(R.string.bat_result_title))
                val overall = BatteryJudge.overall(resting, cranking, running)
                Card {
                    Text(
                        ratingText(overall),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = ratingColor(overall),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        causeText(BatteryJudge.cause(resting, cranking, running)),
                        fontSize = 14.sp,
                        color = Ink.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    InfoRow(stringResource(R.string.bat_step1_title), voltsText(resting), mono = true)
                    InfoRow(stringResource(R.string.bat_step2_title), voltsText(cranking), mono = true)
                    InfoRow(stringResource(R.string.bat_step3_title), voltsText(running), mono = true)
                }
                Spacer(Modifier.height(10.dp))
                FormField(
                    notes,
                    { notes = it.take(200) },
                    stringResource(R.string.bat_notes_hint),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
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
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        vm.saveBatteryResult(
                            BatteryResult(
                                id = "bat_" + System.currentTimeMillis(),
                                vin = vin,
                                timestamp = System.currentTimeMillis(),
                                resting = resting,
                                cranking = cranking,
                                running = running,
                                runningFast = runningFast,
                                crankingManual = crankingManual,
                                runningManual = runningManual,
                                notes = notes,
                                samples = samples,
                                phase = phase,
                            ),
                        )
                        saved = true
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bat_save), fontSize = 15.sp) }
                if (saved) {
                    Text(
                        stringResource(R.string.bat_saved),
                        fontSize = 13.sp,
                        color = Ink.ok,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (step < 3) {
            OutlinedButton(
                onClick = { step += 1 },
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.bat_next), fontSize = 14.sp, color = Ink.text) }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** نص الجهد: «—» إن لم يُقرأ بعد. */
private fun voltsText(v: Float?): String =
    if (v == null) "—" else String.format(Locale.US, "%.2f V", v)

/** نص الحكم على حالة الجهد. */
@Composable
private fun ratingText(rating: BatteryRating): String = when (rating) {
    BatteryRating.GOOD -> stringResource(R.string.bat_rating_good)
    BatteryRating.WEAK -> stringResource(R.string.bat_rating_weak)
    BatteryRating.BAD -> stringResource(R.string.bat_rating_bad)
    BatteryRating.UNKNOWN -> stringResource(R.string.bat_rating_unknown)
}

/** لون الحكم على حالة الجهد. */
private fun ratingColor(rating: BatteryRating) = when (rating) {
    BatteryRating.GOOD -> Ink.ok
    BatteryRating.WEAK -> Ink.warn
    BatteryRating.BAD -> Ink.bad
    BatteryRating.UNKNOWN -> Ink.muted
}

/** نص السبب المحتمل. */
@Composable
private fun causeText(cause: BatteryCause): String = when (cause) {
    BatteryCause.OK -> stringResource(R.string.bat_cause_ok)
    BatteryCause.BATTERY_DISCHARGED -> stringResource(R.string.bat_cause_discharged)
    BatteryCause.BATTERY_WEAK -> stringResource(R.string.bat_cause_weak)
    BatteryCause.STARTER_VOLTAGE_DROP -> stringResource(R.string.bat_cause_starter)
    BatteryCause.ALTERNATOR_NOT_CHARGING -> stringResource(R.string.bat_cause_alternator_low)
    BatteryCause.ALTERNATOR_OVERCHARGING -> stringResource(R.string.bat_cause_alternator_high)
    BatteryCause.UNKNOWN -> stringResource(R.string.bat_cause_unknown)
}

/** مخطط صغير لجهد أثناء التقليب: الزمن أفقياً والجهد رأسياً. */
@Composable
private fun VoltageChart(samples: List<Pair<Long, Float>>, modifier: Modifier = Modifier) {
    val values = samples.map { it.second }
    if (values.size < 2) {
        Text(
            stringResource(R.string.bat_chart_empty),
            fontSize = 12.sp,
            color = Ink.muted,
        )
        return
    }
    val minV = values.min()
    val maxV = values.max()
    val pad = ((maxV - minV) * 0.15f).coerceAtLeast(0.2f)
    val vMin = minV - pad
    val span = (maxV + pad - vMin).coerceAtLeast(0.001f)
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val w = size.width
            val h = size.height
            for (i in 0..3) {
                val y = h * i / 3f
                drawLine(Ink.line, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val path = Path()
            values.forEachIndexed { i, v ->
                val x = w * i / (values.size - 1).toFloat()
                val y = h - (v - vMin) / span * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Ink.accent, style = Stroke(width = 3f, cap = StrokeCap.Round))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(String.format(Locale.US, "%.2f", minV), fontFamily = Mono, fontSize = 11.sp, color = Ink.muted)
            Spacer(Modifier.weight(1f))
            Text(String.format(Locale.US, "%.2f", maxV), fontFamily = Mono, fontSize = 11.sp, color = Ink.muted)
        }
    }
}
