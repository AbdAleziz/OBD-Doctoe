package com.obddoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import com.obddoctor.data.LogSample
import com.obddoctor.obd.Pid
import com.obddoctor.obd.UnitPrefs
import java.util.Locale

/** إحصاء بسيط لعيّنات حساس واحد: الأدنى والأعلى والمعدل. */
data class PidStats(val min: Float, val max: Float, val avg: Float, val count: Int)

fun statsOf(samples: List<LogSample>, pid: Pid): PidStats? {
    val vals = samples.mapNotNull { it.values[pid.name] }
    if (vals.isEmpty()) return null
    return PidStats(vals.min(), vals.max(), vals.average().toFloat(), vals.size)
}

/**
 * رسم زمني لحساس واحد: محور رأسي خاص به (لأن الوحدات مختلفة بين الحساسات).
 * الرسم بـ Canvas مباشرة بلا مكتبات خارجية، والزمن يمشي من اليسار إلى اليمين.
 */
@Composable
fun TimeSeriesChart(
    samples: List<LogSample>,
    pid: Pid,
    modifier: Modifier = Modifier,
    lineColor: Color = Ink.accent,
    prefs: UnitPrefs = UnitPrefs(),
) {
    val points = samples.mapNotNull { s -> s.values[pid.name]?.let { s.elapsedMs to it } }
    if (points.size < 2) {
        Box(
            modifier.fillMaxWidth().height(110.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.log_chart_empty),
                fontSize = 13.sp,
                color = Ink.muted,
            )
        }
        return
    }
    val tMin = points.first().first.toFloat()
    val tMax = points.last().first.toFloat().coerceAtLeast(tMin + 1f)
    val rawMin = points.minOf { it.second }
    val rawMax = points.maxOf { it.second }
    val pad = ((rawMax - rawMin) * 0.15f).coerceAtLeast(0.5f)
    val vMin = rawMin - pad
    val vMax = rawMax + pad
    val span = (vMax - vMin).coerceAtLeast(0.001f)

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(pid.labelRes), fontSize = 14.sp, color = Ink.text, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text(
                String.format(
                    Locale.US, "%.1f %s",
                    displayValue(pid, points.last().second, prefs) ?: points.last().second,
                    displayUnit(pid, prefs),
                ),
                fontFamily = Mono,
                fontSize = 14.sp,
                color = lineColor,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 4.dp)) {
            val w = size.width
            val h = size.height
            for (i in 0..3) {
                val y = h * i / 3f
                drawLine(Ink.line, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val path = Path()
            points.forEachIndexed { i, (t, v) ->
                val x = (t - tMin) / (tMax - tMin) * w
                val y = h - (v - vMin) / span * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, lineColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
            val last = points.last()
            val lx = (last.first - tMin) / (tMax - tMin) * w
            val ly = h - (last.second - vMin) / span * h
            drawCircle(lineColor, radius = 5f, center = Offset(lx, ly))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(
                String.format(Locale.US, "%.1f", rawMin),
                fontFamily = Mono,
                fontSize = 11.sp,
                color = Ink.muted,
            )
            Spacer(Modifier.weight(1f))
            Text(
                String.format(Locale.US, "%.1f", rawMax),
                fontFamily = Mono,
                fontSize = 11.sp,
                color = Ink.muted,
            )
        }
    }
}
