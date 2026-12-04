package com.obddoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import com.obddoctor.R
import com.obddoctor.obd.DashItem
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.Pid
import com.obddoctor.obd.WidgetKind

private fun speedOf(v: Float?, mph: Boolean): Float? =
    v?.let { if (mph) it * 0.621371f else it }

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
    val items by vm.dash.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()

    val mph = settings.mph
    val speedUnit = if (mph) "mph" else "km/h"

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp),
    ) {
        ConnectionBanner(conn, (conn as? Conn.Connected)?.name)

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

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.status_section_main), Modifier.weight(1f))
            TextButton(onClick = onCustomize) {
                Text(stringResource(R.string.dash_customize), fontSize = 16.sp, color = Ink.accent)
            }
        }

        fun valueOf(p: Pid): Float? = if (p == Pid.SPEED) speedOf(live[p], mph) else live[p]
        fun unitOf(p: Pid): String = if (p == Pid.SPEED) speedUnit else p.unit

        var i = 0
        while (i < items.size) {
            val item = items[i]
            if (item.kind == WidgetKind.GAUGE) {
                val range = DashLayout.gaugeRange(item.pid, mph)
                if (range != null) {
                    ArcGauge(
                        value = valueOf(item.pid),
                        min = range.first,
                        max = range.second,
                        label = item.pid.label,
                        unit = unitOf(item.pid),
                        digits = item.pid.digits,
                    )
                }
                i++
            } else {
                val next = items.getOrNull(i + 1)?.takeIf { it.kind == WidgetKind.TILE }
                Row(
                    Modifier.padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ParamTile(
                        value = valueOf(item.pid),
                        label = item.pid.label,
                        unit = unitOf(item.pid),
                        digits = item.pid.digits,
                        modifier = Modifier.weight(1f),
                    )
                    if (next != null) {
                        ParamTile(
                            value = valueOf(next.pid),
                            label = next.pid.label,
                            unit = unitOf(next.pid),
                            digits = next.pid.digits,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(Modifier.weight(1f))
                    }
                }
                i += if (next != null) 2 else 1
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
                        .background(if (dragging) Ink.surfaceHigh else Ink.bg),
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
                        Text(item.pid.label, fontSize = 17.sp, color = Ink.text)
                        Text(
                            stringResource(if (item.kind == WidgetKind.GAUGE) R.string.dash_gauge else R.string.dash_tile),
                            fontSize = 13.sp,
                            color = Ink.muted,
                        )
                    }

                    val canGauge = DashLayout.gaugeRange(item.pid, false) != null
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
                    Text(p.label, fontSize = 16.sp, color = Ink.text, modifier = Modifier.weight(1f))
                    if (DashLayout.gaugeRange(p, false) != null) {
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
