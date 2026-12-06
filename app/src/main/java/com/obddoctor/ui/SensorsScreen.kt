package com.obddoctor.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.PidState
import com.obddoctor.R
import com.obddoctor.obd.Group
import com.obddoctor.obd.Pid
import com.obddoctor.obd.UnitPrefs
import java.util.Locale

private fun fmt(p: Pid, v: Float, prefs: UnitPrefs): String {
    val shown = displayValue(p, v, prefs) ?: v
    val unit = displayUnit(p, prefs)
    return String.format(Locale.US, "%.2f", shown).trimEnd('0').trimEnd('.') +
        (if (unit.isEmpty()) "" else " " + unit)
}

/** نص القراءات الحالية للمشاركة. يرجع null إن لم تكن هناك أي قراءة. */
fun sensorsShareText(
    context: Context,
    header: String,
    sel: List<Pid>,
    live: Map<Pid, Float>,
    prefs: UnitPrefs,
): String? {
    val lines = sel.mapNotNull { p ->
        live[p]?.let { context.getString(p.labelRes) + ": " + fmt(p, it, prefs) }
    }
    if (lines.isEmpty()) return null
    return header + "\n" + lines.joinToString("\n")
}

fun shareSensors(context: Context, text: String?) {
    if (text == null) {
        Toast.makeText(context, R.string.sensors_share_empty, Toast.LENGTH_SHORT).show()
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.sensors_share)))
}

@Composable
fun SensorsScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val live by vm.live.collectAsStateWithLifecycle()
    val avail by vm.available.collectAsStateWithLifecycle()
    val raw by vm.rawHex.collectAsStateWithLifecycle()
    val sel by vm.sensorSel.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val prefs = settings.units

    // بدون اتصال: شاشة فارغة كما في التصميم المرجعي، والضغط عليها يفتح قائمة الاتصال
    if (conn !is Conn.Connected) {
        Box(
            Modifier.fillMaxSize().clickable(onClick = onOpenConnect),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.sensors_empty_title),
                    fontSize = 22.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(R.string.sensors_empty_body),
                    fontSize = 17.sp,
                    color = Ink.textDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp),
                )
            }
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        if (sel.isEmpty()) {
            Card {
                Text(stringResource(R.string.sensors_none_selected), fontSize = 14.sp, color = Ink.muted)
            }
        } else {
            Card {
                sel.forEachIndexed { index, p ->
                    val v = live[p]
                    val state = avail[p]
                    val ok = state == PidState.OK
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(p.labelRes), fontSize = 14.sp, color = Ink.text)
                            Text(
                                if (p.derived) {
                                    stringResource(R.string.sensors_computed)
                                } else {
                                    "PID " + p.id + (raw[p]?.let { " - " + it } ?: "")
                                },
                                fontFamily = Mono,
                                fontSize = 10.sp,
                                color = Ink.muted,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (v == null) "--" else fmt(p, v, prefs),
                                fontFamily = Mono,
                                fontSize = 15.sp,
                                color = when {
                                    v == null -> Ink.textDim
                                    ok -> Ink.accent
                                    else -> Ink.muted
                                },
                            )
                            Text(
                                when (state) {
                                    PidState.OK -> stringResource(R.string.sensors_available)
                                    PidState.UNSUPPORTED -> stringResource(R.string.sensors_unsupported)
                                    PidState.INVALID -> stringResource(R.string.sensors_invalid)
                                    null -> "…"
                                },
                                fontSize = 10.sp,
                                color = when (state) {
                                    PidState.UNSUPPORTED -> Ink.bad.copy(alpha = 0.75f)
                                    PidState.INVALID -> Ink.warn
                                    else -> Ink.muted
                                },
                            )
                        }
                    }
                    if (index != sel.lastIndex) HorizontalDivider(color = Ink.line)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** نافذة اختيار الحساسات (زر +): علامة صح لكل حساس، والتغيير يُحفظ فورًا. */
@Composable
fun SensorPickerDialog(vm: ObdViewModel, onDismiss: () -> Unit) {
    val sel by vm.sensorSel.collectAsStateWithLifecycle()
    val avail by vm.available.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text(stringResource(R.string.sensors_add_title), color = Ink.text, fontSize = 20.sp) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Group.entries.forEach { g ->
                    val items = Pid.entries.filter { it.group == g }
                    if (items.isEmpty()) return@forEach
                    Text(
                        stringResource(g.labelRes),
                        fontSize = 14.sp,
                        color = Ink.accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    )
                    items.forEach { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleSensor(p) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = p in sel,
                                onCheckedChange = { vm.toggleSensor(p) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Ink.accent,
                                    checkmarkColor = Ink.bg,
                                    uncheckedColor = Ink.muted,
                                ),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(p.labelRes), fontSize = 15.sp, color = Ink.text)
                                if (avail[p] == PidState.UNSUPPORTED) {
                                    Text(
                                        stringResource(R.string.sensors_unsupported),
                                        fontSize = 11.sp,
                                        color = Ink.bad.copy(alpha = 0.75f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sensors_done), color = Ink.accent, fontSize = 16.sp)
            }
        },
    )
}
