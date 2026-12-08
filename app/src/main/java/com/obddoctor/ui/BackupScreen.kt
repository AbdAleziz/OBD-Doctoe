package com.obddoctor.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.readTextBounded
import com.obddoctor.data.BackupProblem
import com.obddoctor.data.BackupReminderState
import com.obddoctor.data.ImportMode
import com.obddoctor.data.ImportOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * النسخ الاحتياطي اليدوي: تصدير نسخة واحدة من كل البيانات، أو استيرادها.
 *
 * الملفات تُنتقى عبر نظام التخزين (SAF) فلا يحتاج التطبيق أي صلاحية تخزين،
 * والنسخة الاحتياطية للسحابة والنقل بين الأجهزة تبقى معطّلة كما هي.
 */
@Composable
fun BackupScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupReminder by vm.backupReminder.collectAsStateWithLifecycle()
    val backupLastAt by vm.backupLastAt.collectAsStateWithLifecycle()
    val backupReminderOn by vm.backupReminderEnabled.collectAsStateWithLifecycle()
    var backupInterval by remember { mutableStateOf(7) }
    var password by remember { mutableStateOf("") }
    var encrypt by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var importText by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    // لا نجاح بلا كتابة فعلية: فشل الفتح = فشل
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: return@runCatching false
                    stream.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    }
                    true
                }.getOrDefault(false)
            }
            notice = if (ok) R.string.bk_export_ok else R.string.bk_export_failed
            // وقت آخر نسخة يُحدَّث عند نجاح الكتابة الفعلية فقط
            if (ok) vm.recordBackupWritten(System.currentTimeMillis())
        }
    }

    /** يبدأ التصدير (نفسه من الزر ومن شريط التذكير). */
    fun startExport() {
        busy = true
        vm.exportBackup(if (encrypt) password.ifBlank { null } else null) { text ->
            busy = false
            if (text == null) {
                notice = R.string.bk_export_failed
            } else {
                pendingExport = text
                createLauncher.launch(defaultFileName())
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readTextBounded() }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                notice = R.string.bk_import_failed
            } else {
                importText = text
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.bk_title), onBack)

        // ------------------------------------- شريط تذكير النسخة الاحتياطية
        if (backupReminder.state == BackupReminderState.OVERDUE) {
            Card(Modifier.padding(bottom = 10.dp)) {
                Text(
                    stringResource(R.string.bkr_overdue),
                    fontSize = 15.sp,
                    color = Ink.warn,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    backupLastAt?.let { stringResource(R.string.bkr_last_backup, stampOf(it)) }
                        ?: stringResource(R.string.bkr_never),
                    fontSize = 13.sp,
                    color = Ink.textDim,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Text(
                    stringResource(R.string.bkr_encrypt_hint),
                    fontSize = 12.sp,
                    color = Ink.warn,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { startExport() },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.bkr_export_now), fontSize = 14.sp, color = Ink.text) }
            }
        }

        Text(
            stringResource(R.string.bk_hint),
            fontSize = 13.sp,
            color = Ink.muted,
            modifier = Modifier.padding(bottom = 10.dp),
        )

        // ------------------------------------------------------ التصدير
        SectionTitle(stringResource(R.string.bk_export))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bk_encrypt), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.bk_encrypt_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = encrypt,
                    onCheckedChange = { encrypt = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            if (encrypt) {
                Spacer(Modifier.height(8.dp))
                FormField(
                    password,
                    { password = it.take(40) },
                    stringResource(R.string.bk_password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { startExport() },
                enabled = !busy,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.bk_export_now), fontSize = 15.sp) }
        }

        // ------------------------------------------------------ الاستيراد
        SectionTitle(stringResource(R.string.bk_import))
        Card {
            Text(
                stringResource(R.string.bk_import_desc),
                fontSize = 13.sp,
                color = Ink.textDim,
            )
            Spacer(Modifier.height(8.dp))
            FormField(
                password,
                { password = it.take(40) },
                stringResource(R.string.bk_password_optional),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { openLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !busy,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.bk_import_now), fontSize = 15.sp, color = Ink.text) }
        }

        // ------------------------------------------------ تذكير دوري
        SectionTitle(stringResource(R.string.bkr_title))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bkr_title), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.bkr_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = backupReminderOn,
                    onCheckedChange = { vm.setBackupReminder(it, backupInterval) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
            if (backupReminderOn) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 7, 14, 30).forEach { days ->
                        ChoiceChip(
                            stringResource(R.string.bkr_interval_days, days.toString()),
                            backupInterval == days,
                            Ink.accent,
                            Modifier.weight(1f),
                            compact = true,
                        ) {
                            backupInterval = days
                            vm.setBackupReminder(true, days)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.bk_data_warning),
            fontSize = 12.sp,
            color = Ink.warn,
        )

        notice?.let { res ->
            Text(
                stringResource(res),
                fontSize = 13.sp,
                color = Ink.ok,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
    }

    // ------------------------------------- حوار اختيار طريقة الاستيراد
    val text = importText
    if (text != null) {
        AlertDialog(
            onDismissRequest = { importText = null },
            containerColor = Ink.surfaceHigh,
            title = { Text(stringResource(R.string.bk_mode_title), color = Ink.text, fontSize = 19.sp) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.bk_mode_body),
                        color = Ink.muted,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.bk_data_warning),
                        color = Ink.warn,
                        fontSize = 13.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    importText = null
                    busy = true
                    vm.importBackup(text, password.ifBlank { null }, ImportMode.REPLACE) { outcome ->
                        busy = false
                        notice = when (outcome) {
                            is ImportOutcome.Done -> R.string.bk_import_done
                            is ImportOutcome.Failed -> problemRes(outcome.problem)
                        }
                    }
                }) { Text(stringResource(R.string.bk_mode_replace), color = Ink.bad, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = {
                    importText = null
                    busy = true
                    vm.importBackup(text, password.ifBlank { null }, ImportMode.MERGE) { outcome ->
                        busy = false
                        notice = when (outcome) {
                            is ImportOutcome.Done -> R.string.bk_import_done
                            is ImportOutcome.Failed -> problemRes(outcome.problem)
                        }
                    }
                }) { Text(stringResource(R.string.bk_mode_merge), color = Ink.accent, fontSize = 16.sp) }
            },
        )
    }
}

/** اسم الملف المقترح: نسخة بتاريخ ووقت. */
private fun defaultFileName(): String {
    val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm").format(LocalDateTime.now())
    return "workshop_backup_" + stamp + ".json"
}

/** رسالة عربية لكل سبب رفض. */
private fun problemRes(problem: BackupProblem): Int = when (problem) {
    BackupProblem.NOT_JSON -> R.string.bk_problem_not_json
    BackupProblem.WRONG_FORMAT -> R.string.bk_problem_wrong_format
    BackupProblem.UNSUPPORTED_FORMAT -> R.string.bk_problem_unsupported
    BackupProblem.UNSUPPORTED_SCHEMA -> R.string.bk_problem_schema
    BackupProblem.MISSING_PAYLOAD -> R.string.bk_problem_corrupt
    BackupProblem.CHECKSUM_MISMATCH -> R.string.bk_problem_checksum
    BackupProblem.WRONG_PASSWORD -> R.string.bk_problem_password
    BackupProblem.CORRUPT -> R.string.bk_problem_corrupt
}
