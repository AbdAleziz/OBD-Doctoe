package com.obddoctor.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.LocalePrefs
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.BackupReminderState
import com.obddoctor.obd.AppLook
import com.obddoctor.obd.Dimension
import com.obddoctor.obd.Pid
import com.obddoctor.obd.Thresholds
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.obd.UnitSet
import com.obddoctor.obd.Units
import java.util.Locale

/** رابط التواصل مع المطوّر على تيليجرام. */
private const val CONTACT_URL = "https://t.me/AbdAleziz_1"

/** صفّ اختيار بين قياسين: المختار بلون واضح والآخر باهت. */
@Composable
private fun ChoiceRow(
    leftLabel: String,
    rightLabel: String,
    leftOn: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            leftLabel,
            fontSize = 15.sp,
            color = if (leftOn) Ink.accent else Ink.textDim,
            modifier = Modifier.weight(1f).clickable { onLeft() },
        )
        Text(
            rightLabel,
            fontSize = 15.sp,
            color = if (!leftOn) Ink.accent else Ink.textDim,
            modifier = Modifier.clickable { onRight() },
        )
    }
}

/** خانة اختيار داخل جدول الوحدات: المختارة بلون وخلفية خفيفة والأخرى باهتة. */
@Composable
private fun UnitCell(text: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxHeight()
            .background(if (on) Ink.accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            color = if (on) Ink.accent else Ink.textDim,
        )
    }
}

/** صفّ واحد في جدول الوحدات: اسم البُعد ثم خانتا (متري | إمبراطوري) بينهما خطوط فاصلة. */
@Composable
private fun UnitTableRow(
    label: String,
    metric: String,
    imperial: String,
    metricOn: Boolean,
    header: Boolean = false,
    onMetric: () -> Unit,
    onImperial: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (header) FontWeight.Medium else FontWeight.Normal,
            color = if (header) Ink.muted else Ink.text,
            modifier = Modifier.weight(1.1f).padding(horizontal = 10.dp),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(Ink.line))
        UnitCell(metric, metricOn, Modifier.weight(1f), onMetric)
        Box(Modifier.width(1.dp).fillMaxHeight().background(Ink.line))
        UnitCell(imperial, !metricOn, Modifier.weight(1f), onImperial)
    }
}

/** صفّ إعدادات وحدة واحدة داخل الجدول. */
@Composable
private fun UnitRow(
    label: String,
    dimension: Dimension,
    prefs: UnitPrefs,
    onChange: (UnitSet) -> Unit,
) {
    UnitTableRow(
        label = label,
        metric = Units.unit(dimension, UnitPrefs(), ""),
        imperial = Units.unit(dimension, UnitPrefs().all(UnitSet.IMPERIAL), ""),
        metricOn = prefs.forDimension(dimension) == UnitSet.METRIC,
        onMetric = { onChange(UnitSet.METRIC) },
        onImperial = { onChange(UnitSet.IMPERIAL) },
    )
}

/** زرّ ± لتعديل حدّ رقمي. الخانات العشرية تتبع حجم الخطوة فتظهر كل ضغطة. */
@Composable
private fun Stepper(value: Float, unit: String, step: Float, onChange: (Float) -> Unit) {
    val digits = stepDecimals(step)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(snapToStep(value - step, step)) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
            Text("-", fontSize = 18.sp, color = Ink.accent)
        }
        Text(
            String.format(Locale.US, "%.${digits}f %s", value, unit),
            fontSize = 13.sp,
            color = Ink.text,
            modifier = Modifier.width(86.dp),
        )
        TextButton(onClick = { onChange(snapToStep(value + step, step)) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
            Text("+", fontSize = 18.sp, color = Ink.accent)
        }
    }
}

