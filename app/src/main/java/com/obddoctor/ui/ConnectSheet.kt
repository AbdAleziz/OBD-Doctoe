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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.TextButton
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

    val bleDevices by vm.bleDevices.collectAsStateWithLifecycle()
    val bleScanning by vm.bleScanning.collectAsStateWithLifecycle()

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.loadPaired()
    }

    // إذن البحث عن الأجهزة اللاسلكية: BLUETOOTH_SCAN من أندرويد 12،
    // وبلوتوث كلاسيكي (بدون إذن بحث) على الأقدم، حيث يلزم إذن الموقع لمسح BLE.
    val blePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        // كل الأذونات المطلوبة لازمة: مسح بلا اتصال (أو العكس) يبدأ ثم يفشل بصمت
        if (granted.isNotEmpty() && granted.values.all { it }) vm.startBleScan()
    }

    fun requestBleScan() {
        val needed = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_SCAN
            }
            // الربط بجهاز BLE يحتاج إذن الاتصال أيضاً، فنطلبه مع إذن المسح
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_CONNECT
            }
        } else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (needed.isEmpty()) vm.startBleScan() else blePermission.launch(needed.toTypedArray())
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
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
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
                    modifier = Modifier.weight(1f),
                )
                // أثناء الاتصال لا ينتظر المستخدم شيئاً: زر إلغاء واضح يوقف المحاولة فوراً
                if (conn is Conn.Connecting) {
                    TextButton(
                        onClick = { vm.cancelConnect() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(
                            stringResource(R.string.conn_cancel_connect),
                            fontSize = 13.sp,
                            color = Ink.bad,
                        )
                    }
                }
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

            // ---------- بلوتوث LE (أجهزة ELM327 اللاسلكية الحديثة) ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp, bottom = 6.dp),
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
                    stringResource(R.string.conn_ble),
                    fontSize = 15.sp,
                    color = Ink.text,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { if (bleScanning) vm.stopBleScan() else requestBleScan() }) {
                    Text(
                        stringResource(
                            if (bleScanning) R.string.conn_ble_stop else R.string.conn_ble_scan,
                        ),
                        fontSize = 13.sp,
                        color = Ink.accent,
                    )
                }
            }
            if (bleScanning && bleDevices.isEmpty()) {
                Text(
                    stringResource(R.string.conn_ble_scanning),
                    fontSize = 12.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else if (!bleScanning && bleDevices.isEmpty()) {
                Text(
                    stringResource(R.string.conn_ble_none),
                    fontSize = 12.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                bleDevices.forEach { d ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = conn !is Conn.Connecting) { vm.connectBle(d) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, fontSize = 15.sp, color = Ink.text)
                            Text(
                                d.address + " - " + d.rssi + " dBm",
                                fontFamily = Mono,
                                fontSize = 11.sp,
                                color = Ink.muted,
                            )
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
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
