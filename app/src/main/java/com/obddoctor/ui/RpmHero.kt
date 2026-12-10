package com.obddoctor.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.R
import com.obddoctor.obd.RpmGaugeMath
import com.obddoctor.obd.RpmGaugeStyle
import com.obddoctor.obd.RpmZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val NewTeal = Color(0xFF2FD1A5)
private val ClassicNeedle = Color(0xFFFF6B4A)

/**
 * بطاقة عداد الدورات الكبيرة أعلى شاشة الحالة.
 * التبديل بين التصاميم الثلاثة: لمسة على العداد (يدور على الأنماط)، أو اختيار مباشر من الأزرار تحته.
 */
@Composable
fun RpmHero(
    rpm: Float?,
    throttle: Float?,
    load: Float?,
    speed: Float?,
    speedUnit: String,
    style: RpmGaugeStyle,
    onStyleChange: (RpmGaugeStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    val cd = stringResource(R.string.rpm_hero_cd, RpmGaugeMath.label(rpm))
    Column(
        modifier
            .fillMaxWidth()
            .glass(shape)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        RpmDial(
            style = style,
            rpm = rpm,
            unitLabel = stringResource(R.string.rpm_unit),
            scaleLabel = stringResource(R.string.rpm_scale_classic),
            zoneLabel = stringResource(
                when (RpmGaugeMath.zone(rpm)) {
                    RpmZone.NORMAL -> R.string.rpm_zone_normal
                    RpmZone.HIGH -> R.string.rpm_zone_high
                    RpmZone.REDLINE -> R.string.rpm_zone_red
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.6f)
                .semantics { contentDescription = cd }
                .clickable { onStyleChange(style.next()) },
        )

        val tiles = style == RpmGaugeStyle.NEW
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tiles) 8.dp else 0.dp),
        ) {
            // الترتيب هنا بالاتجاه من اليمين لليسار: السرعة ثم الحمل ثم الخانق
            StatCell(valueText(speed), speedUnit, tiles, Modifier.weight(1f))
            if (!tiles) StatDivider()
            StatCell(valueText(load), stringResource(R.string.rpm_stat_load), tiles, Modifier.weight(1f))
            if (!tiles) StatDivider()
            StatCell(valueText(throttle), stringResource(R.string.rpm_stat_throttle), tiles, Modifier.weight(1f))
        }

        StyleChips(style, onStyleChange)
    }
}

private fun valueText(v: Float?): String =
    if (v == null || v.isNaN()) "--" else Math.round(v).toString()

@Composable
private fun StatCell(value: String, label: String, tile: Boolean, modifier: Modifier) {
    val base = if (tile) {
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.surface)
            .padding(vertical = 10.dp, horizontal = 4.dp)
    } else {
        modifier.padding(vertical = 4.dp)
    }
    Column(base, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontFamily = Mono,
            fontSize = if (tile) 20.sp else 22.sp,
            fontWeight = FontWeight.Medium,
            color = Ink.text,
        )
        Text(label, fontSize = 12.sp, color = Ink.muted, maxLines = 1)
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .padding(vertical = 6.dp)
            .width(1.dp)
            .heightIn(min = 36.dp)
            .background(Ink.line),
    )
}

@Composable
private fun StyleChips(selected: RpmGaugeStyle, onSelect: (RpmGaugeStyle) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RpmGaugeStyle.entries.forEach { s ->
            val on = s == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) Ink.accent else Ink.surfaceHigh)
                    .clickable { onSelect(s) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(
                        when (s) {
                            RpmGaugeStyle.CLASSIC -> R.string.rpm_style_classic
                            RpmGaugeStyle.DEFAULT -> R.string.rpm_style_default
                            RpmGaugeStyle.NEW -> R.string.rpm_style_new
                        },
                    ),
                    fontSize = 14.sp,
                    color = if (on) Ink.bg else Ink.textDim,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ الرسم

@Composable
private fun RpmDial(
    style: RpmGaugeStyle,
    rpm: Float?,
    unitLabel: String,
    scaleLabel: String,
    zoneLabel: String,
    modifier: Modifier,
) {
    val frac by animateFloatAsState(RpmGaugeMath.fraction(rpm), tween(250), label = "rpmHero")
    val measurer = rememberTextMeasurer()
    val zone = RpmGaugeMath.zone(rpm)
    val number = RpmGaugeMath.label(rpm)
    Canvas(modifier) {
        when (style) {
            RpmGaugeStyle.CLASSIC -> drawClassic(measurer, frac, number, scaleLabel)
            RpmGaugeStyle.DEFAULT -> drawSegmented(measurer, frac, number, unitLabel)
            RpmGaugeStyle.NEW -> drawRing(measurer, frac, zone, number, unitLabel, zoneLabel)
        }
    }
}

private fun DrawScope.point(c: Offset, radius: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + cos(a).toFloat() * radius, c.y + sin(a).toFloat() * radius)
}