/** صفّ حدّين (تحذير وخطر) لحساس واحد. */
@Composable
private fun ThresholdRow(
    label: String,
    warn: Float,
    bad: Float,
    unit: String,
    step: Float,
    /** true للحدود التي يكون الأسوأ فيها هو الأقل (انخفاض الجهد): فيجب أن يبقى حد الخطر دون حد التحذير. */
    lowIsBad: Boolean = false,
    onChange: (Float, Float) -> Unit,
) {
    // حد التحذير لا يتجاوز حد الخطر أبداً (وبالعكس في الحدود الدنيا)، وإلا صار التحذير بلا معنى
    fun newWarn(w: Float) = if (lowIsBad) w to minOf(bad, w) else w to maxOf(bad, w)
    fun newBad(b: Float) = if (lowIsBad) maxOf(warn, b) to b else minOf(warn, b) to b
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, fontSize = 14.sp, color = Ink.text)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.thr_warn),
                fontSize = 12.sp,
                color = Ink.warn,
                modifier = Modifier.width(52.dp),
            )
            Stepper(warn, unit, step) { val (w, b) = newWarn(it); onChange(w, b) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.thr_bad),
                fontSize = 12.sp,
                color = Ink.bad,
                modifier = Modifier.width(52.dp),
            )
            Stepper(bad, unit, step) { val (w, b) = newBad(it); onChange(w, b) }
        }
    }
}

