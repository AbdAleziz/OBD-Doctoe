package com.obddoctor.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.Fault
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Severity

@Composable
fun FaultsScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val f by vm.faults.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    // المفاتيح: حالة الاتصال وf.done. لو اتصلنا والشاشة مفتوحة، أو تصفّرت النتائج (تغيير الوحدة)
    // نعيد القراءة تلقائياً بدل ترك شاشة فارغة.
    LaunchedEffect(conn, f.done) {
        if (conn is Conn.Connected && !f.done && !f.loading) vm.readFaults()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        if (f.loading) {
            LinearProgressIndicator(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                color = Ink.accent,
                trackColor = Ink.surface,
            )
            Text(
                stringResource(R.string.loading),
                fontSize = 14.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else if (f.done) {
            if (f.error) {
                Card(Modifier.padding(top = 10.dp)) {
                    Text(stringResource(R.string.read_failed), fontSize = 14.sp, color = Ink.warn)
                }
            } else {
                Card(Modifier.padding(top = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (f.items.isEmpty()) stringResource(R.string.faults_none)
                            else stringResource(R.string.faults_count, f.items.size),
                            fontSize = 17.sp,
                            color = Ink.text,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Pill(
                            if (f.mil) stringResource(R.string.faults_mil_on) else stringResource(R.string.faults_mil_off),
                            if (f.mil) Ink.bad else Ink.ok,
                        )
                    }
                }

                if (f.items.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.title_codes))
                    f.items.forEach { FaultRow(it) }
                }
            }

            if (f.clearFailed) {
                Text(
                    stringResource(R.string.faults_clear_failed),
                    fontSize = 13.sp,
                    color = Ink.warn,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { vm.readFaults() },
                    enabled = !f.loading,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                ) { Text(stringResource(R.string.faults_rescan), fontSize = 14.sp) }
                OutlinedButton(
                    onClick = { confirm = true },
                    enabled = !f.loading && f.items.isNotEmpty(),
                    shape = RoundedCornerShape(6.dp),
                ) { Text(stringResource(R.string.faults_clear), color = Ink.text, fontSize = 14.sp) }
            }
        } else if (conn !is Conn.Connected) {
            NotConnectedCard(onOpenConnect, Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Ink.surfaceHigh,
            title = { Text(stringResource(R.string.faults_clear_title), color = Ink.text) },
            text = { Text(stringResource(R.string.faults_clear_body), color = Ink.muted, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.clearFaults() }) {
                    Text(stringResource(R.string.faults_clear_confirm), color = Ink.bad)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text)
                }
            },
        )
    }
}

@Composable
private fun FaultRow(fault: Fault) {
    val info = DtcDb.find(fault.code)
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
                .width(4.dp)
                .fillMaxHeight()
                .background(color),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fault.code, fontFamily = Mono, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = Ink.text)
                if (fault.pending) {
                    Text(
                        " (" + stringResource(R.string.faults_pending) + ")",
                        fontSize = 12.sp,
                        color = Ink.muted,
                    )
                }
            }
            Text(
                info?.title ?: stringResource(R.string.faults_unknown),
                fontSize = 15.sp,
                color = Ink.text,
            )
            if (info != null) {
                Text(info.advice, fontSize = 13.sp, color = Ink.muted, modifier = Modifier.padding(top = 3.dp))
            } else {
                Text(
                    stringResource(R.string.faults_search_hint),
                    fontSize = 13.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
    HorizontalDivider(color = Ink.line)
}
