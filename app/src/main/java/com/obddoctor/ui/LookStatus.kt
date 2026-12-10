package com.obddoctor.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obddoctor.Fault
import com.obddoctor.PidState
import com.obddoctor.R
import com.obddoctor.obd.AppLook
import com.obddoctor.obd.CarInfo
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Pid
import com.obddoctor.obd.RpmGaugeMath
import com.obddoctor.obd.RpmZone
import com.obddoctor.obd.Thresholds
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.obd.levelOf
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ============================================================ مكوّنات مشتركة

/** شبكة القراءات الأربع (2×2) تحت العداد: تتبع [AppLook.keyPids]، وتخفي ما لا تدعمه السيارة. */
@Composable
internal fun KeyTiles(
    look: AppLook,
    live: Map<Pid, Float>,
    avail: Map<Pid, PidState>,
    prefs: UnitPrefs,
    thresholds: Thresholds,
) {
    look.keyPids
        .filter { avail[it] != PidState.UNSUPPORTED }
        .chunked(2)
        .forEach { row ->
            Row(
                Modifier.padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { pid ->
                    val raw = live[pid]
                    val v = displayValue(pid, raw, prefs)
                    val range = DashLayout.liveRange(pid, raw, prefs)
                    ParamTile(
                        value = v,
                        label = stringResource(pid.labelRes),
                        unit = displayUnit(pid, prefs),
                        digits = pid.digits,
                        fraction = if (v != null && range != null) (v - range.first) / (range.second - range.first) else null,
                        level = levelOf(pid, raw, thresholds),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
}

private fun DrawScope.lkPoint(c: Offset, radius: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + cos(a).toFloat() * radius, c.y + sin(a).toFloat() * radius)
}

private fun DrawScope.lkCentered(measurer: TextMeasurer, text: String, center: Offset, style: TextStyle) {
    val layout = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
}

private fun DrawScope.lkMono(sizePx: Float, color: Color, weight: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = Mono, fontSize = sizePx.toSp(), fontWeight = weight, color = color)

private fun DrawScope.lkPlain(sizePx: Float, color: Color) = TextStyle(fontSize = sizePx.toSp(), color = color)

@Composable
private fun zoneText(rpm: Float?): String = stringResource(
    when (RpmGaugeMath.zone(rpm)) {
        RpmZone.NORMAL -> R.string.rpm_zone_normal
        RpmZone.HIGH -> R.string.rpm_zone_high
        RpmZone.REDLINE -> R.string.rpm_zone_red
    },
)

// ============================================================ كوكبيت

@Composable
private fun InfoChip(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = Ink.textDim,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Ink.line, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** بطاقة السيارة بشكل كوكبيت: الاسم، التفاصيل، وشارات البروتوكول وعدد الحساسات. */
@Composable
internal fun CockpitCarCard(car: CarInfo?, protocol: String?, supportedCount: Int?) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .glass(RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Text(
            car?.title ?: stringResource(R.string.car_unknown),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Ink.text,
        )
        val details = listOfNotNull(car?.engine, car?.fuel, car?.country).joinToString(" • ")
        if (details.isNotEmpty()) {
            Text(details, fontSize = 13.sp, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
        }
        car?.vin?.takeIf { it.isNotBlank() }?.let {
            Text(it, fontSize = 12.sp, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
        }
        if (protocol != null || supportedCount != null) {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                protocol?.let { InfoChip(it) }
                supportedCount?.let { InfoChip(stringResource(R.string.look_chip_sensors, it)) }
            }
        }
    }
}

@Composable
private fun CockpitStat(value: String, label: String, modifier: Modifier) {
    Column(modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontFamily = Mono, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink.text)
        Text(label, fontSize = 12.sp, color = Ink.muted, maxLines = 1)
    }
}

@Composable
private fun CockpitDivider() {
    Box(Modifier.padding(vertical = 6.dp).width(1.dp).heightIn(min = 36.dp).background(Ink.line))
}

private fun valueText(v: Float?): String = if (v == null || v.isNaN()) "--" else Math.round(v).toString()

/** عداد الدورات بشكل كوكبيت: قوس من الشرطات (أزرق للمضاء، أحمر للمنطقة الحمراء) والرقم الكبير في الوسط. */
@Composable
internal fun CockpitHero(
    rpm: Float?,
    throttle: Float?,
    speed: Float?,
    speedUnit: String,
    modifier: Modifier = Modifier,
) {
    val frac by animateFloatAsState(RpmGaugeMath.fraction(rpm), tween(250), label = "cockpitRpm")
    val measurer = rememberTextMeasurer()
    val number = RpmGaugeMath.label(rpm)
    val unit = stringResource(R.string.rpm_unit)
    val cd = stringResource(R.string.look_rpm_cd, number)
    Column(
        modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .semantics { contentDescription = cd },
        ) {
            val r = min(size.width * 0.46f, size.height * 0.6f)
            val c = Offset(size.width / 2f, r * 1.08f)
            val total = 64
            val lit = (frac * total + 0.5f).toInt().coerceIn(0, total)
            val redFrom = (total * RpmGaugeMath.REDLINE_FRAC).toInt()
            val len = r * 0.13f
            for (i in 0 until total) {
                val deg = RpmGaugeMath.START_DEG + RpmGaugeMath.SWEEP_DEG * (i + 0.5f) / total
                val color = when {
                    i < lit && i >= redFrom -> Ink.bad
                    i < lit -> Ink.accent
                    i >= redFrom -> Ink.bad.copy(alpha = 0.35f)
                    else -> Ink.surfaceHigh
                }
                drawLine(color, lkPoint(c, r - len, deg), lkPoint(c, r, deg), strokeWidth = r * 0.03f, cap = StrokeCap.Round)
            }
            for (n in 1..7) {
                lkCentered(measurer, n.toString(), lkPoint(c, r * 0.68f, RpmGaugeMath.angleAt(n / 8f)), lkPlain(r * 0.1f, Ink.muted))
            }
            lkCentered(measurer, number, Offset(c.x, c.y + r * 0.02f), lkMono(r * 0.44f, Ink.text))
            lkCentered(measurer, unit, Offset(c.x, c.y + r * 0.36f), lkPlain(r * 0.11f, Ink.muted))
        }
        // الترتيب من اليمين لليسار: السرعة ثم حالة الدورات ثم الخانق
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            CockpitStat(valueText(speed), speedUnit, Modifier.weight(1f))
            CockpitDivider()
            CockpitStat(zoneText(rpm), stringResource(R.string.look_stat_zone), Modifier.weight(1f))
            CockpitDivider()
            CockpitStat(valueText(throttle), stringResource(R.string.look_stat_throttle), Modifier.weight(1f))
        }
    }
}

// ============================================================ غروب

/** رأس شاشة الحالة بشكل غروب: اسم السيارة كبيراً وتحته المحرك والسنة والوقود. */
@Composable
internal fun SunsetCarHeader(car: CarInfo?) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Text(
            car?.title ?: stringResource(R.string.car_unknown),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = Ink.text,
        )
        val details = listOfNotNull(car?.engine, car?.year?.toString(), car?.fuel).joinToString(" · ")
        if (details.isNotEmpty()) {
            Text(details, fontSize = 14.sp, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** عداد الدورات بشكل غروب: الرقم كبيراً ومؤشر أفقي مقسّم من 0 إلى 8، والمنطقة الحمراء في آخره. */
@Composable
internal fun SunsetHero(rpm: Float?, modifier: Modifier = Modifier) {
    val frac by animateFloatAsState(RpmGaugeMath.fraction(rpm), tween(250), label = "sunsetRpm")
    val measurer = rememberTextMeasurer()
    val number = RpmGaugeMath.label(rpm)
    val cd = stringResource(R.string.look_rpm_cd, number)
    Column(
        modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .semantics { contentDescription = cd },
    ) {
        Text(stringResource(R.string.pid_rpm), fontSize = 13.sp, color = Ink.muted)
        // الأرقام تُكتب من اليسار لليمين حتى في الواجهة العربية: الرقم ثم RPM
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                Text(number, fontFamily = Mono, fontSize = 60.sp, fontWeight = FontWeight.Bold, color = Ink.text)
                Spacer(Modifier.width(8.dp))
                Text("RPM", fontSize = 15.sp, color = Ink.muted, modifier = Modifier.padding(bottom = 12.dp))
            }
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(46.dp)) {
            val total = 40
            val gap = 3.dp.toPx()
            val segW = (size.width - gap * (total - 1)) / total
            val barH = 22.dp.toPx()
            val lit = (frac * total + 0.5f).toInt().coerceIn(0, total)
            val redFrom = (total * RpmGaugeMath.REDLINE_FRAC).toInt()
            for (i in 0 until total) {
                val color = when {
                    i < lit && i >= redFrom -> Ink.bad
                    i < lit -> Ink.accent
                    i >= redFrom -> Ink.bad.copy(alpha = 0.4f)
                    else -> Color.White.copy(alpha = 0.16f)
                }
                drawRoundRect(
                    color,
                    topLeft = Offset(i * (segW + gap), 0f),
                    size = Size(segW, barH),
                    cornerRadius = CornerRadius(segW * 0.3f, segW * 0.3f),
                )
            }
            val labelStyle = TextStyle(fontSize = 12.dp.toPx().toSp(), color = Ink.muted)
            for (k in 0..4) {
                val layout = measurer.measure((k * 2).toString(), labelStyle)
                val half = layout.size.width / 2f
                val x = (size.width * k / 4f).coerceIn(half, size.width - half)
                drawText(layout, topLeft = Offset(x - half, barH + 6.dp.toPx()))
            }
        }
    }
}

/** شريط الكود في أسفل شاشة غروب: أول كود محفوظ من آخر فحص مع وصفه. */
@Composable
internal fun SunsetDtcBanner(fault: Fault, modifier: Modifier = Modifier) {
    val dbLoaded by DtcDb.loaded.collectAsState()
    val title = remember(fault.code, dbLoaded) { DtcDb.find(fault.code)?.title.orEmpty() }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Ink.bad.copy(alpha = 0.22f))
            .border(1.dp, Ink.bad.copy(alpha = 0.55f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    if (fault.pending) R.string.look_dtc_pending else R.string.look_dtc_stored,
                    fault.code,
                ),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Ink.text,
            )
            if (title.isNotBlank()) {
                Text(title, fontSize = 13.sp, color = Ink.textDim, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Ink.warn),
            contentAlignment = Alignment.Center,
        ) {
            Text("!", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink.bg)
        }
    }
}