private fun DrawScope.centeredText(
    measurer: TextMeasurer,
    text: String,
    center: Offset,
    style: TextStyle,
) {
    val layout = measurer.measure(text, style)
    drawText(
        layout,
        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
    )
}

private fun DrawScope.monoStyle(sizePx: Float, color: Color, weight: FontWeight = FontWeight.Medium) =
    TextStyle(fontFamily = Mono, fontSize = sizePx.toSp(), fontWeight = weight, color = color)

private fun DrawScope.plainStyle(sizePx: Float, color: Color) =
    TextStyle(fontSize = sizePx.toSp(), color = color)

/** التصميم الافتراضي: قطع قصيرة مرتبة على قوس، الأزرق للمضاء والأحمر للمنطقة الحمراء. */
private fun DrawScope.drawSegmented(
    measurer: TextMeasurer,
    frac: Float,
    number: String,
    unitLabel: String,
) {
    val r = min(size.width * 0.36f, size.height * 0.62f)
    val c = Offset(size.width / 2f, r * 1.12f)
    val total = 48
    val lit = (frac * total + 0.5f).toInt().coerceIn(0, total)
    val redFrom = (total * RpmGaugeMath.REDLINE_FRAC).toInt()
    val inner = r * 0.86f
    for (i in 0 until total) {
        val deg = RpmGaugeMath.START_DEG + RpmGaugeMath.SWEEP_DEG * (i + 0.5f) / total
        val color = when {
            i < lit && i >= redFrom -> Ink.bad
            i < lit -> Ink.accent
            i >= redFrom -> Ink.bad.copy(alpha = 0.45f)
            else -> Ink.surfaceHigh
        }
        drawLine(color, point(c, inner, deg), point(c, r, deg), strokeWidth = r * 0.036f, cap = StrokeCap.Round)
    }
    for (n in 1..7) {
        val deg = RpmGaugeMath.angleAt(n / 8f)
        centeredText(measurer, n.toString(), point(c, r * 0.72f, deg), plainStyle(r * 0.13f, Ink.muted))
    }
    centeredText(measurer, number, Offset(c.x, c.y + r * 0.1f), monoStyle(r * 0.42f, Ink.text))
    centeredText(measurer, unitLabel, Offset(c.x, c.y + r * 0.42f), plainStyle(r * 0.13f, Ink.muted))
}

/** التصميم الكلاسيكي: ميناء دائري بإبرة، أرقام من 0 إلى 8 ومنطقة حمراء. */
private fun DrawScope.drawClassic(
    measurer: TextMeasurer,
    frac: Float,
    number: String,
    scaleLabel: String,
) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = min(size.width, size.height) / 2f * 0.86f
    drawCircle(Ink.track, radius = r, center = c)
    drawCircle(Ink.navPill, radius = r, center = c, style = Stroke(r * 0.03f))

    val arcR = r * 0.88f
    val redStart = RpmGaugeMath.angleAt(RpmGaugeMath.REDLINE_FRAC)
    drawArc(
        Ink.bad, redStart, RpmGaugeMath.START_DEG + RpmGaugeMath.SWEEP_DEG - redStart, false,
        Offset(c.x - arcR, c.y - arcR), Size(arcR * 2f, arcR * 2f), style = Stroke(r * 0.055f),
    )
    for (i in 0..40) {
        val deg = RpmGaugeMath.angleAt(i / 40f)
        val major = i % 5 == 0
        val color = if (i / 40f >= RpmGaugeMath.REDLINE_FRAC) Ink.bad else Ink.text
        drawLine(
            color,
            point(c, r * (if (major) 0.78f else 0.84f), deg),
            point(c, r * 0.9f, deg),
            strokeWidth = r * (if (major) 0.022f else 0.01f),
        )
    }
    for (n in 0..8) {
        centeredText(measurer, n.toString(), point(c, r * 0.63f, RpmGaugeMath.angleAt(n / 8f)), plainStyle(r * 0.13f, Ink.text))
    }
    val deg = RpmGaugeMath.angleAt(frac)
    drawLine(ClassicNeedle, point(c, -r * 0.16f, deg), point(c, r * 0.74f, deg), strokeWidth = r * 0.034f, cap = StrokeCap.Round)
    drawCircle(Ink.surfaceHigh, radius = r * 0.08f, center = c)
    drawCircle(ClassicNeedle, radius = r * 0.08f, center = c, style = Stroke(r * 0.02f))
    centeredText(measurer, number, Offset(c.x, c.y + r * 0.46f), monoStyle(r * 0.2f, Ink.text))
    centeredText(measurer, scaleLabel, Offset(c.x, c.y + r * 0.68f), plainStyle(r * 0.1f, Ink.muted))
}

