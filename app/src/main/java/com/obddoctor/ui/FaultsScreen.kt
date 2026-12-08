package com.obddoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.Fault
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Pid
import com.obddoctor.obd.Severity
import java.util.Locale

private const val SUB_MAIN = 0
private const val SUB_CODES = 1
private const val SUB_FREEZE = 2
private const val SUB_DB = 3

@Composable
fun FaultsScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    var sub by rememberSaveable { mutableIntStateOf(SUB_MAIN) }
    BackHandler(sub != SUB_MAIN) { sub = SUB_MAIN }
    when (sub) {
        SUB_CODES -> CodesListPage(vm) { sub = SUB_MAIN }
        SUB_FREEZE -> FreezePage(vm, onOpenConnect) { sub = SUB_MAIN }
        SUB_DB -> DbPage { sub = SUB_MAIN }
        else -> FaultsMain(vm, onOpenConnect, onOpen = { sub = it })
    }
}

@Composable
private fun FaultsMain(vm: ObdViewModel, onOpenConnect: () -> Unit, onOpen: (Int) -> Unit) {
    val f by vm.faults.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val diag by vm.diag.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    // نعيد القراءة تلقائياً عند الاتصال أو بعد تصفير النتائج (تغيير الوحدة).
    LaunchedEffect(conn, f.done) {
        if (conn is Conn.Connected && !f.done && !f.loading) vm.readFaults()
    }

    val na = stringResource(R.string.na)
    val ok = f.done && !f.error
    val milColor = when {
        !ok -> Ink.muted
        f.mil -> Ink.bad
        else -> Ink.ok
    }
    val milTitle = when {
        !ok -> stringResource(R.string.mil_title_na)
        f.mil -> stringResource(R.string.mil_title_on)
        else -> stringResource(R.string.mil_title_off)
    }
    val dist = live[Pid.DIST_CLEAR]?.let { String.format(Locale.US, "%.0f km", it) } ?: na
    val runtime = live[Pid.RUNTIME_CLEAR]?.let { String.format(Locale.US, "%.0f min", it) } ?: na
    val confirmed = if (ok) f.items.count { !it.pending }.toString() else na
    val pending = if (ok) f.items.count { it.pending }.toString() else na
    val permanent = if (ok) (f.permanent?.size?.toString() ?: na) else na

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (f.loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                color = Ink.accent,
                trackColor = Ink.surface,
            )
        }

        Icon(
            painterResource(R.drawable.ic_engine),
            contentDescription = null,
            tint = milColor,
            modifier = Modifier.padding(top = 20.dp).size(120.dp),
        )
        Text(
            milTitle,
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
            color = Ink.text,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            stringResource(R.string.dist_since_reset, dist),
            fontSize = 19.sp,
            color = Ink.textDim,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            stringResource(R.string.runtime_since_reset, runtime),
            fontSize = 19.sp,
            color = Ink.textDim,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (f.error) {
            Text(
                stringResource(R.string.read_failed),
                fontSize = 17.sp,
                color = Ink.warn,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (f.clearFailed) {
            Text(
                stringResource(R.string.faults_clear_failed),
                fontSize = 16.sp,
                color = Ink.warn,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        if (conn !is Conn.Connected) {
            NotConnectedCard(onOpenConnect, Modifier.padding(top = 18.dp))
        } else {
            Button(
                onClick = { confirm = true },
                enabled = !f.loading,
                modifier = Modifier.padding(top = 20.dp).fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Ink.surface,
                    contentColor = Ink.bad,
                    disabledContainerColor = Ink.surface,
                    disabledContentColor = Ink.muted,
                ),
            ) { Text(stringResource(R.string.reset_codes_mil), fontSize = 20.sp, fontWeight = FontWeight.Medium) }
        }

        Spacer(Modifier.height(24.dp))
        NavCard(onClick = { onOpen(SUB_CODES) }) {
            Text(stringResource(R.string.dtc_card_title), fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.dtc_confirmed, confirmed), fontSize = 19.sp, color = Ink.textDim)
            Text(stringResource(R.string.dtc_pending, pending), fontSize = 19.sp, color = Ink.textDim)
            Text(stringResource(R.string.dtc_permanent, permanent), fontSize = 19.sp, color = Ink.textDim)
        }
        Spacer(Modifier.height(14.dp))
        NavCard(onClick = { onOpen(SUB_FREEZE) }) {
            Text(stringResource(R.string.freeze_card_title), fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
            Spacer(Modifier.height(6.dp))
            val frameCode = diag.freezeDtc
            Text(
                when {
                    frameCode != null -> stringResource(R.string.freeze_values_code, frameCode, diag.freeze.size)
                    diag.freeze.isEmpty() -> stringResource(R.string.freeze_none)
                    else -> stringResource(R.string.freeze_values, diag.freeze.size)
                },
                fontSize = 19.sp,
                color = Ink.textDim,
            )
        }
        Spacer(Modifier.height(14.dp))
        NavCard(onClick = { onOpen(SUB_DB) }) {
            Text(stringResource(R.string.db_card_title), fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
            Spacer(Modifier.height(6.dp))
            // الحجم يتغير عند انتهاء التحميل في الخلفية: قراءة loaded هنا تعيد الرسم حينها
            val dbLoaded by DtcDb.loaded.collectAsState()
            val dbSize = remember(dbLoaded) { DtcDb.size }
            val dbAr = remember(dbLoaded) { DtcDb.arabicCount }
            Text(stringResource(R.string.db_count, dbSize), fontSize = 19.sp, color = Ink.textDim)
            Text(stringResource(R.string.db_arabic_count, dbAr), fontSize = 19.sp, color = Ink.textDim)
        }
        Spacer(Modifier.height(28.dp))
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Ink.surfaceHigh,
            title = { Text(stringResource(R.string.faults_clear_title), color = Ink.text, fontSize = 22.sp) },
            text = { Text(stringResource(R.string.faults_clear_body), color = Ink.muted, fontSize = 17.sp) },
            // ملاحظة: التطبيق يحفظ الأكواد في السجل تلقائياً قبل المسح
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.clearFaults() }) {
                    Text(stringResource(R.string.faults_clear_confirm), color = Ink.bad, fontSize = 18.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 18.sp)
                }
            },
        )
    }
}

