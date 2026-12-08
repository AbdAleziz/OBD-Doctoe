package com.obddoctor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import com.obddoctor.data.JobStatus

/** نص مرحلة الشغل بلغة الواجهة. */
fun JobStatus.labelRes(): Int = when (this) {
    JobStatus.NONE -> R.string.job_status_none
    JobStatus.RECEIVED -> R.string.job_status_received
    JobStatus.INSPECTING -> R.string.job_status_inspecting
    JobStatus.REPAIRED -> R.string.job_status_repaired
}

/** لون المرحلة: استلام (محايد) ← فحص (تنبيه) ← تم (أخضر). */
fun JobStatus.color(): Color = when (this) {
    JobStatus.NONE -> Ink.muted
    JobStatus.RECEIVED -> Ink.accent
    JobStatus.INSPECTING -> Ink.warn
    JobStatus.REPAIRED -> Ink.ok
}

/** خيار قابل للنقر بشكل شارة (لاختيار المرحلة أو تصفية القائمة). يُظلَّل عند الاختيار. */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) color.copy(alpha = 0.22f) else Ink.surfaceHigh.copy(alpha = 0.4f))
            .border(1.dp, if (selected) color else Ink.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 3.dp else 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = if (compact) 12.5.sp else 14.sp,
            color = if (selected) color else Ink.textDim,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