@Composable
fun ExtrasScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ecu by vm.ecu.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    var showVehicles by rememberSaveable { mutableStateOf(false) }
    var showWorkshop by rememberSaveable { mutableStateOf(false) }
    var showChecklist by rememberSaveable { mutableStateOf(false) }
    var showBattery by rememberSaveable { mutableStateOf(false) }
    var showFuelTrim by rememberSaveable { mutableStateOf(false) }
    var showBackup by rememberSaveable { mutableStateOf(false) }
    var showDocuments by rememberSaveable { mutableStateOf(false) }
    var showReminders by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    val workshop by vm.workshop.collectAsStateWithLifecycle()
    val backupReminder by vm.backupReminder.collectAsStateWithLifecycle()
    val backupLastAt by vm.backupLastAt.collectAsStateWithLifecycle()
    val car by vm.car.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    // السيارة المستهدَفة: المتصلة الآن أولاً، ثم أول سيارة مسجّلة
    val targetVin = car?.vin?.takeIf { it.isNotBlank() }
        ?: vehicles.firstOrNull()?.vin
        ?: ""

    if (showVehicles) {
        VehicleScreen(vm) { showVehicles = false }
        return
    }
    if (showWorkshop) {
        WorkshopScreen(vm) { showWorkshop = false }
        return
    }
    if (showChecklist) {
        ChecklistScreen(vm, targetVin) { showChecklist = false }
        return
    }
    if (showBattery) {
        BatteryTestScreen(vm, targetVin) { showBattery = false }
        return
    }
    if (showBackup) {
        BackupScreen(vm) { showBackup = false }
        return
    }
    if (showDocuments) {
        DocumentsScreen(vm, null) { showDocuments = false }
        return
    }
    if (showReminders) {
        RemindersScreen(vm, null) { showReminders = false }
        return
    }
    if (showStats) {
        WorkshopStatsScreen(vm.jobEvents.value, vm.faultLog.value) { showStats = false }
        return
    }
    if (showFuelTrim) {
        FuelTrimScreen(vm, targetVin) { showFuelTrim = false }
        return
    }

    val prefs = settings.units
    val th = settings.thresholds
    // حدود الحرارة تُعرض بوحدة العرض وتُخزَّن بالدرجة الأصلية
    val tempUnit = Units.unit(Dimension.TEMPERATURE, prefs, "")
    val showTemp = { v: Float -> Units.convert(v, Dimension.TEMPERATURE, prefs) }
    val toTemp = { v: Float -> Units.toNativeTemperature(v, prefs) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SectionTitle(stringResource(R.string.extra_connection))
        Card {
            InfoRow(stringResource(R.string.conn_address), ecu.address, mono = true)
            InfoRow(
                stringResource(R.string.conn_sheet_title),
                when (val c = conn) {
                    is Conn.Connected -> stringResource(R.string.conn_connected, c.name)
                    is Conn.Connecting -> stringResource(R.string.conn_connecting)
                    is Conn.Failed -> c.message
                    Conn.Idle -> stringResource(R.string.conn_idle)
                },
                valueColor = when (conn) {
                    is Conn.Connected -> Ink.ok
                    is Conn.Failed -> Ink.bad
                    else -> Ink.muted
                },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenConnect,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                ) { Text(stringResource(R.string.conn_connect), fontSize = 14.sp) }
                if (conn is Conn.Connected) {
                    Button(
                        onClick = { vm.disconnect() },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink.surfaceHigh, contentColor = Ink.text),
                    ) { Text(stringResource(R.string.conn_disconnect), fontSize = 14.sp) }
                }
            }
        }

        // ---------------- الوحدات ----------------
        SectionTitle(stringResource(R.string.extra_units))
        val allMetric = prefs.speed == UnitSet.METRIC && prefs.temperature == UnitSet.METRIC &&
            prefs.pressure == UnitSet.METRIC && prefs.fuel == UnitSet.METRIC &&
            prefs.volume == UnitSet.METRIC
        val tableShape = RoundedCornerShape(10.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(tableShape)
                .border(1.dp, Ink.line, tableShape),
        ) {
            // الصف الأول يضبط كل الوحدات دفعة واحدة
            Box(Modifier.background(Ink.surfaceHigh.copy(alpha = 0.35f))) {
                UnitTableRow(
                    label = stringResource(R.string.extra_unit_all),
                    metric = stringResource(R.string.extra_units_metric),
                    imperial = stringResource(R.string.extra_units_imperial),
                    metricOn = allMetric,
                    header = true,
                    onMetric = { vm.setAllUnits(UnitSet.METRIC) },
                    onImperial = { vm.setAllUnits(UnitSet.IMPERIAL) },
                )
            }
            HorizontalDivider(color = Ink.line)
            UnitRow(stringResource(R.string.extra_unit_speed), Dimension.SPEED, prefs) {
                vm.setUnit(Dimension.SPEED, it)
            }
            HorizontalDivider(color = Ink.line)
            UnitRow(stringResource(R.string.extra_unit_temp), Dimension.TEMPERATURE, prefs) {
                vm.setUnit(Dimension.TEMPERATURE, it)
            }
            HorizontalDivider(color = Ink.line)
            UnitRow(stringResource(R.string.extra_unit_pressure), Dimension.PRESSURE, prefs) {
                vm.setUnit(Dimension.PRESSURE, it)
            }
            HorizontalDivider(color = Ink.line)
            UnitRow(stringResource(R.string.extra_unit_fuel), Dimension.FUEL_PER_DISTANCE, prefs) {
                vm.setUnit(Dimension.FUEL_PER_DISTANCE, it)
            }
            HorizontalDivider(color = Ink.line)
            UnitRow(stringResource(R.string.extra_unit_volume), Dimension.VOLUME, prefs) {
                vm.setUnit(Dimension.VOLUME, it)
            }
        }

        // ---------------- حدود التنبيه ----------------
        SectionTitle(stringResource(R.string.extra_thresholds))
        Card {
            ThresholdRow(
                stringResource(R.string.thr_coolant),
                showTemp(th.coolantWarn), showTemp(th.coolantBad), tempUnit, 1f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        coolantWarn = toTemp(w).coerceIn(-40f, 150f),
                        coolantBad = toTemp(b).coerceIn(-40f, 150f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_oil),
                showTemp(th.oilTempWarn), showTemp(th.oilTempBad), tempUnit, 1f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        oilTempWarn = toTemp(w).coerceIn(-40f, 210f),
                        oilTempBad = toTemp(b).coerceIn(-40f, 210f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_intake),
                showTemp(th.intakeTempWarn), showTemp(th.intakeTempBad), tempUnit, 1f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        intakeTempWarn = toTemp(w).coerceIn(-40f, 150f),
                        intakeTempBad = toTemp(b).coerceIn(-40f, 150f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_rpm),
                th.rpmWarn, th.rpmBad, "rpm", 100f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        rpmWarn = w.coerceIn(1000f, 12000f),
                        rpmBad = b.coerceIn(1000f, 12000f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_voltage_low),
                th.voltsLowWarn, th.voltsLowBad, "V", 0.1f, lowIsBad = true,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        voltsLowWarn = w.coerceIn(8f, 16f),
                        voltsLowBad = b.coerceIn(8f, 16f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_voltage_high),
                th.voltsHighWarn, th.voltsHighBad, "V", 0.1f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        voltsHighWarn = w.coerceIn(8f, 16f),
                        voltsHighBad = b.coerceIn(8f, 16f),
                    ),
                )
            }
            HorizontalDivider(color = Ink.line)
            ThresholdRow(
                stringResource(R.string.thr_trim),
                th.trimWarn, th.trimBad, "%", 1f,
            ) { w, b ->
                vm.setThresholds(
                    th.copy(
                        trimWarn = w.coerceIn(1f, 50f),
                        trimBad = b.coerceIn(1f, 50f),
                    ),
                )
            }
        }

        // ---------------- التنبيهات ----------------
        SectionTitle(stringResource(R.string.extra_alerts))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.extra_alerts_enabled), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.extra_alerts_enabled_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = settings.alertsEnabled,
                    onCheckedChange = { vm.setAlertsEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.extra_alert_sound),
                    fontSize = 15.sp,
                    color = Ink.text,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.alertSound,
                    onCheckedChange = { vm.setAlertSound(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.extra_alert_vibrate),
                    fontSize = 15.sp,
                    color = Ink.text,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.alertVibrate,
                    onCheckedChange = { vm.setAlertVibrate(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 8.dp))
            if (alerts.isEmpty()) {
                Text(stringResource(R.string.extra_alert_none), fontSize = 12.sp, color = Ink.muted)
            } else {
                alerts.takeLast(5).reversed().forEach { a ->
                    val name = stringResource(a.pid.labelRes)
                    val shown = Units.convert(a.value, a.pid.dimension, prefs)
                    Text(
                        stringResource(
                            R.string.extra_alert_last,
                            name,
                            String.format(Locale.US, "%.1f", shown) + " " +
                                Units.unit(a.pid.dimension, prefs, a.pid.unit),
                        ),
                        fontSize = 12.sp,
                        color = if (a.level == com.obddoctor.obd.Level.BAD) Ink.bad else Ink.warn,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }

        // ---------------- المظهر ----------------
        SectionTitle(stringResource(R.string.look_title))
        val currentLook by vm.look.collectAsStateWithLifecycle()
        LookSettings(currentLook ?: AppLook.GLASS, onSelect = vm::setLook)

        // ---------------- اللغة ----------------
        SectionTitle(stringResource(R.string.extra_language))
        Card {
            ChoiceRow(
                stringResource(R.string.lang_ar),
                stringResource(R.string.lang_en),
                !LocalePrefs.isEnglish(),
                onLeft = { switchLanguage(ctx, "ar") },
                onRight = { switchLanguage(ctx, "en") },
            )
        }

        SectionTitle(stringResource(R.string.extra_demo))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.extra_demo), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.extra_demo_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = settings.demo,
                    onCheckedChange = { vm.setDemo(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            Text(
                stringResource(R.string.extra_demo_warn),
                fontSize = 12.sp,
                color = Ink.warn,
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        // ------------------------------------------- قائمة الفحص الفني
        SectionTitle(stringResource(R.string.chk_title))
        NavCardNew(
            stringResource(R.string.chk_hint),
            stringResource(R.string.chk_hint_desc),
            stringResource(R.string.vehicles_open),
            enabled = targetVin.isNotBlank(),
        ) {
            if (targetVin.isBlank()) {
                Toast.makeText(ctx, R.string.chk_need_car, Toast.LENGTH_SHORT).show()
            } else {
                showChecklist = true
            }
        }

        // ----------------------------------------- اختبار البطارية والمولد
        SectionTitle(stringResource(R.string.bat_title))
        NavCardNew(
            stringResource(R.string.bat_hint),
            stringResource(R.string.bat_hint_desc),
            stringResource(R.string.vehicles_open),
            enabled = targetVin.isNotBlank(),
        ) {
            if (targetVin.isBlank()) {
                Toast.makeText(ctx, R.string.bat_need_car, Toast.LENGTH_SHORT).show()
            } else {
                showBattery = true
            }
        }

        // ----------------------------------------- تحليل تعديل الوقود
        SectionTitle(stringResource(R.string.ft_title))
        NavCardNew(
            stringResource(R.string.ft_hint),
            stringResource(R.string.ft_hint_desc),
            stringResource(R.string.vehicles_open),
            enabled = targetVin.isNotBlank(),
        ) {
            if (targetVin.isBlank()) {
                Toast.makeText(ctx, R.string.ft_need_car, Toast.LENGTH_SHORT).show()
            } else {
                showFuelTrim = true
            }
        }

        // ------------------------------------------------ التذكيرات
        SectionTitle(stringResource(R.string.rem_title))
        NavCardNew(
            stringResource(R.string.rem_title),
            stringResource(R.string.rem_nav_desc),
            stringResource(R.string.vehicles_open),
        ) { showReminders = true }

        // ------------------------------------------- إحصائيات الورشة
        SectionTitle(stringResource(R.string.st_title))
        NavCardNew(
            stringResource(R.string.st_title),
            stringResource(R.string.st_nav_desc),
            stringResource(R.string.vehicles_open),
        ) { showStats = true }

        // ------------------------------------------- المستندات (عروض وفواتير)
        SectionTitle(stringResource(R.string.qt_title))
        NavCardNew(
            stringResource(R.string.qt_title),
            stringResource(R.string.qt_nav_desc),
            stringResource(R.string.vehicles_open),
        ) { showDocuments = true }

        // --------------------------------------- تذكير النسخة الاحتياطية
        if (backupReminder.state == BackupReminderState.OVERDUE) {
            SectionTitle(stringResource(R.string.bkr_title))
            Card {
                Text(
                    stringResource(R.string.bkr_overdue),
                    fontSize = 15.sp,
                    color = Ink.warn,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    backupLastAt?.let { stringResource(R.string.bkr_last_backup, stampOf(it)) }
                        ?: stringResource(R.string.bkr_never),
                    fontSize = 13.sp,
                    color = Ink.textDim,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { showBackup = true }) {
                    Text(stringResource(R.string.bkr_export_now), fontSize = 14.sp, color = Ink.accent)
                }
            }
        }

        // ------------------------------------------------ النسخ الاحتياطي
        SectionTitle(stringResource(R.string.bk_title))
        NavCardNew(
            stringResource(R.string.bk_hint),
            stringResource(R.string.bk_hint_desc),
            stringResource(R.string.vehicles_open),
        ) { showBackup = true }

        SectionTitle(stringResource(R.string.workshop_title))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        workshop.name.ifBlank { stringResource(R.string.workshop_not_set) },
                        fontSize = 15.sp,
                        color = Ink.text,
                    )
                    Text(
                        stringResource(R.string.workshop_card_hint),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                TextButton(onClick = { showWorkshop = true }) {
                    Text(stringResource(R.string.vehicles_open), fontSize = 14.sp, color = Ink.accent)
                }
            }
        }

        SectionTitle(stringResource(R.string.vehicles_title))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.vehicles_count, vehicles.size),
                        fontSize = 15.sp,
                        color = Ink.text,
                    )
                    Text(
                        stringResource(R.string.vehicles_hint),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                TextButton(onClick = { showVehicles = true }) {
                    Text(stringResource(R.string.vehicles_open), fontSize = 14.sp, color = Ink.accent)
                }
            }
        }

        SectionTitle(stringResource(R.string.extra_about))
        Card {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "OBD Doctor",
                modifier = Modifier.size(78.dp),
            )
            Text(
                "OBD Doctor",
                fontSize = 18.sp,
                color = Ink.accent,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                stringResource(R.string.extra_about_body),
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 6.dp),
            )
            HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 10.dp))
            Text(stringResource(R.string.extra_tips), fontSize = 14.sp, color = Ink.text)
            Text(
                stringResource(R.string.extra_tips_body),
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
            HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 10.dp))
            Text(stringResource(R.string.extra_developer), fontSize = 14.sp, color = Ink.text)
            Text(
                stringResource(R.string.extra_developer_name),
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                stringResource(R.string.extra_contact_user),
                fontFamily = Mono,
                fontSize = 14.sp,
                color = Ink.accent,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { runCatching { uriHandler.openUri(CONTACT_URL) } }
                    .padding(vertical = 4.dp),
            )
            Text(
                stringResource(R.string.extra_copyright),
                fontSize = 11.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                stringResource(R.string.extra_license_terms),
                fontSize = 11.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** بطاقة تنقل: عنوان ووصف قصير وزر فتح. */
@Composable
private fun NavCardNew(
    title: String,
    desc: String,
    button: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, color = Ink.text)
                Text(
                    desc,
                    fontSize = 12.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            TextButton(onClick = onClick, enabled = enabled) {
                Text(button, fontSize = 14.sp, color = if (enabled) Ink.accent else Ink.muted)
            }
        }
    }
}

/** يبدّل لغة الواجهة ويعيد بناء الشاشة. */
private fun switchLanguage(context: Context, tag: String) {
    LocalePrefs.save(context, tag)
    val act = context.findActivity()
    if (act != null) {
        act.recreate()
    } else {
        Toast.makeText(context, tag, Toast.LENGTH_SHORT).show()
    }
}

/** يبحث عن الـ Activity داخل سلسلة السياقات. */
private fun Context.findActivity(): android.app.Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}
