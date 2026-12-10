package com.obddoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.PidState
import com.obddoctor.R
import com.obddoctor.obd.AppLook
import com.obddoctor.obd.DashItem
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.Level
import com.obddoctor.obd.Group
import com.obddoctor.obd.levelOf
import com.obddoctor.obd.Pid
import com.obddoctor.obd.WidgetKind
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun StatusScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    BackHandler(editing) { editing = false }
    if (editing) {
        DashEditor(vm) { editing = false }
    } else {
        StatusMain(vm, onOpenConnect) { editing = true }
    }
}

@Composable
private fun StatusMain(vm: ObdViewModel, onOpenConnect: () -> Unit, onCustomize: () -> Unit) {
    val live by vm.live.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val allItems by vm.dash.collectAsStateWithLifecycle()
    val avail by vm.available.collectAsStateWithLifecycle()
    val car by vm.car.collectAsStateWithLifecycle()
    val protocol by vm.protocolName.collectAsStateWithLifecycle()
    val supportedCount by vm.supportedCount.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val rpmStyle by vm.rpmStyle.collectAsStateWithLifecycle()
    val faultUi by vm.faults.collectAsStateWithLifecycle()
    val look = LookState.current
    // نخفي ما أعلنت السيارة أنها لا تدعمه بدل عرض بطاقات فارغة دائماً
    val items = allItems.filter { avail[it.pid] != PidState.UNSUPPORTED }
    val hiddenCount = allItems.size - items.size
    val scroll = rememberScrollState()

    val prefs = settings.units
    val thresholds = settings.thresholds

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp),
    ) {
        ConnectionBanner(conn, (conn as? Conn.Connected)?.name)

        // آخر تنبيه: مرئي في الشاشة لا صوتاً فقط، ويختفي بعد نصف دقيقة
        var alertTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
        // المفتاح وقت آخر تنبيه لا عدد التنبيهات: القائمة محدودة بـ 20 فيتوقف حجمها عن التغير فلا يُعاد المؤقّت
        LaunchedEffect(alerts.lastOrNull()?.at) {
            delay(30_000)
            alertTick = System.currentTimeMillis()
        }
        alerts.lastOrNull()?.takeIf { alertTick - it.at < 30_000L }?.let { a ->
            Card(Modifier.padding(top = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(
                            R.string.extra_alert_last,
                            stringResource(a.pid.labelRes),
                            String.format(
                                Locale.US, "%.1f",
                                displayValue(a.pid, a.value, prefs) ?: a.value,
                            ) + " " + displayUnit(a.pid, prefs),
                        ),
                        fontSize = 14.sp,
                        color = if (a.level == Level.BAD) Ink.bad else Ink.warn,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (conn !is Conn.Connected) {
            Card(Modifier.padding(top = 6.dp)) {
                Text(
                    stringResource(R.string.status_disconnected_title),
                    fontSize = 17.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(R.string.status_disconnected_body),
                    fontSize = 13.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onOpenConnect,
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                ) {
                    Text(stringResource(R.string.status_open_conn), fontSize = 14.sp)
                }
            }
        }

        // بطاقة السيارة: كل شكل له تصميمه (الزجاجي هو الأصلي)
        if (conn is Conn.Connected && (car != null || protocol != null)) {
            when (look) {
                AppLook.GLASS -> {
                    Card(Modifier.padding(top = 6.dp)) {
                        Text(
                            car?.title ?: stringResource(R.string.car_unknown),
                            fontSize = 18.sp,
                            color = Ink.text,
                            fontWeight = FontWeight.Medium,
                        )
                        val details = listOfNotNull(
                            car?.engine,
                            car?.fuel,
                            car?.country,
                        ).joinToString(" • ")
                        if (details.isNotEmpty()) {
                            Text(details, fontSize = 13.sp, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
                        }
                        car?.let {
                            Text(it.vin, fontSize = 12.sp, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
                            if (!it.online) {
                                Text(
                                    stringResource(R.string.car_model_offline),
                                    fontSize = 12.sp,
                                    color = Ink.muted,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        protocol?.let {
                            Text(
                                stringResource(R.string.car_protocol, it),
                                fontSize = 12.sp,
                                color = Ink.muted,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        supportedCount?.let {
                            Text(
                                stringResource(R.string.car_supported, it) +
                                    if (hiddenCount > 0) " " + stringResource(R.string.car_hidden, hiddenCount) else "",
                                fontSize = 12.sp,
                                color = Ink.muted,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                AppLook.COCKPIT -> CockpitCarCard(car, protocol, supportedCount)
                AppLook.SUNSET -> SunsetCarHeader(car)
            }
        }

        // عداد الدورات الكبير: القيم الأربع تُقرأ دائماً (انظر ObdViewModel)، ويظهر بعد الاتصال فقط
        if (conn is Conn.Connected) {
            when (look) {
                AppLook.GLASS -> RpmHero(
                    rpm = live[Pid.RPM],
                    throttle = live[Pid.THROTTLE],
                    load = live[Pid.LOAD],
                    speed = displayValue(Pid.SPEED, live[Pid.SPEED], prefs),
                    speedUnit = displayUnit(Pid.SPEED, prefs),
                    style = rpmStyle,
                    onStyleChange = vm::setRpmStyle,
                    modifier = Modifier.padding(top = 10.dp, bottom = 10.dp),
                )
                AppLook.COCKPIT -> {
                    CockpitHero(
                        rpm = live[Pid.RPM],
                        throttle = live[Pid.THROTTLE],
                        speed = displayValue(Pid.SPEED, live[Pid.SPEED], prefs),
                        speedUnit = displayUnit(Pid.SPEED, prefs),
                        modifier = Modifier.padding(top = 10.dp, bottom = 10.dp),
                    )
                    KeyTiles(look, live, avail, prefs, thresholds)
                }
                AppLook.SUNSET -> {
                    SunsetHero(live[Pid.RPM], Modifier.padding(top = 10.dp, bottom = 10.dp))
                    KeyTiles(look, live, avail, prefs, thresholds)
                    // آخر كود محفوظ من فحص الأعطال (يظهر بعد قراءة الأكواد من تبويب «الأكواد»)
                    faultUi.items.firstOrNull()?.let {
                        SunsetDtcBanner(it, Modifier.padding(bottom = 10.dp))
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.status_section_main), Modifier.weight(1f))
            TextButton(onClick = onCustomize) {
                Text(stringResource(R.string.dash_customize), fontSize = 16.sp, color = Ink.accent)
            }
        }

        fun valueOf(p: Pid): Float? = displayValue(p, live[p], prefs)
        fun unitOf(p: Pid): String = displayUnit(p, prefs)

        // العدادات الكبيرة: عدادان جنباً إلى جنب بنفس الحجم
        // الدورات والسرعة تظهران في بطاقة العداد الكبيرة أعلاه، فلا تتكرران هنا (الإعدادات المحفوظة لا تتغير)
        // بلاطات الشكل المختار (كوكبيت / غروب) تغطي أربع قراءات أخرى، فلا تتكرر في الأسفل
        val heroCovered = if (conn is Conn.Connected) setOf(Pid.RPM, Pid.SPEED) + look.keyPids else emptySet()
        val shown = items.filter { it.pid !in heroCovered }
        val gauges = shown.filter { it.kind == WidgetKind.GAUGE && DashLayout.gaugeRange(it.pid, prefs) != null }
        gauges.chunked(2).forEach { row ->
            Row(
                Modifier.padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { item ->
                    // المدى يتبع القراءة في النطاقات التلقائية (ضغط قضيب الوقود)
                    val range = DashLayout.liveRange(item.pid, live[item.pid], prefs)!!
                    ArcGauge(
                        value = valueOf(item.pid),
                        min = range.first,
                        max = range.second,
                        label = stringResource(item.pid.labelRes),
                        unit = unitOf(item.pid),
                        digits = item.pid.digits,
                        level = levelOf(item.pid, live[item.pid], thresholds),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }

        // بقية القراءات: مجمّعة حسب النوع (المحرك، الوقود، الكهرباء...) بعنوان لكل مجموعة
        // (بالمجموعة الأساسية فقط: المجموعة الإضافية تخص شاشة الحساسات،
        //  وتكرار الحساس في لوحة الحالة يربك الفني)
        val tiles = shown.filter { it !in gauges }
        Group.entries.forEach { group ->
            val inGroup = tiles.filter { it.pid.group == group }
            if (inGroup.isEmpty()) return@forEach
            SectionTitle(stringResource(group.labelRes))
            inGroup.chunked(2).forEach { row ->
                Row(
                    Modifier.padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { item ->
                        val range = DashLayout.liveRange(item.pid, live[item.pid], prefs)
                        val v = valueOf(item.pid)
                        ParamTile(
                            value = v,
                            label = stringResource(item.pid.labelRes),
                            unit = unitOf(item.pid),
                            digits = item.pid.digits,
                            fraction = if (v != null && range != null) (v - range.first) / (range.second - range.first) else null,
                            level = levelOf(item.pid, live[item.pid], thresholds),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

/**
 * شاشة التخصيص: اسحب أيقونة ☰ لإعادة ترتيب العناصر، بدّل الشكل (عداد/بطاقة)، احذف، أو أضف عناصر جديدة.
 * الترتيب يُحفظ تلقائياً عند ترك الإصبع.
 */
@Composable
private fun DashEditor(vm: ObdViewModel, onDone: () -> Unit) {
    val saved by vm.dash.collectAsStateWithLifecycle()
    // نسخة محلية تتحرك مع الإصبع أثناء السحب، وتُحفظ عند نهايته.
    var work by remember { mutableStateOf(saved) }
    var dragPid by remember { mutableStateOf<Pid?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(saved) { if (dragPid == null) work = saved }
    // لقطة من الترتيب وقت فتح الشاشة: «إلغاء» يرجع إليها لأن كل تعديل (سحب/حذف/إضافة) يُحفظ فوراً
    val original = remember { saved }

    val rowHeight = 64.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }

    fun commit() {
        vm.setDash(work)
        dragPid = null
        dragOffset = 0f
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.dash_edit_title),
                fontSize = 20.sp,
                color = Ink.text,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(vertical = 14.dp),
            )
            OutlinedButton(
                onClick = {
                    vm.setDash(original)
                    onDone()
                },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            ) { Text(stringResource(R.string.cancel), fontSize = 15.sp, color = Ink.textDim) }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            ) { Text(stringResource(R.string.dash_done), fontSize = 15.sp) }
        }

        Text(stringResource(R.string.dash_hint), fontSize = 13.sp, color = Ink.muted)

        SectionTitle(stringResource(R.string.dash_current))
        if (work.isEmpty()) {
            Text(stringResource(R.string.dash_empty), fontSize = 15.sp, color = Ink.muted)
        }
        work.forEach { item ->
            key(item.pid) {
                val dragging = dragPid == item.pid
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                        .background(if (dragging) Ink.surfaceHigh else Color.Transparent),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // مقبض السحب
                    Box(
                        Modifier
                            .size(48.dp)
                            .pointerInput(item.pid) {
                                detectVerticalDragGestures(
                                    onDragStart = { dragPid = item.pid; dragOffset = 0f },
                                    onDragEnd = { commit() },
                                    onDragCancel = { commit() },
                                    onVerticalDrag = { change, dy ->
                                        change.consume()
                                        dragOffset += dy
                                        val cur = work.indexOfFirst { it.pid == item.pid }
                                        if (cur < 0) return@detectVerticalDragGestures
                                        val steps = (dragOffset / rowPx).roundToInt()
                                        val target = (cur + steps).coerceIn(0, work.lastIndex)
                                        if (target != cur) {
                                            val m = work.toMutableList()
                                            m.add(target, m.removeAt(cur))
                                            work = m
                                            dragOffset -= (target - cur) * rowPx
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_drag),
                            contentDescription = stringResource(R.string.dash_drag),
                            tint = if (dragging) Ink.accent else Ink.muted,
                        )
                    }

                    Column(Modifier.weight(1f)) {
                        Text(stringResource(item.pid.labelRes), fontSize = 17.sp, color = Ink.text)
                        Text(
                            stringResource(if (item.kind == WidgetKind.GAUGE) R.string.dash_gauge else R.string.dash_tile),
                            fontSize = 13.sp,
                            color = Ink.muted,
                        )
                    }

                    val canGauge = DashLayout.gaugeRange(item.pid) != null
                    if (canGauge) {
                        TextButton(onClick = {
                            val k = if (item.kind == WidgetKind.GAUGE) WidgetKind.TILE else WidgetKind.GAUGE
                            vm.setDash(work.map { if (it.pid == item.pid) it.copy(kind = k) else it })
                        }) {
                            Text(
                                stringResource(if (item.kind == WidgetKind.GAUGE) R.string.dash_tile else R.string.dash_gauge),
                                fontSize = 14.sp,
                                color = Ink.accent,
                            )
                        }
                    }
                    IconButton(onClick = { vm.setDash(work.filter { it.pid != item.pid }) }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.dash_remove),
                            tint = Ink.bad,
                        )
                    }
                }
                HorizontalDivider(color = Ink.line)
            }
        }

        val remaining = Pid.entries.filter { p -> work.none { it.pid == p } }
        if (remaining.isNotEmpty()) {
            SectionTitle(stringResource(R.string.dash_add_title))
            remaining.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(p.labelRes), fontSize = 16.sp, color = Ink.text, modifier = Modifier.weight(1f))
                    if (DashLayout.gaugeRange(p) != null) {
                        OutlinedButton(onClick = { vm.setDash(work + DashItem(p, WidgetKind.GAUGE)) }) {
                            Text(stringResource(R.string.dash_gauge), fontSize = 14.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    OutlinedButton(onClick = { vm.setDash(work + DashItem(p, WidgetKind.TILE)) }) {
                        Text(stringResource(R.string.dash_tile), fontSize = 14.sp)
                    }
                }
                HorizontalDivider(color = Ink.line)
            }
        }

        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { vm.resetDash() }) {
            Text(stringResource(R.string.dash_reset), fontSize = 15.sp, color = Ink.muted)
        }
        Spacer(Modifier.height(24.dp))
    }
}
