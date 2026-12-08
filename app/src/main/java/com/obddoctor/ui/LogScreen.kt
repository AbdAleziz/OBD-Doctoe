package com.obddoctor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.LogSample
import com.obddoctor.data.LogSession
import com.obddoctor.data.SnapshotKind
import com.obddoctor.data.diffSnapshots
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Pid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** تنسيق وقت للعرض: 2026-12-05 10:37 */
fun stampOf(millis: Long): String =
    STAMP.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** مدة الجلسة بصيغة مقروءة: 12 د 30 ث */
@Composable
fun durationOf(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    // الأرقام تُمرَّر نصوصاً (ASCII) كما كان سابقاً، والوحدات تتبع لغة الواجهة
    return when {
        h > 0 -> stringResource(R.string.dur_h_m, h.toString(), m.toString())
        m > 0 -> stringResource(R.string.dur_m_s, m.toString(), s.toString())
        else -> stringResource(R.string.dur_s, s.toString())
    }
}

@Composable
fun LogScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    var page by rememberSaveable { mutableStateOf("main") }
    var sessionId by rememberSaveable { mutableStateOf("") }
    var beforeId by rememberSaveable { mutableStateOf("") }
    var afterId by rememberSaveable { mutableStateOf("") }
    BackHandler2(page != "main") { page = "main" }
    when (page) {
        "faults" -> FaultLogPage(vm, onRepair = { a, b -> beforeId = a; afterId = b; page = "repair" }) { page = "main" }
        "session" -> SessionPage(vm, sessionId) { page = "main" }
        "repair" -> RepairReportScreen(vm, beforeId, afterId) { page = "faults" }
        else -> LogMain(
            vm,
            onOpenConnect,
            onOpenFaults = { page = "faults" },
            onOpenSession = { id -> sessionId = id; page = "session" },
        )
    }
}

/** زر الرجوع: يرجع لصفحة السجل الرئيسية. */
@Composable
private fun BackHandler2(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled) { onBack() }
}

@Composable
private fun LogNavCard(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Ink.text)
            Text(subtitle, fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
        }
        Icon(
            painterResource(R.drawable.ic_chevron_down),
            contentDescription = null,
            tint = Ink.text,
            modifier = Modifier.size(30.dp).rotate(90f),
        )
    }
}

