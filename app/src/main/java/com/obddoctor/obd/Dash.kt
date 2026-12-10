package com.obddoctor.obd

/** شكل عرض العنصر في شاشة الحالة: عداد قوسي كبير أو بطاقة صغيرة. */
enum class WidgetKind { GAUGE, TILE }

/** مستوى القراءة للتلوين: طبيعي / تحذير / خطر. */
enum class Level { OK, WARN, BAD }

/** أدنى جهد يُعدّ معه النظام 24 فولت لا 12 (فوقه لا يصح أن يكون نظام 12V). */
const val SYSTEM_24V_MIN = 19f

/**
 * يحكم على قراءة واحدة بالحدود التي يختارها المستخدم (الحدود الافتراضية حين لم يغيّرها).
 * القيمة المفقودة تُعد طبيعية.
 *
 * الحكم يجري على القيمة الخام (بوحدتها الأصلية)، فتغيير وحدة العرض لا يغيّر
 * معنى التحذير إطلاقاً.
 */
fun levelOf(pid: Pid, v: Float?, t: Thresholds = Thresholds()): Level {
    if (v == null) return Level.OK
    return when (pid) {
        Pid.RPM -> if (v > t.rpmBad) Level.BAD else if (v > t.rpmWarn) Level.WARN else Level.OK
        Pid.COOLANT -> if (v > t.coolantBad) Level.BAD else if (v > t.coolantWarn) Level.WARN else Level.OK
        Pid.OIL_TEMP -> if (v > t.oilTempBad) Level.BAD else if (v > t.oilTempWarn) Level.WARN else Level.OK
        Pid.INTAKE_TEMP -> if (v > t.intakeTempBad) Level.BAD else if (v > t.intakeTempWarn) Level.WARN else Level.OK
        Pid.LOAD -> if (v > 95f) Level.WARN else Level.OK
        Pid.VOLTS -> {
            // الحدود مضبوطة لنظام 12 فولت. فوق 19V لا يكون النظام 12V أصلاً (الشاحن المعطوب لا يتجاوز ذلك)،
            // فهو نظام 24V (شاحنات وباصات): نقيس بنصف القيمة حتى لا تظهر البطارية السليمة 27V «خطراً».
            val x = if (v > SYSTEM_24V_MIN) v / 2f else v
            if (x < t.voltsLowBad || x > t.voltsHighBad) Level.BAD
            else if (x < t.voltsLowWarn || x > t.voltsHighWarn) Level.WARN
            else Level.OK
        }
        Pid.SHORT_TRIM, Pid.LONG_TRIM -> {
            val a = kotlin.math.abs(v)
            if (a > t.trimBad) Level.BAD else if (a > t.trimWarn) Level.WARN else Level.OK
        }
        else -> Level.OK
    }
}

data class DashItem(val pid: Pid, val kind: WidgetKind)

/** ترتيب عناصر شاشة الحالة وحفظه كنص بسيط، مثل: RPM:G,SPEED:G,COOLANT:T */
object DashLayout {
    val DEFAULT: List<DashItem> = buildList {
        add(DashItem(Pid.RPM, WidgetKind.GAUGE))
        add(DashItem(Pid.SPEED, WidgetKind.GAUGE))
        listOf(
            Pid.COOLANT, Pid.LOAD, Pid.INTAKE_TEMP, Pid.VOLTS,
            Pid.MAF, Pid.THROTTLE, Pid.FUEL_LEVEL, Pid.MAP,
            Pid.SHORT_TRIM, Pid.LONG_TRIM, Pid.AMBIENT, Pid.OIL_TEMP,
            Pid.TIMING, Pid.FUEL_PRESSURE, Pid.ECONOMY, Pid.FUEL_PER_100KM, Pid.RUNTIME,
        ).forEach { add(DashItem(it, WidgetKind.TILE)) }
    }

    fun encode(items: List<DashItem>): String =
        items.joinToString(",") { it.pid.name + ":" + if (it.kind == WidgetKind.GAUGE) "G" else "T" }