/** التصميم الجديد: حلقة تقدّم سميكة يتغير لونها حسب المنطقة، وحالة مكتوبة تحت الرقم. */
private fun DrawScope.drawRing(
    measurer: TextMeasurer,
    frac: Float,
    zone: RpmZone,
    number: String,
    unitLabel: String,
    zoneLabel: String,
) {
    val r = min(size.width * 0.34f, size.height * 0.58f)
    val c = Offset(size.width / 2f, r * 1.18f)
    val stroke = r * 0.16f
    val topLeft = Offset(c.x - r, c.y - r)
    val arcSize = Size(r * 2f, r * 2f)
    val start = RpmGaugeMath.START_DEG
    val sweep = RpmGaugeMath.SWEEP_DEG
    val redStart = RpmGaugeMath.angleAt(RpmGaugeMath.REDLINE_FRAC)

    drawArc(Ink.surfaceHigh, start, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    drawArc(
        Ink.bad.copy(alpha = 0.4f), redStart, start + sweep - redStart, false, topLeft, arcSize,
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
    val color = when (zone) {
        RpmZone.NORMAL -> NewTeal
        RpmZone.HIGH -> Ink.warn
        RpmZone.REDLINE -> Ink.bad
    }
    if (frac > 0.002f) {
        drawArc(color, start, sweep * frac, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawCircle(Ink.bg, radius = stroke * 0.3f, center = point(c, r, RpmGaugeMath.angleAt(frac)))
    }
    for (i in 0..80) {
        val major = i % 10 == 0
        val deg = RpmGaugeMath.angleAt(i / 80f)
        drawLine(
            if (major) Ink.muted else Ink.navPill,
            point(c, r + stroke * 0.8f, deg),
            point(c, r + stroke * (if (major) 1.35f else 1.05f), deg),
            strokeWidth = if (major) r * 0.02f else r * 0.01f,
        )
    }
    for (n in 0..8 step 2) {
        centeredText(measurer, n.toString(), point(c, r * 0.72f, RpmGaugeMath.angleAt(n / 8f)), plainStyle(r * 0.13f, Ink.muted))
    }
    centeredText(measurer, number, Offset(c.x, c.y + r * 0.08f), monoStyle(r * 0.5f, Ink.text))
    centeredText(measurer, unitLabel, Offset(c.x, c.y + r * 0.4f), plainStyle(r * 0.13f, Ink.muted))

    // شارة الحالة
    val pillStyle = plainStyle(r * 0.13f, color)
    val layout = measurer.measure(zoneLabel, pillStyle)
    val pw = layout.size.width + r * 0.36f
    val ph = layout.size.height + r * 0.1f
    val pc = Offset(c.x, c.y + r * 0.66f)
    drawRoundRect(
        color.copy(alpha = 0.18f),
        topLeft = Offset(pc.x - pw / 2f, pc.y - ph / 2f),
        size = Size(pw, ph),
        cornerRadius = CornerRadius(ph / 2f, ph / 2f),
    )
    centeredText(measurer, zoneLabel, pc, pillStyle)
}
