package com.obddoctor.ui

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import java.util.Locale

@Composable
fun DiagnosticsScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val d by vm.diag.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    // نفس منطق شاشة الأعطال: القراءة التلقائية مرتبطة بالاتصال وبتصفير النتائج
    LaunchedEffect(conn, d.done) {
        if (conn is Conn.Connected && !d.done && !d.loading) vm.runDiagnostics()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        if (d.loading) {
            LinearProgressIndicator(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                color = Ink.accent,
                trackColor = Ink.surface,
            )
        }

        if (!d.done) {
            if (!d.loading && conn !is Conn.Connected) {
                NotConnectedCard(onOpenConnect, Modifier.padding(top = 10.dp))
            }
        } else {
            if (d.error) {
                Card(Modifier.padding(top = 10.dp)) {
                    Text(stringResource(R.string.read_failed), fontSize = 14.sp, color = Ink.warn)
                    d.voltage?.let {
                        InfoRow(stringResource(R.string.diag_voltage), String.format(Locale.US, "%.2f V", it), mono = true)
                    }
                    d.vin?.let {
                        InfoRow(stringResource(R.string.diag_vin), it, mono = true)
                    }
                }
            } else {
                Card(Modifier.padding(top = 10.dp)) {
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
                    d.voltage?.let {
                        InfoRow(stringResource(R.string.diag_voltage), String.format(Locale.US, "%.2f V", it), mono = true)
                    }
                    d.vin?.let {
                        InfoRow(stringResource(R.string.diag_vin), it, mono = true)
                    }
                }
            }

            SectionTitle(stringResource(R.string.diag_readiness))
            Card {
                if (d.readiness.isEmpty()) {
                    Text(stringResource(R.string.diag_empty), fontSize = 13.sp, color = Ink.muted)
                } else {
                    d.readiness.forEach { (id, status) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                id,
                                fontSize = 13.sp,
                                color = Ink.textDim,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                when (status) {
                                    2 -> stringResource(R.string.diag_ready)
                                    1 -> stringResource(R.string.diag_not_ready)
                                    else -> stringResource(R.string.diag_not_supported)
                                },
                                fontSize = 13.sp,
                                color = when (status) {
                                    2 -> Ink.ok
                                    1 -> Ink.warn
                                    else -> Ink.muted
                                },
                            )
                        }
                    }
                }
            }

            SectionTitle(stringResource(R.string.diag_freeze))
            Card {
                if (d.freeze.isEmpty()) {
                    Text(stringResource(R.string.diag_empty), fontSize = 13.sp, color = Ink.muted)
                } else {
                    d.freeze.forEach { (p, v) ->
                        InfoRow(
                            p.label,
                            String.format(Locale.US, "%.1f %s", v, p.unit),
                            mono = true,
                        )
                    }
                }
            }
        }

        if (conn is Conn.Connected) {
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { vm.runDiagnostics() },
                enabled = !d.loading,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            ) { Text(stringResource(R.string.diag_run), fontSize = 14.sp) }
        }

        Spacer(Modifier.height(28.dp))
    }
}