    /**
     * يرجع null إذا النص تالف (لا عنصر صالح فيه)، فيُستخدم الترتيب الافتراضي.
     * النص الفارغ تماماً يعني أن المستخدم حذف كل العناصر عمداً، فيُحفظ كقائمة فارغة.
     * العناصر المكررة أو المجهولة تُتجاهل.
     */
    fun decode(s: String?): List<DashItem>? {
        if (s == null) return null
        if (s.isBlank()) return emptyList()
        val seen = HashSet<Pid>()
        val out = ArrayList<DashItem>()
        for (part in s.split(',')) {
            val kv = part.split(':')
            if (kv.size != 2) continue
            val pid = Pid.entries.firstOrNull { it.name == kv[0] } ?: continue
            if (!seen.add(pid)) continue
            val kind = if (kv[1] == "G" && gaugeRange(pid) != null) WidgetKind.GAUGE else WidgetKind.TILE
            out.add(DashItem(pid, kind))
        }
        return out.ifEmpty { null }
    }

    /**
     * درجات المدى التلقائي لعدّاد ضغط قضيب الوقود بالكيلو باسكال:
     * 50 و250 و500 و1000 و2500 بار. وما فوقها يُترك لحدّ المواصفة.
     *
     * تُختار الدرجة التي يتجاوز تسعين بالمئة منها القراءة، فلا يبلغ القوس حدّه أبداً
     * ويبقى داخله ممتلئاً حتى في القراءات الصغيرة.
     */
    private val RAIL_PRESSURE_STEPS = floatArrayOf(5_000f, 25_000f, 50_000f, 100_000f, 250_000f)

    /** نسبة القراءة من الدرجة التي تُعتمد كحدّ أعلى للعداد: القوس لا يبلغ حدّه أبداً. */
    private const val RAIL_PRESSURE_HEADROOM = 0.9f

    /**
     * مدى العداد القوسي لكل حساس، بوحدة العرض. null = لا يصلح كعداد
     * (قيمته تراكمية مثل زمن التشغيل، أو محسوبة لا خطية).
     *
     * لمدى ضغط قضيب الوقود (PID 23) هذا حدّ ثابت للتحقق من صلاحية الحساس كعداد فقط،
     * أمّا الحدّ المعروض فعلاً فيُحسب من القراءة في [liveRange].
     */
    fun gaugeRange(pid: Pid, prefs: UnitPrefs = UnitPrefs()): Pair<Float, Float>? {
        val metric = when (pid) {
            Pid.RPM -> 0f to 8000f
            Pid.SPEED -> 0f to 250f
            Pid.COOLANT -> 0f to 130f
            Pid.LOAD, Pid.THROTTLE, Pid.CMD_THROTTLE, Pid.FUEL_LEVEL -> 0f to 100f
            Pid.INTAKE_TEMP -> 0f to 100f
            Pid.AMBIENT -> -10f to 60f
            Pid.MAF -> 0f to 300f
            Pid.MAP -> 0f to 255f
            Pid.TIMING -> -20f to 50f
            Pid.VOLTS -> 8f to 16f
            Pid.SHORT_TRIM, Pid.LONG_TRIM -> -25f to 25f
            Pid.FUEL_PRESSURE -> 0f to 800f
            Pid.OIL_TEMP -> 0f to 150f
            Pid.RAIL_PRESSURE -> 0f to RAIL_PRESSURE_STEPS.last()
            Pid.RAIL_PRESSURE_VAC -> 0f to 5_200f
            Pid.ETHANOL -> 0f to 100f
            else -> null
        } ?: return null
        return Units.convert(metric.first, pid.dimension, prefs) to
            Units.convert(metric.second, pid.dimension, prefs)
    }

    /**
     * المدى المعروض فعلاً للعداد. يتبع القراءة في النطاقات التلقائية
     * (ضغط قضيب الوقود PID 23): تُختار الدرجة الأولى التي يتجاوز 90% منها
     * القراءة، فيبقى العدّاد داخل مداه ولا يتشبّع عند 100% مهما بلغت القراءة.
     *
     * [current] قيمة الحساس بوحدتها الأصلية (kPa) كما وردت من الوحدة.
     * ولأن التحويل خطّي، يبقى نسبة التعبئة واحدة في النظامين المتري والإمبراطوري.
     */
    fun liveRange(pid: Pid, current: Float?, prefs: UnitPrefs = UnitPrefs()): Pair<Float, Float>? {
        val base = gaugeRange(pid, prefs) ?: return null
        if (pid == Pid.VOLTS && current != null && current > SYSTEM_24V_MIN) return 16f to 32f
        if (pid != Pid.RAIL_PRESSURE || current == null || !current.isFinite()) return base
        val max = RAIL_PRESSURE_STEPS.firstOrNull { current <= it * RAIL_PRESSURE_HEADROOM }
            ?: Pid.RAIL_PRESSURE.max
        return base.first to Units.convert(max, pid.dimension, prefs)
    }
}
