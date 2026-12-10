package com.obddoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.Ecu

enum class Tab(val title: Int, val label: Int, val icon: Int) {
    STATUS(R.string.title_status, R.string.tab_status, R.drawable.ic_status),
    CODES(R.string.title_codes, R.string.tab_codes, R.drawable.ic_codes),
    DIAG(R.string.title_diag, R.string.tab_diag, R.drawable.ic_diag),
    SENSORS(R.string.title_sensors, R.string.tab_sensors, R.drawable.ic_sensors),
    LOG(R.string.title_log, R.string.tab_log, R.drawable.ic_log),
    EXTRA(R.string.title_extra, R.string.tab_extra, R.drawable.ic_extras),
}

/**
 * نقطة الدخول: عند أول تشغيل (لم يُختر شكل بعد) تظهر شاشة اختيار الشكل،
 * وبعدها يُفتح التطبيق مباشرة بالشكل المحفوظ. التبديل لاحقاً من «إضافات ← المظهر».
 */
@Composable
fun App(vm: ObdViewModel) {
    val look by vm.look.collectAsStateWithLifecycle()
    if (look == null) {
        LookChooser(onPick = vm::setLook)
    } else {
        MainShell(vm)
    }
}

@Composable
private fun MainShell(vm: ObdViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.STATUS) }
    val ecu by vm.ecu.collectAsStateWithLifecycle()
    var showConnect by rememberSaveable { mutableStateOf(false) }
    var ecuMenu by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val sensorSel by vm.sensorSel.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val shareHeader = stringResource(R.string.sensors_share_header)

    BackHandler(tab != Tab.STATUS) { tab = Tab.STATUS }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.bgTop, Ink.bg, Ink.bgBottom)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    Box {
                        TopBar(
                            title = stringResource(tab.title),
                            ecuLabel = stringResource(ecu.labelRes),
                            onEcuClick = { ecuMenu = true },
                            trailing = {
                                if (tab == Tab.SENSORS) {
                                    Row {
                                        IconButton(onClick = {
                                            shareSensors(
                                                context,
                                                sensorsShareText(
                                                    context, shareHeader, sensorSel, vm.live.value, settings.units,
                                                ),
                                            )
                                        }) {
                                            Icon(
                                                painterResource(R.drawable.ic_send),
                                                contentDescription = stringResource(R.string.sensors_share),
                                                tint = Ink.textDim,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                        IconButton(onClick = { showPicker = true }) {
                                            Icon(
                                                painterResource(R.drawable.ic_add),
                                                contentDescription = stringResource(R.string.sensors_add_cd),
                                                tint = Ink.textDim,
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                    }
                                } else {
                                    IconButton(onClick = { showConnect = true }) {
                                        Icon(
                                            painterResource(R.drawable.ic_link),
                                            contentDescription = stringResource(R.string.conn_sheet_title),
                                            tint = Ink.textDim,
                                            modifier = Modifier.size(30.dp),
                                        )
                                    }
                                }
                            },
                        )
                        DropdownMenu(
                            expanded = ecuMenu,
                            onDismissRequest = { ecuMenu = false },
                        ) {
                            Ecu.entries.forEach { e ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(stringResource(e.labelRes), fontSize = 15.sp, color = Ink.text)
                                            Text(
                                                e.address + " - " + stringResource(e.hintRes),
                                                fontSize = 12.sp,
                                                color = Ink.muted,
                                            )
                                        }
                                    },
                                    onClick = {
                                        vm.setEcu(e)
                                        ecuMenu = false
                                    },
                                )
                            }
                        }
                    }
                    when (tab) {
                        Tab.STATUS -> StatusScreen(vm) { showConnect = true }
                        Tab.CODES -> FaultsScreen(vm) { showConnect = true }
                        Tab.DIAG -> DiagnosticsScreen(vm) { showConnect = true }
                        Tab.SENSORS -> SensorsScreen(vm) { showConnect = true }
                        Tab.LOG -> LogScreen(vm) { showConnect = true }
                        Tab.EXTRA -> ExtrasScreen(vm) { showConnect = true }
                    }
                }
            }
            BottomBar(tab) { tab = it }
        }
    }

    if (showConnect) ConnectSheet(vm) { showConnect = false }
    if (showPicker) SensorPickerDialog(vm) { showPicker = false }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    // شريط عائم بزجاج أزرق شفاف (على طريقة iOS)
    val shape = RoundedCornerShape(32.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Ink.navGlassTop, Ink.navGlassBottom)))
            .border(1.dp, Ink.navBorder, shape)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val active = t == current
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (active) Ink.navActive else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(t.icon),
                    contentDescription = null,
                    tint = if (active) Color.White else Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(t.label),
                    fontSize = 11.sp,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

/** شريط حالة الاتصال أعلى الشاشة (يظهر تحت الشريط العلوي). */
@Composable
fun ConnectionBanner(conn: Conn, extra: String? = null) {
    val (color, text) = when (conn) {
        is Conn.Connected -> Ink.ok to (extra ?: stringResource(R.string.conn_connected_short))
        is Conn.Connecting -> Ink.warn to stringResource(R.string.conn_connecting)
        is Conn.Failed -> Ink.bad to conn.message
        Conn.Idle -> Ink.muted to stringResource(R.string.conn_idle)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(color)
        Spacer(Modifier.size(8.dp))
        Text(text, fontSize = 15.sp, color = Ink.muted)
    }
}
