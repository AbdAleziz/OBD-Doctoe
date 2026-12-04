package com.obddoctor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.PidState
import com.obddoctor.R
import com.obddoctor.obd.Group
import com.obddoctor.obd.Pid
import java.util.Locale

@Composable
fun SensorsScreen(vm: ObdViewModel) {
    val live by vm.live.collectAsStateWithLifecycle()
    val avail by vm.available.collectAsStateWithLifecycle()
    val raw by vm.rawHex.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            stringResource(R.string.sensors_hint),
            fontSize = 12.sp,
            color = Ink.muted,
            modifier = Modifier.padding(top = 10.dp),
        )

        Group.entries.forEach { g ->
            val items = Pid.entries.filter { it.group == g }
            if (items.isEmpty()) return@forEach
            SectionTitle(g.ar)
            Card {
                items.forEachIndexed { index, p ->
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
                            Text(p.label, fontSize = 14.sp, color = Ink.text)
                            Text(
                                "PID " + p.id + (raw[p]?.let { " - " + it } ?: ""),
                                fontFamily = Mono,
                                fontSize = 10.sp,
                                color = Ink.muted,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (v == null) "--" else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.') + " " + p.unit,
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
                    if (index != items.lastIndex) HorizontalDivider(color = Ink.line)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