@Composable
private fun LogMain(
    vm: ObdViewModel,
    onOpenConnect: () -> Unit,
    onOpenFaults: () -> Unit,
    onOpenSession: (String) -> Unit,
) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val rec by vm.recording.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val faultLog by vm.faultLog.collectAsStateWithLifecycle()
    val live by vm.liveChart.collectAsStateWithLifecycle()
    // الحساسات التي تُسجَّل: يختارها المستخدم قبل بدء التسجيل
    var logPids by remember { mutableStateOf(vm.defaultLogPids.map { it.name }.toSet()) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        LogNavCard(
            stringResource(R.string.log_faults),
            stringResource(R.string.log_faults_sub, faultLog.size),
        ) { onOpenFaults() }
        Spacer(Modifier.height(14.dp))

        SectionTitle(stringResource(R.string.log_recorder))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (rec.active) Ink.bad else Ink.muted)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (rec.active) stringResource(R.string.log_recording) else stringResource(R.string.log_idle),
                    fontSize = 16.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (rec.active) {
                    Text(
                        stringResource(R.string.log_samples_n, rec.samples),
                        fontSize = 14.sp,
                        color = Ink.muted,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (rec.active) {
                Button(
                    onClick = { vm.stopRecording() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.surfaceHigh, contentColor = Ink.bad),
                ) { Text(stringResource(R.string.log_stop), fontSize = 17.sp) }
            } else {
                Button(
                    onClick = {
                        val chosen = logPids.mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }
                        vm.startRecording(if (chosen.isEmpty()) vm.defaultLogPids else chosen)
                    },
                    enabled = conn is Conn.Connected,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Ink.accent,
                        contentColor = Ink.bg,
                        disabledContainerColor = Ink.surfaceHigh,
                        disabledContentColor = Ink.muted,
                    ),
                ) { Text(stringResource(R.string.log_start), fontSize = 17.sp) }
            }
            if (conn !is Conn.Connected) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.log_need_connection), fontSize = 12.sp, color = Ink.muted)
                TextButton(onClick = onOpenConnect) {
                    Text(stringResource(R.string.status_open_conn), fontSize = 13.sp, color = Ink.accent)
                }
            }
        }

        if (!rec.active) {
            SectionTitle(stringResource(R.string.log_pick_pids))
            Card {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Pid.entries.forEach { p ->
                        FilterChip(
                            selected = p.name in logPids,
                            onClick = {
                                logPids = if (p.name in logPids) logPids - p.name else logPids + p.name
                            },
                            label = { Text(stringResource(p.labelRes), fontSize = 13.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.log_picked_n, logPids.size),
                    fontSize = 12.sp,
                    color = Ink.muted,
                )
            }
        }

        val prefs = vm.settings.collectAsStateWithLifecycle().value.units

        if (rec.active && live.isNotEmpty()) {
            SectionTitle(stringResource(R.string.log_live_chart))
            Card {
                rec.pids.forEach { p ->
                    TimeSeriesChart(live, p, prefs = prefs)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        SectionTitle(stringResource(R.string.log_sessions))
        if (sessions.isEmpty()) {
            Card { Text(stringResource(R.string.log_no_sessions), fontSize = 14.sp, color = Ink.muted) }
        } else {
            sessions.take(30).forEach { s -> SessionRow(vm, s, onOpenSession) }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** صف جلسة محفوظة: التاريخ والمدة والعدد، مع مشاركة CSV وحذف. */
@Composable
private fun SessionRow(vm: ObdViewModel, session: LogSession, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ink.surfaceHigh,
            title = { Text(stringResource(R.string.log_delete), color = Ink.text, fontSize = 20.sp) },
            text = { Text(stringResource(R.string.log_delete_confirm, stampOf(session.startedAt)), color = Ink.muted, fontSize = 16.sp) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteSession(session.id) }) {
                    Text(stringResource(R.string.log_delete), color = Ink.bad, fontSize = 17.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 17.sp)
                }
            },
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.surface)
            .clickable { onOpen(session.id) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stampOf(session.startedAt),
                    fontSize = 16.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(
                        R.string.log_session_sub,
                        durationOf(session.durationMs),
                        session.sampleCount,
                    ),
                    fontSize = 13.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (session.carTitle.isNotBlank()) {
                    Text(
                        session.carTitle,
                        fontSize = 13.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_send),
                contentDescription = stringResource(R.string.log_share_csv),
                tint = Ink.accent,
                modifier = Modifier
                    .size(26.dp)
                    .clickable {
                        val f = vm.sessionCsvFile(session.id)
                        if (f != null) shareCsv(context, f) else
                            android.widget.Toast.makeText(context, R.string.log_share_missing, android.widget.Toast.LENGTH_SHORT).show()
                    },
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.log_delete),
                tint = Ink.bad,
                modifier = Modifier
                    .size(26.dp)
                    .clickable { confirmDelete = true },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

/** صفحة جلسة محفوظة: المخطط لكل حساس + إحصاء + مشاركة CSV. */
@Composable
private fun SessionPage(vm: ObdViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val session = sessions.firstOrNull { it.id == id }
    var samples by remember(id) { mutableStateOf<List<LogSample>>(emptyList()) }
    LaunchedEffect(id) {
        samples = withContext(Dispatchers.IO) { vm.sessionSamples(id) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.log_session_title), onBack)
        if (session == null) {
            Text(stringResource(R.string.log_no_sessions), fontSize = 15.sp, color = Ink.muted)
            Spacer(Modifier.height(24.dp))
            return@Column
        }
        Card {
            InfoRow(stringResource(R.string.log_started_at), stampOf(session.startedAt))
            InfoRow(stringResource(R.string.log_duration), durationOf(session.durationMs))
            InfoRow(stringResource(R.string.log_samples_n, session.sampleCount), "")
            if (session.vin.isNotBlank()) InfoRow(stringResource(R.string.diag_vin), session.vin, mono = true)
            if (session.carTitle.isNotBlank()) InfoRow(stringResource(R.string.log_car), session.carTitle)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val f = vm.sessionCsvFile(session.id)
                    if (f != null) shareCsv(context, f)
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            ) { Text(stringResource(R.string.log_share_csv), fontSize = 15.sp) }
            OutlinedButton(
                onClick = { vm.deleteSession(session.id); onBack() },
                shape = RoundedCornerShape(10.dp),
            ) { Text(stringResource(R.string.log_delete), fontSize = 15.sp, color = Ink.text) }
        }
        val prefs = vm.settings.collectAsStateWithLifecycle().value.units
        SectionTitle(stringResource(R.string.log_charts))
        val pids = session.pids.mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }
        if (samples.isEmpty()) {
            Card { Text(stringResource(R.string.log_chart_empty), fontSize = 14.sp, color = Ink.muted) }
        } else {
            pids.forEach { p ->
                Card(Modifier.padding(bottom = 10.dp)) {
                    TimeSeriesChart(samples, p, prefs = prefs)
                    val st = statsOf(samples, p)
                    if (st != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.log_stat_min, st.min),
                                fontSize = 12.sp,
                                color = Ink.muted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.log_stat_avg, st.avg),
                                fontSize = 12.sp,
                                color = Ink.muted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.log_stat_max, st.max),
                                fontSize = 12.sp,
                                color = Ink.muted,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** سجل الأعطال: لقطات محفوظة + وضع مقارنة (قبل/بعد). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FaultLogPage(vm: ObdViewModel, onRepair: (String, String) -> Unit, onBack: () -> Unit) {
    val log by vm.faultLog.collectAsStateWithLifecycle()
    var compare by rememberSaveable { mutableStateOf(false) }
    var selA by remember { mutableStateOf<FaultSnapshot?>(null) }
    var selB by remember { mutableStateOf<FaultSnapshot?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.log_faults), onBack)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = compare,
                onClick = {
                    compare = !compare
                    selA = null
                    selB = null
                },
                label = { Text(stringResource(R.string.log_compare), fontSize = 15.sp) },
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.log_snapshots_n, log.size),
                fontSize = 13.sp,
                color = Ink.muted,
            )
        }
        if (compare) {
            Spacer(Modifier.height(8.dp))
            Card {
                Text(
                    if (selA == null) stringResource(R.string.log_pick_before)
                    else if (selB == null) stringResource(R.string.log_pick_after)
                    else stringResource(R.string.log_compare_done),
                    fontSize = 14.sp,
                    color = Ink.text,
                )
                if (selA != null || selB != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { selA = null; selB = null }, shape = RoundedCornerShape(10.dp)) {
                            Text(stringResource(R.string.log_reset_pick), fontSize = 14.sp, color = Ink.text)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (log.isEmpty()) {
            Card { Text(stringResource(R.string.log_faults_empty), fontSize = 14.sp, color = Ink.muted) }
        } else {
            log.forEach { snap ->
                SnapshotRow(snap, compare, selA?.id == snap.id, selB?.id == snap.id) {
                    if (!compare) return@SnapshotRow
                    if (selA == null || selA?.id == snap.id) {
                        selA = snap
                        if (selB?.id == snap.id) selB = null
                    } else if (selB == null || selB?.id == snap.id) {
                        selB = snap
                    } else {
                        selA = selB
                        selB = snap
                    }
                }
            }
        }

        val a = selA
        val b = selB
        if (compare && a != null && b != null) {
            SectionTitle(stringResource(R.string.log_compare_result))
            DiffCard(a, b)
            Spacer(Modifier.height(10.dp))
            // تقرير قبل/بعد: وثيقة تُعطى للزبون إثباتاً بإصلاح العطل
            OutlinedButton(
                onClick = { onRepair(a.id, b.id) },
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.rep2_make_report), fontSize = 14.sp, color = Ink.text) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** صف لقطة في السجل. */
@Composable
private fun SnapshotRow(
    snap: FaultSnapshot,
    compare: Boolean,
    isA: Boolean,
    isB: Boolean,
    onPick: () -> Unit,
) {
    val color = when {
        isA -> Ink.accent
        isB -> Ink.ok
        else -> Ink.line
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.surface)
            .clickable { onPick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 4.dp, height = 40.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stampOf(snap.timestamp),
                    fontSize = 16.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                )
                Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(
                        when (snap.kind) {
                            SnapshotKind.SCAN -> stringResource(R.string.log_kind_scan)
                            SnapshotKind.BEFORE_CLEAR -> stringResource(R.string.log_kind_before)
                            SnapshotKind.AFTER_CLEAR -> stringResource(R.string.log_kind_after)
                        },
                        when (snap.kind) {
                            SnapshotKind.SCAN -> Ink.muted
                            SnapshotKind.BEFORE_CLEAR -> Ink.warn
                            SnapshotKind.AFTER_CLEAR -> Ink.ok
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.log_codes_n, snap.codes.size),
                        fontSize = 13.sp,
                        color = Ink.muted,
                    )
                    if (snap.mil) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.faults_mil_on),
                            fontSize = 12.sp,
                            color = Ink.bad,
                        )
                    }
                }
                if (snap.carTitle.isNotBlank()) {
                    Text(
                        snap.carTitle,
                        fontSize = 13.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (compare && (isA || isB)) {
                Pill(if (isA) stringResource(R.string.log_before) else stringResource(R.string.log_after), Ink.accent)
            }
        }
        // عرض أكواد اللقطة مع الشرح العربي
        snap.codes.take(4).forEach { c ->
            val info = remember(c.code) { DtcDb.find(c.code) }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(c.code, fontFamily = Mono, fontSize = 15.sp, color = Ink.accent, modifier = Modifier.width(74.dp))
                Text(
                    info?.title ?: stringResource(R.string.faults_unknown),
                    fontSize = 13.sp,
                    color = Ink.textDim,
                    maxLines = 2,
                )
            }
        }
        if (snap.codes.size > 4) {
            Text(
                stringResource(R.string.log_more_codes, snap.codes.size - 4),
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

/** نتيجة المقارنة بين لقطتين. */
@Composable
private fun DiffCard(a: FaultSnapshot, b: FaultSnapshot) {
    val d = diffSnapshots(a, b)
    Card {
        Text(
            stringResource(R.string.log_diff_title, stampOf(a.timestamp), stampOf(b.timestamp)),
            fontSize = 13.sp,
            color = Ink.muted,
        )
        Spacer(Modifier.height(8.dp))
        DiffGroup(stringResource(R.string.log_kept), d.kept, Ink.ok)
        DiffGroup(stringResource(R.string.log_added), d.added, Ink.warn)
        DiffGroup(stringResource(R.string.log_removed), d.removed, Ink.bad)
        if (!d.changed) {
            Text(
                stringResource(R.string.log_diff_same),
                fontSize = 14.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun DiffGroup(title: String, codes: List<String>, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Text(title, fontSize = 14.sp, color = color, fontWeight = FontWeight.Medium, modifier = Modifier.width(74.dp))
        Text(
            if (codes.isEmpty()) "—" else codes.joinToString(stringResource(R.string.list_sep) + " "),
            fontFamily = Mono,
            fontSize = 14.sp,
            color = Ink.text,
        )
    }
}
