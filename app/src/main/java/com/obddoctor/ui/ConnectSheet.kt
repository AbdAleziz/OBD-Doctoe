package com.obddoctor.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(vm: ObdViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val conn by vm.conn.collectAsStateWithLifecycle()
    val paired by vm.paired.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.loadPaired()
    }

    LaunchedEffect(Unit) {
        val needs = Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (needs) permission.launch(Manifest.permission.BLUETOOTH_CONNECT) else vm.loadPaired()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Ink.navBg,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .background(Ink.muted, RoundedCornerShape(2.dp)),
                )
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 30.dp),
        ) {
            Text(
                stringResource(R.string.conn_sheet_title),
                fontSize = 19.sp,
                color = Ink.accent,
                fontWeight = FontWeight.Medium,
            )
            Row(
                Modifier.padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(
                    when (conn) {
                        is Conn.Connected -> Ink.ok
                        is Conn.Connecting -> Ink.warn
                        is Conn.Failed -> Ink.bad
                        Conn.Idle -> Ink.muted
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    when (val c = conn) {
                        is Conn.Connected -> stringResource(R.string.conn_connected, c.name)
                        is Conn.Connecting -> stringResource(R.string.conn_connecting)
                        is Conn.Failed -> c.message
                        Conn.Idle -> stringResource(R.string.conn_idle)
                    },
                    fontSize = 13.sp,
                    color = Ink.muted,
                )
            }

            // ---------- بلوتوث ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_bluetooth),
                    contentDescription = null,
                    tint = Ink.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.conn_bluetooth),
                    fontSize = 15.sp,
                    color = Ink.text,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.loadPaired() }) {
                    Icon(
                        painterResource(R.drawable.ic_refresh),
                        contentDescription = stringResource(R.string.conn_refresh),
                        tint = Ink.muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (paired.isEmpty()) {
                Text(
                    stringResource(R.string.conn_no_paired),
                    fontSize = 12.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                paired.forEach { p ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = conn !is Conn.Connecting) { vm.connectBluetooth(p) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 15.sp, color = Ink.text)
                            Text(p.address, fontFamily = Mono, fontSize = 11.sp, color = Ink.muted)
                        }
                        Text(
                            stringResource(R.string.conn_connect),
                            fontSize = 13.sp,
                            color = Ink.accent,
                        )
                    }
                }
            }

            // ---------- واي فاي ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_wifi),
                    contentDescription = null,
                    tint = Ink.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.conn_wifi),
                    fontSize = 15.sp,
                    color = Ink.text,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = settings.wifiHost,
                    onValueChange = { vm.setWifiHost(it) },
                    label = { Text(stringResource(R.string.conn_host), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.text,
                        unfocusedTextColor = Ink.text,
                        focusedBorderColor = Ink.accent,
                        unfocusedBorderColor = Ink.line,
                        focusedLabelColor = Ink.accent,
                        unfocusedLabelColor = Ink.muted,
                        cursorColor = Ink.accent,
                    ),
                )
                OutlinedTextField(
                    value = settings.wifiPort,
                    onValueChange = { vm.setWifiPort(it) },
                    label = { Text(stringResource(R.string.conn_port), fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(104.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.text,
                        unfocusedTextColor = Ink.text,
                        focusedBorderColor = Ink.accent,
                        unfocusedBorderColor = Ink.line,
                        focusedLabelColor = Ink.accent,
                        unfocusedLabelColor = Ink.muted,
                        cursorColor = Ink.accent,
                    ),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.conn_connect),
                    fontSize = 14.sp,
                    color = Ink.accent,
                    modifier = Modifier
                        .clickable(enabled = conn !is Conn.Connecting) {
                            vm.connectWifi()
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                )
                if (conn is Conn.Connected) {
                    Text(
                        stringResource(R.string.conn_disconnect),
                        fontSize = 14.sp,
                        color = Ink.bad,
                        modifier = Modifier
                            .clickable { vm.disconnect() }
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}
