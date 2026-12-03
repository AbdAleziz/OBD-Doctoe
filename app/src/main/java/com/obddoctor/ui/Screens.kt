package com.obddoctor.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.Fault
import com.obddoctor.ObdViewModel
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Pid
import com.obddoctor.obd.Severity
import java.util.Locale

enum class Screen { Home, Live, Faults }

@Composable
fun App(vm: ObdViewModel) {
    var screen by remember { mutableStateOf(Screen.Home) }
    val conn by vm.conn.collectAsStateWithLifecycle()
    LaunchedEffect(conn) { if (conn !is Conn.Connected) screen = Screen.Home }
    BackHandler(screen != Screen.Home) { screen = Screen.Home }

    Box(Modifier.fillMaxSize().background(Ink.bg).systemBarsPadding()) {
        when (screen) {
            Screen.Home -> HomeScreen(vm, conn) { screen = it }
            Screen.Live -> LiveScreen(vm) { screen = Screen.Home }
            Screen.Faults -> FaultsScreen(vm) { screen = Screen.Home }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Ink.text, modifier = Modifier.weight(1f))
        if (onBack != null) TextButton(onClick = onBack) { Text("رجوع", color = Ink.amber) }
    }
}

@Composable
private fun ListRow(title: String, subtitle: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp)) {
        Text(title, fontSize = 18.sp, color = if (enabled) Ink.text else Ink.muted)
        if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = Ink.muted)
    }
    HorizontalDivider(color = Ink.line)
}

// ---------------- الرئيسية ----------------
@Composable
private fun HomeScreen(vm: ObdViewModel, conn: Conn, open: (Screen) -> Unit) {
    val paired by vm.paired.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.loadPaired() }
    LaunchedEffect(Unit) {
        val needs = Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (needs) permission.launch(Manifest.permission.BLUETOOTH_CONNECT) else vm.loadPaired()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        TopBar("فاحص")

        val (dot, status) = when (conn) {
            is Conn.Connected -> Ink.ok to "متصل بـ ${conn.name}"
            is Conn.Connecting -> Ink.warn to "جاري الاتصال…"
            is Conn.Failed -> Ink.bad to conn.message
            Conn.Idle -> Ink.muted to "غير متصل"
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 24.dp)) {
            Box(Modifier.size(10.dp).background(dot, CircleShape))
            Spacer(Modifier.width(10.dp))
            Text(status, fontSize = 16.sp, color = Ink.text)
        }

        if (conn is Conn.Connected) {
            HorizontalDivider(color = Ink.line)
            ListRow("فحص الأعطال", "قراءة الأكواد المخزنة وشرحها") { open(Screen.Faults) }
            ListRow("البيانات الحية", "عدادات وقراءات المحرك مباشرة") { open(Screen.Live) }
            TextButton(onClick = vm::disconnect, modifier = Modifier.padding(top = 12.dp)) {
                Text("قطع الاتصال", color = Ink.amber)
            }
        } else {
            Text("اختر جهاز الاتصال", fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(bottom = 4.dp))
            HorizontalDivider(color = Ink.line)
            paired.forEach { p ->
                ListRow(p.name, "بلوتوث", conn !is Conn.Connecting) { vm.connectBluetooth(p) }
            }
            ListRow("WiFi", "192.168.0.10:35000", conn !is Conn.Connecting) { vm.connectWifi() }
            if (paired.isEmpty()) {
                Text(
                    "ما في أجهزة بلوتوث مقترنة. اقرن جهاز ELM327 من إعدادات الهاتف أولاً (الرمز غالباً 1234 أو 0000).",
                    fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}

// ---------------- البيانات الحية ----------------
@Composable
private fun LiveScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val data by vm.live.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        vm.startLive()
        onDispose { vm.stopLive() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        TopBar("البيانات الحية", onBack)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Gauge(data[Pid.RPM] ?: 0f, Pid.RPM.min, Pid.RPM.max, Pid.RPM.label, Pid.RPM.unit, Modifier.weight(1f))
            Gauge(data[Pid.SPEED] ?: 0f, Pid.SPEED.min, Pid.SPEED.max, Pid.SPEED.label, Pid.SPEED.unit, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Ink.line)
        Pid.entries.filter { it != Pid.RPM && it != Pid.SPEED }.forEach { p ->
            val v = data[p]
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(p.label, fontSize = 16.sp, color = Ink.text)
                Text(
                    if (v == null) "—" else String.format(Locale.US, if (p.max >= 100f) "%.0f %s" else "%.1f %s", v, p.unit),
                    fontFamily = Mono, fontSize = 16.sp, color = if (v == null) Ink.muted else Ink.amber,
                )
            }
            HorizontalDivider(color = Ink.line)
        }
    }
}

// ---------------- الأعطال ----------------
@Composable
private fun FaultsScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val f by vm.faults.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!f.done && !f.loading) vm.readFaults() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        TopBar("فحص الأعطال", onBack)
        when {
            f.loading -> {
                Text("جاري قراءة الأعطال…", color = Ink.muted)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink.amber, trackColor = Ink.track)
            }
            f.done -> {
                Text(
                    if (f.items.isEmpty()) "ما في أعطال مخزنة" else "عدد الأعطال: ${f.items.size}",
                    fontSize = 20.sp, color = Ink.text,
                )
                Text(
                    if (f.mil) "لمبة المحرك (MIL) شغالة" else "لمبة المحرك (MIL) مطفية",
                    fontSize = 14.sp, color = if (f.mil) Ink.bad else Ink.muted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                f.items.forEach { FaultRow(it) }
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = vm::readFaults, enabled = !f.loading, shape = RoundedCornerShape(6.dp)) { Text("إعادة الفحص") }
            OutlinedButton(
                onClick = { confirm = true },
                enabled = !f.loading && f.items.isNotEmpty(),
                shape = RoundedCornerShape(6.dp),
            ) { Text("مسح الأعطال", color = Ink.text) }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Ink.track,
            title = { Text("مسح الأعطال؟", color = Ink.text) },
            text = {
                Text(
                    "راح تنطفئ لمبة المحرك وتُصفَّر جاهزية الفحوصات. إذا العطل موجود فعلاً راح يرجع. سجّل الأكواد قبل المسح.",
                    color = Ink.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.clearFaults() }) { Text("مسح", color = Ink.bad) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء", color = Ink.text) } },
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
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 10.dp)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Spacer(Modifier.width(14.dp))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fault.code, fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Ink.text)
                if (fault.pending) Text("  (قيد الانتظار)", fontSize = 13.sp, color = Ink.muted)
            }
            Text(info?.title ?: "الكود غير موجود في القاعدة المحلية", fontSize = 16.sp, color = Ink.text)
            if (info != null) {
                Text("الخطورة: ${info.severity.ar}", fontSize = 14.sp, color = color, modifier = Modifier.padding(top = 2.dp))
                Text(info.advice, fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
            } else {
                Text("ابحث عن الكود حسب نوع سيارتك.", fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    HorizontalDivider(color = Ink.line)
}