/** بطاقة كبيرة قابلة للضغط مع سهم في جهة النهاية. */
@Composable
private fun NavCard(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        Icon(
            painterResource(R.drawable.ic_chevron_down),
            contentDescription = null,
            tint = Ink.text,
            modifier = Modifier.size(32.dp).rotate(90f),
        )
    }
}

@Composable
private fun SubHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                tint = Ink.accent,
                modifier = Modifier.size(30.dp).rotate(-90f),
            )
            Text(stringResource(R.string.back), fontSize = 18.sp, color = Ink.accent)
        }
        Spacer(Modifier.weight(1f))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
        Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun CodesListPage(vm: ObdViewModel, onBack: () -> Unit) {
    val f by vm.faults.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader(stringResource(R.string.dtc_card_title), onBack)
        if (f.error) {
            // فشل القراءة ليس تأكيداً بخلو السيارة من الأعطال
            Card { Text(stringResource(R.string.read_failed), fontSize = 17.sp, color = Ink.warn) }
        } else if (f.done && f.items.isEmpty() && (f.permanent?.isEmpty() != false)) {
            Card { Text(stringResource(R.string.faults_none), fontSize = 19.sp, color = Ink.text) }
        }
        f.items.forEach { FaultRow(it) }
        f.permanent?.forEach { FaultRow(Fault(it, false)) }
        Spacer(Modifier.height(18.dp))
        OutlinedButton(
            onClick = { vm.readFaults() },
            enabled = !f.loading,
            shape = RoundedCornerShape(10.dp),
        ) { Text(stringResource(R.string.faults_rescan), color = Ink.text, fontSize = 17.sp) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun FreezePage(vm: ObdViewModel, onOpenConnect: () -> Unit, onBack: () -> Unit) {
    val d by vm.diag.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val prefs = settings.units
    LaunchedEffect(conn) {
        if (conn is Conn.Connected && !d.done && !d.loading) vm.runDiagnostics()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader(stringResource(R.string.freeze_card_title), onBack)
        if (d.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink.accent, trackColor = Ink.surface)
        }
        if (conn !is Conn.Connected) {
            NotConnectedCard(onOpenConnect)
        } else if (d.done) {
            Card {
                // الكود الذي سجّل الإطار: بدونه لا يُعرف لأي عطل تخص هذه الظروف
                val frameCode = d.freezeDtc
                if (frameCode != null) {
                    val frameTitle = remember(frameCode) { DtcDb.find(frameCode)?.title.orEmpty() }
                    InfoRow(stringResource(R.string.freeze_trigger_code), frameCode, valueColor = Ink.warn, mono = true)
                    if (frameTitle.isNotBlank()) {
                        Text(frameTitle, fontSize = 15.sp, color = Ink.textDim, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                if (d.freeze.isEmpty()) {
                    if (frameCode == null) {
                        Text(stringResource(R.string.freeze_none), fontSize = 19.sp, color = Ink.text)
                    }
                } else {
                    d.freeze.forEach { (p, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(p.labelRes),
                                fontSize = 18.sp,
                                color = Ink.textDim,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                String.format(
                                    Locale.US, "%.1f %s",
                                    displayValue(p, v, prefs) ?: v, displayUnit(p, prefs),
                                ),
                                fontSize = 19.sp, fontFamily = Mono, color = Ink.text,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DbPage(onBack: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf("") } // "" = الكل، أو P / B / C / U
    var maker by rememberSaveable { mutableStateOf("") } // "" = كل الشركات
    val dbLoaded by DtcDb.loaded.collectAsState()
    val list = remember(q, system, maker, dbLoaded) {
        DtcDb.search(q, system.firstOrNull(), maker.ifBlank { null })
    }
    // أكثر الشركات انتشاراً في الأكواد الخاصة، والشائعة في السوق العربي أولاً
    val makers = remember(dbLoaded) {
        val counts = DtcDb.makerCounts().toMap()
        val preferred = listOf("Toyota", "Nissan", "Kia", "Honda", "Lexus", "Mazda", "Suzuki", "Mitsubishi")
        val head = preferred.filter { counts.containsKey(it) }
        val tail = counts.keys.filter { it !in head }.sortedByDescending { counts[it] }
        (head + tail).take(20)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SubHeader(stringResource(R.string.db_card_title), onBack)
        OutlinedTextField(
            value = q,
            onValueChange = { q = it.take(40) },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.db_search), fontSize = 17.sp) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 19.sp, color = Ink.text),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val chips = listOf(
                "" to R.string.db_sys_all,
                "P" to R.string.db_sys_p,
                "B" to R.string.db_sys_b,
                "C" to R.string.db_sys_c,
                "U" to R.string.db_sys_u,
            )
            chips.forEach { (key, label) ->
                FilterChip(
                    selected = system == key,
                    onClick = { system = key },
                    label = { Text(stringResource(label), fontSize = 16.sp) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = maker.isEmpty(),
                onClick = { maker = "" },
                label = { Text(stringResource(R.string.db_maker_all), fontSize = 15.sp) },
            )
            makers.forEach { m ->
                FilterChip(
                    selected = maker == m,
                    onClick = { maker = if (maker == m) "" else m },
                    label = { Text(m, fontSize = 15.sp) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.db_results, list.size), fontSize = 15.sp, color = Ink.muted)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(list, key = { it.first }) { (code, _) -> FaultRow(Fault(code, false)) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun FaultRow(fault: Fault) {
    val dbLoaded by DtcDb.loaded.collectAsState()
    val info = remember(fault.code, dbLoaded) { DtcDb.find(fault.code) }
    val color: Color = when (info?.severity) {
        Severity.HIGH -> Ink.bad
        Severity.MEDIUM -> Ink.warn
        Severity.LOW -> Ink.ok
        null -> Ink.muted
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 10.dp),
    ) {
        Box(
            Modifier
                .width(5.dp)
                .fillMaxHeight()
                .background(color),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fault.code, fontFamily = Mono, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ink.text)
                if (fault.pending) {
                    Text(
                        " (" + stringResource(R.string.faults_pending) + ")",
                        fontSize = 15.sp,
                        color = Ink.muted,
                    )
                }
            }
            Text(
                info?.title ?: stringResource(R.string.faults_unknown),
                fontSize = 18.sp,
                color = Ink.text,
            )
            if (info != null) {
                if (info.makers.isNotEmpty()) {
                    Text(info.makers, fontSize = 14.sp, color = Ink.muted)
                }
                Text(info.advice, fontSize = 16.sp, color = Ink.muted, modifier = Modifier.padding(top = 3.dp))
                if (!info.translated) {
                    Text(stringResource(R.string.db_english_note), fontSize = 13.sp, color = Ink.muted)
                }
                // الأكواد الخاصة قد يختلف معناها بين الشركات: نعرض معاني الشركات الأخرى فقط
                // (الوصف القياسي الإنجليزي لنفس الكود لا يضيف شيئاً هنا).
                DtcDb.findAll(fault.code).drop(1).filter { it.makers.isNotEmpty() }.take(3).forEach { v ->
                    Text(
                        v.makers + ": " + v.title,
                        fontSize = 15.sp, color = Ink.textDim, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            } else {
                Text(
                    stringResource(R.string.faults_search_hint),
                    fontSize = 16.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
    HorizontalDivider(color = Ink.line)
}
