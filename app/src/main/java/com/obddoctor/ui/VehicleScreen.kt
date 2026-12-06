package com.obddoctor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.VehicleProfile

/**
 * إدارة ملفات السيارات: كل سيارة (من رقم الهيكل) لها إعداداتها وسجلها الخاص.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val log by vm.faultLog.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<VehicleProfile?>(null) }
    var deleting by remember { mutableStateOf<VehicleProfile?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.vehicles_title), onBack)
        if (vehicles.isEmpty()) {
            Card { Text(stringResource(R.string.vehicles_empty), fontSize = 14.sp, color = Ink.muted) }
        } else {
            vehicles.forEach { v ->
                val vSessions = sessions.count { it.vin == v.vin }
                val vSnaps = log.count { it.vin == v.vin }
                Card(Modifier.padding(bottom = 10.dp)) {
                    Text(
                        v.display,
                        fontSize = 19.sp,
                        color = Ink.text,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        v.vin,
                        fontFamily = Mono,
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    InfoRow(
                        stringResource(R.string.vehicles_sessions_n, vSessions),
                        "",
                    )
                    InfoRow(
                        stringResource(R.string.vehicles_snapshots_n, vSnaps),
                        "",
                    )
                    if (v.firstSeen > 0) {
                        InfoRow(stringResource(R.string.vehicles_first), stampOf(v.firstSeen), valueColor = Ink.muted)
                    }
                    if (v.lastSeen > 0) {
                        InfoRow(stringResource(R.string.vehicles_last), stampOf(v.lastSeen), valueColor = Ink.muted)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        OutlinedButtonLocal(
                            text = stringResource(R.string.vehicles_rename),
                            onClick = { editing = v },
                        )
                        OutlinedButtonLocal(
                            text = stringResource(R.string.vehicles_apply),
                            onClick = { vm.selectVehicle(v.vin) },
                        )
                        TextButton(onClick = { deleting = v }) {
                            Text(
                                stringResource(R.string.vehicles_delete),
                                fontSize = 14.sp,
                                color = Ink.bad,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    editing?.let { target ->
        var name by remember(target.vin) { mutableStateOf(target.nickname) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.vehicles_rename), color = Ink.text, fontSize = 20.sp) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = Ink.text),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameVehicle(target.vin, name)
                    editing = null
                }) { Text(stringResource(R.string.vehicles_save), color = Ink.accent, fontSize = 17.sp) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.vehicles_delete_title), color = Ink.text, fontSize = 20.sp) },
            text = {
                Text(
                    stringResource(R.string.vehicles_delete_body, target.display),
                    color = Ink.muted,
                    fontSize = 16.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteVehicle(target.vin)
                    deleting = null
                }) { Text(stringResource(R.string.vehicles_delete_confirm), color = Ink.bad, fontSize = 17.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }
}

@Composable
private fun OutlinedButtonLocal(text: String, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(text, fontSize = 14.sp, color = Ink.text)
    }
}
