package com.obddoctor.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun Gauge(
    value: Float,
    min: Float,
    max: Float,
    label: String,
    unit: String,
    modifier: Modifier = Modifier,
    numberSize: TextUnit = 40.sp,
) {
    val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val shown by animateFloatAsState(frac, tween(250), label = "gauge")
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val side = size.minDimension
            val stroke = side * 0.055f
            val inset = stroke / 2 + side * 0.02f
            val topLeft = Offset(inset, inset)
            val arc = Size(side - inset * 2, side - inset * 2)
            val start = 150f
            val sweep = 240f
            drawArc(Ink.track, start, sweep, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Butt))
            drawArc(Ink.amber, start, sweep * shown, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Butt))
            val c = Offset(side / 2, side / 2)
            val outer = arc.width / 2 - stroke * 1.3f
            for (i in 0..10) {
                val a = Math.toRadians((start + sweep * i / 10).toDouble())
                val len = side * if (i % 5 == 0) 0.05f else 0.03f
                val p1 = Offset(c.x + cos(a).toFloat() * outer, c.y + sin(a).toFloat() * outer)
                val p2 = Offset(c.x + cos(a).toFloat() * (outer - len), c.y + sin(a).toFloat() * (outer - len))
                drawLine(Ink.muted, p1, p2, strokeWidth = 2f)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.roundToInt().toString(), fontFamily = Mono, fontSize = numberSize, fontWeight = FontWeight.Medium, color = Ink.text)
            Text(unit, fontFamily = Mono, fontSize = 13.sp, color = Ink.muted)
            Text(label, fontSize = 13.sp, color = Ink.muted)
        }
    }
}
