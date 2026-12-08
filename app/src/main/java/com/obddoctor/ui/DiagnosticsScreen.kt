package com.obddoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.obddoctor.DiagUi
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.report.PdfReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** صفحات التفاصيل التي تفتحها بطاقات شاشة الفحص. */
private enum class DiagPage { READINESS, MONITORS, COUNTERS, OPDATA, SERVICE, UNIT }

/** بطاقة قائمة: عنوان وسطر أو سطران في المنتصف وسهم للانتقال إلى التفاصيل (كما في التصميم المرجعي). */
@Composable
private fun NavCard(title: String, lines: List<String>, onClick: () -> Unit) {
    Card(Modifier.padding(bottom = 10.dp).clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    title,
                    fontSize = 18.sp,
                    color = Ink.text,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                lines.forEach {
                    Text(
                        it,
                        fontSize = 15.sp,
                        color = Ink.textDim,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Ink.text,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
fun DiagnosticsScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val d by vm.diag.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf<DiagPage?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // القراءة التلقائية مرتبطة بالاتصال وبتصفير النتائج
    LaunchedEffect(conn, d.done) {
        if (conn is Conn.Connected && !d.done && !d.loading) vm.runDiagnostics()
    }

    val current = page
    BackHandler(current != null) { page = null }
    if (current != null) {
        DiagDetail(current, d, vm, vm.settings.collectAsStateWithLifecycle().value.units) { page = null }
        return
    }

    val na = stringResource(R.string.diag_na)
    val ok = d.done && !d.error
    fun ratio(list: List<Pair<Int, Int>>?): String =
        if (!ok || list.isNullOrEmpty()) na else "${list.count { it.second == 2 }} / ${list.count { it.second != 0 }}"
    val ready = stringResource(R.string.diag_ready)
    val sinceReset = ratio(d.readiness).let { if (it == na) it else "$it $ready" }
    val thisCycle = ratio(d.thisCycle).let { if (it == na) it else "$it $ready" }
    val failed = if (ok) d.tests?.count { it.failed }?.toString() ?: na else na
    val counters = if (ok) d.counters?.size?.toString() ?: na else na
    val opData = if (ok && d.opData.isNotEmpty()) d.opData.size.toString() else na
    val service = if (ok) d.serviceCount?.toString() ?: na else na

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        if (d.loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                color = Ink.accent,
                trackColor = Ink.surface,
            )
        }
        if (!d.loading && conn !is Conn.Connected) {
            NotConnectedCard(onOpenConnect, Modifier.padding(top = 10.dp))
        }
        if (d.done && d.error) {
            Card(Modifier.padding(top = 10.dp)) {
                Text(stringResource(R.string.read_failed), fontSize = 14.sp, color = Ink.warn)
            }
        }

        InspectionBanner(d)

        NavCard(
            stringResource(R.string.diag_t_readiness),
            listOf(
                stringResource(R.string.diag_since_reset, sinceReset),
                stringResource(R.string.diag_this_cycle, thisCycle),
            ),
        ) { page = DiagPage.READINESS }
        NavCard(
            stringResource(R.string.diag_t_monitors),
            listOf(stringResource(R.string.diag_failed_s, failed)),
        ) { page = DiagPage.MONITORS }
        NavCard(
            stringResource(R.string.diag_counters),
            listOf(stringResource(R.string.diag_avail_s, counters)),
        ) { page = DiagPage.COUNTERS }
        NavCard(
            stringResource(R.string.diag_opdata),
            listOf(stringResource(R.string.diag_avail_s, opData)),
        ) { page = DiagPage.OPDATA }
        NavCard(
            stringResource(R.string.diag_t_service),
            listOf(stringResource(R.string.diag_avail_s, service)),
        ) { page = DiagPage.SERVICE }
        NavCard(
            stringResource(R.string.diag_t_unit),
            listOf(
                if (!ok) na
                else stringResource(R.string.diag_count) + ": " + d.dtcCount,
            ),
        ) { page = DiagPage.UNIT }

        if (conn is Conn.Connected) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.runDiagnostics() },
                enabled = !d.loading,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            ) { Text(stringResource(R.string.diag_run), fontSize = 14.sp) }
        }
        Spacer(Modifier.height(8.dp))
        // تقرير PDF: يجهّزه في خيط منفصل (الطباعة لا تعطّل الواجهة)
        OutlinedButton(
            onClick = {
                scope.launch {
                    val file = withContext(Dispatchers.IO) {
                        runCatching { PdfReport.build(context, buildReportData(context, vm)) }.getOrNull()
                    }
                    if (file != null) sharePdf(context, file) else
                        android.widget.Toast.makeText(context, R.string.report_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.report_pdf), fontSize = 14.sp, color = Ink.text) }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun DiagDetail(page: DiagPage, d: DiagUi, vm: ObdViewModel, prefs: UnitPrefs, onBack: () -> Unit) {
    val title = stringResource(
        when (page) {
            DiagPage.READINESS -> R.string.diag_t_readiness
            DiagPage.MONITORS -> R.string.diag_t_monitors
            DiagPage.COUNTERS -> R.string.diag_counters
            DiagPage.OPDATA -> R.string.diag_opdata
            DiagPage.SERVICE -> R.string.diag_t_service
            DiagPage.UNIT -> R.string.diag_t_unit
        },
    )
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onBack)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = stringResource(R.string.diag_back),
                tint = Ink.accent,
                modifier = Modifier.size(30.dp).rotate(180f),
            )
            Text(title, fontSize = 20.sp, color = Ink.accent, fontWeight = FontWeight.Medium)
        }
        when (page) {
            DiagPage.READINESS -> ReadinessDetail(d, vm)
            DiagPage.MONITORS -> MonitorsDetail(d)
            DiagPage.COUNTERS -> CountersDetail(d)
            DiagPage.OPDATA -> OpDataDetail(d, prefs)
            DiagPage.SERVICE -> ServiceDetail(d)
            DiagPage.UNIT -> UnitDetail(d, prefs)
        }
        Spacer(Modifier.height(28.dp))
    }
}
