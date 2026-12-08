package com.obddoctor.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.ChecklistEntry
import com.obddoctor.data.ChecklistItem
import com.obddoctor.data.ChecklistStatus
import com.obddoctor.data.ChecklistTemplate
import java.util.UUID

/**
 * قائمة الفحص الفني: يملؤها الفني بنداً بنداً، وتُحفظ لكل سيارة.
 *
 * قالبان: «قبل البيع» و«فحص ما بعد الإصلاح»، وبنودهما قابلة للتعديل.
 */
@Composable
fun ChecklistScreen(vm: ObdViewModel, vin: String, onBack: () -> Unit) {
    var template by rememberSaveable { mutableStateOf(ChecklistTemplate.POST_REPAIR) }
    var editing by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    if (editing) {
        ChecklistTemplateEditor(vm, template) { editing = false }
        return
    }

    val templates by vm.checklistTemplates.collectAsStateWithLifecycle()
    val runs by vm.checklistRuns.collectAsStateWithLifecycle()
    val items = templates[template] ?: emptyList()
    val existing = runs.firstOrNull { it.vin.equals(vin, ignoreCase = true) && it.template == template }
    var entries by remember(template, existing?.id) {
        mutableStateOf(existing?.entries?.associateBy { it.itemId } ?: emptyMap())
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.chk_title), onBack)

        // ------------------------------------------------- اختيار القالب
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChecklistTemplate.entries.forEach { t ->
                ChoiceChip(
                    stringResource(t.titleRes),
                    template == t,
                    Ink.accent,
                    Modifier.weight(1f),
                    compact = true,
                ) { template = t }
            }
        }
        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------------ التقدّم
        val answered = entries.size
        val total = items.size
        LinearProgressIndicator(
            progress = if (total == 0) 0f else answered.toFloat() / total,
            modifier = Modifier.fillMaxWidth(),
            color = Ink.accent,
            trackColor = Ink.surface,
        )
        Text(
            stringResource(R.string.chk_progress, answered, total),
            fontSize = 13.sp,
            color = Ink.muted,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))

        // -------------------------------------------------------- البنود
        items.forEach { item ->
            val entry = entries[item.id]
            Card(Modifier.padding(bottom = 8.dp)) {
                Text(item.text, fontSize = 15.sp, color = Ink.text)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChecklistStatus.entries.forEach { st ->
                        ChoiceChip(
                            stringResource(st.labelRes()),
                            entry?.status == st,
                            statusColor(st),
                            Modifier.weight(1f),
                            compact = true,
                        ) {
                            val old = entries[item.id]
                            entries = if (st == ChecklistStatus.NA && old?.status == st) {
                                entries - item.id
                            } else {
                                entries + (item.id to ChecklistEntry(item.id, st, old?.note.orEmpty()))
                            }
                        }
                    }
                }
                // الملاحظة تظهر للبنود غير السليمة فقط (سبب المشكلة)
                if (entry?.status == ChecklistStatus.NOT_OK) {
                    Spacer(Modifier.height(6.dp))
                    FormField(
                        entry.note,
                        { text ->
                            entries = entries + (item.id to ChecklistEntry(item.id, ChecklistStatus.NOT_OK, text))
                        },
                        stringResource(R.string.chk_note_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Button(
            onClick = {
                vm.saveChecklist(vin, template, entries.values.toList())
                saved = true
            },
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.chk_save), fontSize = 15.sp) }

        if (saved) {
            Text(
                stringResource(R.string.chk_saved),
                fontSize = 13.sp,
                color = Ink.ok,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { editing = true },
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.chk_edit_items), fontSize = 14.sp, color = Ink.text) }
        Spacer(Modifier.height(28.dp))
    }
}

/** نص الحالة (سليم/غير سليم/لا ينطبق) في قائمة الفحص. */
private fun ChecklistStatus.labelRes(): Int = when (this) {
    ChecklistStatus.OK -> R.string.chk_status_ok
    ChecklistStatus.NOT_OK -> R.string.chk_status_not_ok
    ChecklistStatus.NA -> R.string.chk_status_na
}

/** لون حالة البند. */
private fun statusColor(st: ChecklistStatus) = when (st) {
    ChecklistStatus.OK -> Ink.ok
    ChecklistStatus.NOT_OK -> Ink.bad
    ChecklistStatus.NA -> Ink.muted
}

/**
 * تعديل بنود القالب: إضافة وحذف وإعادة ترتيب، مع نص لكل بند.
 */
@Composable
private fun ChecklistTemplateEditor(vm: ObdViewModel, template: ChecklistTemplate, onBack: () -> Unit) {
    val templates by vm.checklistTemplates.collectAsStateWithLifecycle()
    var list by remember(template) { mutableStateOf(templates[template] ?: emptyList()) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.chk_edit_title), onBack)
        Text(
            stringResource(R.string.chk_edit_hint),
            fontSize = 13.sp,
            color = Ink.muted,
            modifier = Modifier.padding(bottom = 10.dp),
        )

        list.forEachIndexed { index, item ->
            Card(Modifier.padding(bottom = 8.dp)) {
                FormField(
                    item.text,
                    { text ->
                        list = list.mapIndexed { i, it -> if (i == index) it.copy(text = text) else it }
                    },
                    stringResource(R.string.chk_item_label),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        if (index > 0) {
                            list = list.toMutableList().apply {
                                val t = this[index]
                                this[index] = this[index - 1]
                                this[index - 1] = t
                            }
                        }
                    }) { Text(stringResource(R.string.chk_move_up), fontSize = 13.sp, color = Ink.accent) }
                    TextButton(onClick = {
                        if (index < list.size - 1) {
                            list = list.toMutableList().apply {
                                val t = this[index]
                                this[index] = this[index + 1]
                                this[index + 1] = t
                            }
                        }
                    }) { Text(stringResource(R.string.chk_move_down), fontSize = 13.sp, color = Ink.accent) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { list = list.filterIndexed { i, _ -> i != index } }) {
                        Text(stringResource(R.string.chk_delete_item), fontSize = 13.sp, color = Ink.bad)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = {
                val id = "item_" + UUID.randomUUID().toString().take(8)
                list = list + ChecklistItem(id, "", list.size)
            },
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.chk_add_item), fontSize = 14.sp, color = Ink.text) }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val clean = list.filter { it.text.isNotBlank() }
                vm.saveChecklistTemplate(template, clean)
                onBack()
            },
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.chk_save_template), fontSize = 15.sp) }

        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            vm.resetChecklistTemplate(template)
            onBack()
        }) { Text(stringResource(R.string.chk_reset_template), fontSize = 14.sp, color = Ink.bad) }
        Spacer(Modifier.height(28.dp))
    }
}
