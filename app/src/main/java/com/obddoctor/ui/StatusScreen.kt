package com.obddoctor.ui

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
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.Pid

private fun speedOf(v: Float?, mph: Boolean): Float? =
    v?.let { if (mph) it * 0.621371f else it }

@Composable
fun StatusScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val live by vm.live.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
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

        SectionTitle(stringResource(R.string.status_section_main))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ParamTile(
                value = live[Pid.RPM],
                label = Pid.RPM.label,
                unit = Pid.RPM.unit,
                digits = 0,
                modifier = Modifier.weight(1f),
            )
            ParamTile(
                value = speedOf(live[Pid.SPEED], mph),
                label = Pid.SPEED.label,
                unit = speedUnit,
                digits = 0,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(18.dp))
        RpmBar(live[Pid.RPM])
        Spacer(Modifier.height(6.dp))

        ArcGauge(
            value = live[Pid.RPM],
            min = 0f,
            max = 8000f,
            label = stringResource(R.string.status_gauge_rpm),
            unit = "rpm",
        )
        ArcGauge(
            value = speedOf(live[Pid.SPEED], mph),
            min = 0f,
            max = if (mph) 155f else 250f,
            label = stringResource(R.string.status_gauge_speed),
            unit = speedUnit,
        )

        SectionTitle(stringResource(R.string.status_section_more))

        val extra = listOf(
            Pid.COOLANT, Pid.LOAD, Pid.INTAKE_TEMP, Pid.VOLTS,
            Pid.MAF, Pid.THROTTLE, Pid.FUEL_LEVEL, Pid.MAP,
            Pid.SHORT_TRIM, Pid.LONG_TRIM, Pid.AMBIENT, Pid.OIL_TEMP,
            Pid.TIMING, Pid.FUEL_PRESSURE, Pid.ECONOMY, Pid.RUNTIME,
        )
        extra.chunked(2).forEach { pair ->
            Row(
                Modifier.padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { p ->
                    ParamTile(
                        value = live[p],
                        label = p.label,
                        unit = p.unit,
                        digits = p.digits,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
