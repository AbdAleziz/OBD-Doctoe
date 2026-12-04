package com.obddoctor.obd

/** شكل عرض العنصر في شاشة الحالة: عداد قوسي كبير أو بطاقة صغيرة. */
enum class WidgetKind { GAUGE, TILE }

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
            Pid.TIMING, Pid.FUEL_PRESSURE, Pid.ECONOMY, Pid.RUNTIME,
        ).forEach { add(DashItem(it, WidgetKind.TILE)) }
    }

    fun encode(items: List<DashItem>): String =
        items.joinToString(",") { it.pid.name + ":" + if (it.kind == WidgetKind.GAUGE) "G" else "T" }

    /** يرجع null إذا النص تالف، فيُستخدم الترتيب الافتراضي. العناصر المكررة أو المجهولة تُتجاهل. */
    fun decode(s: String?): List<DashItem>? {
        if (s == null) return null
        val seen = HashSet<Pid>()
        val out = ArrayList<DashItem>()
        for (part in s.split(',')) {
            val kv = part.split(':')
            if (kv.size != 2) continue
            val pid = Pid.entries.firstOrNull { it.name == kv[0] } ?: continue
            if (!seen.add(pid)) continue
            val kind = if (kv[1] == "G" && gaugeRange(pid, false) != null) WidgetKind.GAUGE else WidgetKind.TILE
            out.add(DashItem(pid, kind))
        }
        return out
    }

    /** مدى العداد القوسي لكل حساس. null = لا يصلح كعداد (قيمته تراكمية مثل زمن التشغيل). */
    fun gaugeRange(pid: Pid, mph: Boolean): Pair<Float, Float>? = when (pid) {
        Pid.RPM -> 0f to 8000f
        Pid.SPEED -> 0f to (if (mph) 155f else 250f)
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
        else -> null
    }
}
