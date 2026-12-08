package com.obddoctor.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import com.obddoctor.data.CodeStat
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.JobEvent
import com.obddoctor.data.StatsCsv
import com.obddoctor.data.StatsRange
import com.obddoctor.data.StoreFiles
import com.obddoctor.data.codeStats
import com.obddoctor.data.dayKey
import com.obddoctor.data.deriveJobs
import com.obddoctor.data.monthKey
import com.obddoctor.data.monthlyStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/** نتيجة آخر محاولة تصدير: لا شيء بعد، أو نجاح، أو فشل. */
private enum class ExportResult { NONE, OK, FAIL }

/**
 * شاشة إحصائيات الورشة: شغلات الشهور وأكوادها الأكثر تكراراً مع تصدير CSV.
 *
 * الشاشة لا تلمس نموذج البيانات (ObdViewModel): تُعطى سجل الأحداث ولقطات الأعطال
 * جاهزين، فتبقى مستقلة وقابلة للاختبار.
 *
 * @param events سجل أحداث مراحل الشغل (مصدر إحصائيات الشهور).
 * @param snapshots لقطات الأعطال المحفوظة (مصدر عدّ الأكواد).
 * @param onBack زر الرجوع.
 */
@Composable
fun WorkshopStatsScreen(
    events: List<JobEvent>,
    snapshots: List<FaultSnapshot>,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var range by rememberSaveable { mutableStateOf(StatsRange.LAST_3_MONTHS) }
    var exportResult by remember { mutableStateOf(ExportResult.NONE) }

    val zone = remember { ZoneId.systemDefault() }
    val now = remember { System.currentTimeMillis() }

    val jobs = remember(events) { deriveJobs(events) }
    val firstAt = remember(events) { events.minOfOrNull { it.at } }
    val months = remember(jobs, range, now, zone, firstAt) {
        monthlyStats(jobs, range, now, zone, firstAt)
    }
    val codes = remember(snapshots, zone) { codeStats(snapshots, zone) }

    val emptyText = stringResource(R.string.st_empty)
    val noDataText = stringResource(R.string.st_no_data_months)
    val exportedText = stringResource(R.string.st_exported)
    val failedText = stringResource(R.string.st_export_failed)

    val exportMonths: () -> Unit = {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                writeStatsFile(
                    context,
                    StatsCsv.monthsFileName(monthKey(now, zone)),
                    StatsCsv.monthsCsv(months),
                )
            }
            if (file != null) {
                shareCsv(context, file)
                exportResult = ExportResult.OK
            } else {
                exportResult = ExportResult.FAIL
            }
        }
    }
    val exportCodes: () -> Unit = {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                writeStatsFile(
                    context,
                    StatsCsv.codesFileName(monthKey(now, zone)),
                    StatsCsv.codesCsv(codes.top),
                )
            }
            if (file != null) {
                shareCsv(context, file)
                exportResult = ExportResult.OK
            } else {
                exportResult = ExportResult.FAIL
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.st_title), onBack)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                text = stringResource(R.string.st_range_3m),
                selected = range == StatsRange.LAST_3_MONTHS,
                color = Ink.accent,
                compact = true,
            ) { range = StatsRange.LAST_3_MONTHS }
            ChoiceChip(
                text = stringResource(R.string.st_range_12m),
                selected = range == StatsRange.LAST_12_MONTHS,
                color = Ink.accent,
                compact = true,
            ) { range = StatsRange.LAST_12_MONTHS }
            ChoiceChip(
                text = stringResource(R.string.st_range_all),
                selected = range == StatsRange.ALL,
                color = Ink.accent,
                compact = true,
            ) { range = StatsRange.ALL }
        }

        if (firstAt != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.st_data_from, dayKey(firstAt, zone)),
                fontSize = 13.sp,
                color = Ink.muted,
            )
        }

        SectionTitle(stringResource(R.string.st_month))
        Card {
            if (months.isEmpty()) {
                Text(emptyText, fontSize = 15.sp, color = Ink.muted)
            } else {
                Row(Modifier.fillMaxWidth()) {
                    TableCell(stringResource(R.string.st_month), 1.25f)
                    TableCell(stringResource(R.string.st_received), 0.85f)
                    TableCell(stringResource(R.string.st_completed), 0.95f)
                    TableCell(stringResource(R.string.st_avg), 1.5f)
                    TableCell(stringResource(R.string.st_median), 1.3f)
                    TableCell(stringResource(R.string.st_n), 0.6f)
                    TableCell(stringResource(R.string.st_excluded), 0.9f)
                }
                Spacer(Modifier.height(4.dp))
                months.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TableCell(m.month, 1.25f, mono = true)
                        if (!m.hasData) {
                            TableCell(noDataText, 6.1f, color = Ink.muted)
                        } else {
                            TableCell((m.received ?: 0).toString(), 0.85f, mono = true)
                            TableCell((m.completed ?: 0).toString(), 0.95f, mono = true)
                            TableCell(durationText(m.avgRepairMs), 1.5f)
                            TableCell(durationText(m.medianRepairMs), 1.3f)
                            TableCell((m.n ?: 0).toString(), 0.6f, mono = true)
                            TableCell((m.excluded ?: 0).toString(), 0.9f, mono = true)
                        }
                    }
                }
            }
        }

        SectionTitle(stringResource(R.string.st_top_codes))
        Card {
            if (codes.top.isEmpty()) {
                Text(emptyText, fontSize = 15.sp, color = Ink.muted)
            } else {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.st_code_count), fontSize = 12.sp, color = Ink.muted)
                }
                codes.top.forEachIndexed { index, c ->
                    CodeRow(c)
                    if (index < codes.top.size - 1) HorizontalDivider(color = Ink.line)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.st_pending_excluded),
                fontSize = 13.sp,
                color = Ink.muted,
            )
            Spacer(Modifier.height(2.dp))
            InfoRow(
                stringResource(R.string.st_repair_count),
                codes.pendingExcluded.toString(),
                mono = true,
            )
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = exportMonths,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            ) { Text(stringResource(R.string.st_export_months), fontSize = 15.sp) }
            OutlinedButton(
                onClick = exportCodes,
                shape = RoundedCornerShape(10.dp),
            ) { Text(stringResource(R.string.st_export_codes), fontSize = 15.sp, color = Ink.text) }
        }
        Spacer(Modifier.height(8.dp))
        when (exportResult) {
            ExportResult.OK -> Text(exportedText, fontSize = 14.sp, color = Ink.ok)
            ExportResult.FAIL -> Text(failedText, fontSize = 14.sp, color = Ink.bad)
            ExportResult.NONE -> Unit
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** خانة في الجدول: وزنُه يوزّع عرض الصف على الأعمدة. */
@Composable
private fun RowScope.TableCell(
    text: String,
    weight: Float,
    mono: Boolean = false,
    color: Color = Ink.textDim,
) {
    Text(
        text,
        modifier = Modifier.weight(weight).padding(horizontal = 2.dp),
        fontSize = 12.sp,
        fontFamily = if (mono) Mono else FontFamily.Default,
        color = color,
        maxLines = 2,
    )
}

/** مدة الإصلاح بصيغة «يوم وساعة»، أو «لا بيانات» إن لم تُعرف. */
@Composable
private fun durationText(millis: Long?): String {
    if (millis == null) return stringResource(R.string.st_no_data_months)
    val days = millis / 86_400_000L
    val hours = (millis % 86_400_000L) / 3_600_000L
    return stringResource(R.string.st_days_hours, days.toString(), hours.toString())
}

/** سطر كود عطل: الكود والوصف وعدد مرات ظهوره. */
@Composable
private fun CodeRow(c: CodeStat) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            c.code,
            fontFamily = Mono,
            fontSize = 14.sp,
            color = Ink.accent,
            modifier = Modifier.width(78.dp),
        )
        Text(
            c.title ?: stringResource(R.string.na),
            fontSize = 13.sp,
            color = Ink.textDim,
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        Spacer(Modifier.width(8.dp))
        Text(c.count.toString(), fontFamily = Mono, fontSize = 15.sp, color = Ink.text)
    }
}

/**
 * يكتب ملف CSV في مجلد التقارير.
 *
 * يُنشأ المجلد عند الحاجة، ولا يُعاد الملف إلا بعد نجاح الكتابة فعلاً
 * ( فلا يُعلن التطبيق نجاحاً قبل أن يكتب الملف ).
 */
private fun writeStatsFile(context: Context, name: String, text: String): File? {
    return try {
        val dir = StoreFiles.reports(context.filesDir)
        if (!dir.isDirectory && !dir.mkdirs()) {
            null
        } else {
            val file = File(dir, name)
            file.writeText(text, Charsets.UTF_8)
            if (file.isFile && file.length() > 0L) file else null
        }
    } catch (e: Exception) {
        null
    }
}
