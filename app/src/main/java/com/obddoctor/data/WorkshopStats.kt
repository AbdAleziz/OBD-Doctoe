package com.obddoctor.data

import com.obddoctor.obd.DtcDb
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * شغل واحد (أمر عمل) في الورشة كما يُستنتج من سجل أحداث المراحل.
 *
 * [openedAt] لحظة فتح الشغل، و[closedAt] لحظة إغلاقه إن أُغلق (حدث «تم الإصلاح»)،
 * و[receivedAt] لحظة استلام السيارة إن كان حدث الاستلام هو الذي فتح الشغل.
 *
 * الشغل الذي فُتح بمرحلة غير الاستلام (مثلاً «قيد الفحص» مباشرة) بلا [receivedAt]
 * يُستثنى من حساب مدة الإصلاح، لأن مدته لا تُعرف.
 */
data class StatsJob(
    val vin: String,
    val openedAt: Long,
    val closedAt: Long?,
    val receivedAt: Long?,
) {
    /**
     * مدة الإصلاح بالميلي ثانية: من حدث الاستلام إلى حدث «تم الإصلاح».
     *
     * null إن نقص أحد الطرفين (شغل بلا استلام مسجَّل، أو شغل لم يُغلق بعد).
     */
    val repairMs: Long?
        get() {
            val start = receivedAt ?: return null
            val end = closedAt ?: return null
            return (end - start).coerceAtLeast(0L)
        }
}

/**
 * المدى الزمني لجدول الشهور.
 *
 * LAST_3_MONTHS و LAST_12_MONTHS يُحسبان من شهر «الآن»،
 * و ALL يغطّي كل شهر من أول شهر فيه بيانات حتى شهر «الآن».
 */
enum class StatsRange {
    /** آخر ثلاثة أشهر (شهر الآن وشهران قبله). */
    LAST_3_MONTHS,

    /** آخر اثنا عشر شهراً (شهر الآن واثنا عشر شهراً قبله). */
    LAST_12_MONTHS,

    /** كل الشهور منذ أول بيانات حتى شهر الآن. */
    ALL,
}

/**
 * أرقام شهر واحد في جدول الإحصائيات.
 *
 * الحقول nullable لأن «غياب القيمة» و«صفر» مختلفان:
 *  - الشهر قبل أول بيانات (الورشة لم تكن تُسجَّل بعد) = قيم كلها null، أي «لا بيانات».
 *  - الشهر بعد أول بيانات بلا شغل = أصفار حقيقية (الورشة كانت تسجّل ولم تستقبل شيئاً).
 *  - [avgRepairMs] و[medianRepairMs] null حين لا توجد شغلات أُصلحت في ذلك الشهر.
 */
data class MonthStats(
    /** مفتاح الشهر بصيغة yyyy-MM. */
    val month: String,
    /** عدد الشغلات المستلمة في هذا الشهر. */
    val received: Int?,
    /** عدد الشغلات المنجزة في هذا الشهر. */
    val completed: Int?,
    /** متوسط مدة الإصلاح بالميلي ثانية (نصف المدة). */
    val avgRepairMs: Long?,
    /** وسيط مدة الإصلاح بالميلي ثانية. */
    val medianRepairMs: Long?,
    /** عدد الشغلات التي حُسبت منها المدد (استُلمت وأُصلحت). */
    val n: Int?,
    /** عدد الشغلات المستبعدة (بلا استلام مسجَّل). */
    val excluded: Int?,
) {
    /** هل لهذا الشهر بيانات أصلاً؟ (قبل أول بيانات = لا بيانات، لا أصفار). */
    val hasData: Boolean get() = received != null
}

/** كود عطل مع تكراره في الورشة ووصفه من قاعدة الأكواد. */
data class CodeStat(
    /** الكود بحروفه الأصلية. */
    val code: String,
    /** عدد الأيام التي ظهر فيها الكود في سيارة (مرة واحدة لكل سيارة ويوم). */
    val count: Int,
    /** وصف الكود من قاعدة الأكواد، أو null إن لم يكن معروفاً. */
    val title: String?,
)

/** نتيجة عدّ الأكواد: العشرة الأكثر تكراراً وعدد ما استُبعد من الأكواد قيد الانتظار. */
data class CodeStats(
    /** الأكواد العشرة الأولى: الأكثر تكراراً ثم الكود تصاعدياً. */
    val top: List<CodeStat>,
    /** عدد مرات ظهور أكواد قيد الانتظار (مستبعدة من العدّ). */
    val pendingExcluded: Int,
)

private val MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

/**
 * مفتاح الشهر لميلiseconds معيّنة: yyyy-MM بالمنطقة الزمنية الممرَّرة.
 *
 * المنطقة تُمرَّر من الخارج دائماً (دائماً ZoneId.systemDefault() في الواجهة)،
 * فلا يُثبَّت داخل المنطق اختلافٌ بين الأجهزة.
 */
fun monthKey(millis: Long, zone: ZoneId): String =
    MONTH_FMT.format(Instant.ofEpochMilli(millis).atZone(zone))

/** تاريخ اليوم لميلiseconds معيّنة: yyyy-MM-dd بالمنطقة الزمنية الممرَّرة. */
fun dayKey(millis: Long, zone: ZoneId): String =
    DAY_FMT.format(Instant.ofEpochMilli(millis).atZone(zone))

/** الشهر الذي تقع فيه لحظة معيّنة. */
private fun monthOf(millis: Long, zone: ZoneId): YearMonth =
    YearMonth.from(Instant.ofEpochMilli(millis).atZone(zone))

/**
 * استنتاج شغلات الورشة من سجل أحداث المراحل.
 *
 * لكل سيارة تُرتَّب أحداثها زمنياً ثم تُقرأ:
 *  - أول حدث حالته ليست «تم الإصلاح» يفتح شغلاً (إن لم يكن هناك شغل مفتوح).
 *  - حدث «تم الإصلاح» يُغلق الشغل المفتوح.
 *  - حدث غير «تم الإصلاح» بعد إغلاق شغل يفتح شغلاً جديداً.
 *  - حدثان متتاليان بالحالة نفسها يُحسبان حدثاً واحداً (تكرار المرحلة لا يصنع حدّاً).
 *
 * الشغل الذي لم يُغلق يبقى مفتوحاً (closedAt = null).
 * السيارة اليدوية (VIN يبدأ بـ MANUAL-) تُعالَج كأي سيارة أخرى.
 *
 * @param events أحداث المراحل (أي ترتيب).
 * @return الشغلات مرتّبة بأولها زمنياً ثم بالسيارة.
 */
fun deriveJobs(events: List<JobEvent>): List<StatsJob> {
    val byVin = events.groupBy { it.vin.trim() }
    val out = ArrayList<StatsJob>()
    for ((vin, list) in byVin) {
        val sorted = list.sortedWith(compareBy({ it.at }, { it.id }))
        var openedAt: Long? = null
        var receivedAt: Long? = null
        var lastStatus: JobStatus? = null
        for (e in sorted) {
            // تكرار المرحلة نفسها لا يصنع حدّاً جديداً
            if (e.status == lastStatus) continue
            lastStatus = e.status
            if (e.status == JobStatus.REPAIRED) {
                val open = openedAt
                if (open != null) {
                    out += StatsJob(vin = vin, openedAt = open, closedAt = e.at, receivedAt = receivedAt)
                    openedAt = null
                    receivedAt = null
                }
            } else if (openedAt == null) {
                openedAt = e.at
                receivedAt = if (e.status == JobStatus.RECEIVED) e.at else null
            }
        }
        val open = openedAt
        if (open != null) {
            out += StatsJob(vin = vin, openedAt = open, closedAt = null, receivedAt = receivedAt)
        }
    }
    out.sortWith(compareBy({ it.openedAt }, { it.vin }))
    return out
}

/**
 * الجدول الشهري لإحصائيات الورشة.
 *
 * القواعد:
 *  - «استُلمت» تُحسب في شهر حدث الاستلام، و«أُنجزت» في شهر حدث «تم الإصلاح».
 *  - مدة الإصلاح (من الاستلام إلى الإنجاز) تُنسب إلى شهر الإنجاز، وتُحسب
 *    للشغلات المستلمة والمنجزة فقط؛ ما عداها يُستثنى ويُعدّ في [MonthStats.excluded].
 *  - المتوسط نصف المدة بالتقسيم الصحيح، والوسيط هو العنصر الأوسط (في العدد الزوجي
 *    يُؤخذ العنصر الأصغر من الوسطين) — قرار ثابت موثّق حتى لا يختلف بين جهازين.
 *  - الشهور قبل أول بيانات تُعطى صفاً بلا بيانات (كل القيم null)، لا صفاً بأصفار.
 *  - بلا أي شغل تُعاد قائمة فارغة (الواجهة تعرض حالة «لا توجد بيانات»).
 *
 * @param jobs الشغلات المستنتجة من سجل الأحداث.
 * @param range المدى الزمني.
 * @param now اللحظة المرجعية (الآن) بالميلي ثانية.
 * @param zone المنطقة الزمنية لحساب الشهور.
 * @param dataStartAt أول لحظة بيانات (أقدم حدث) — تحدّد بداية التغطية.
 * @return صفوف الشهور مرتّبة تصاعدياً.
 */
fun monthlyStats(
    jobs: List<StatsJob>,
    range: StatsRange,
    now: Long,
    zone: ZoneId,
    dataStartAt: Long? = jobs.minOfOrNull { it.openedAt },
): List<MonthStats> {
    val start = dataStartAt ?: return emptyList()
    val nowMonth = monthOf(now, zone)
    val firstMonth = monthOf(start, zone)
    val from = when (range) {
        StatsRange.LAST_3_MONTHS -> nowMonth.minusMonths(2)
        StatsRange.LAST_12_MONTHS -> nowMonth.minusMonths(11)
        StatsRange.ALL -> firstMonth
    }

    val received = HashMap<YearMonth, Int>()
    val completed = HashMap<YearMonth, Int>()
    val durations = HashMap<YearMonth, MutableList<Long>>()
    val excluded = HashMap<YearMonth, Int>()
    for (job in jobs) {
        val r = job.receivedAt
        if (r != null) {
            received.merge(monthOf(r, zone), 1) { a, b -> a + b }
        }
        val c = job.closedAt ?: continue
        val m = monthOf(c, zone)
        completed.merge(m, 1) { a, b -> a + b }
        if (r == null) {
            excluded.merge(m, 1) { a, b -> a + b }
        } else {
            durations.getOrPut(m) { ArrayList() }.add((c - r).coerceAtLeast(0L))
        }
    }

    val out = ArrayList<MonthStats>()
    var ym = from
    while (!ym.isAfter(nowMonth)) {
        if (ym.isBefore(firstMonth)) {
            // قبل أول بيانات: الورشة لم تكن تُسجَّل بعد — لا أصفار
            out += MonthStats(
                month = ym.format(MONTH_FMT),
                received = null,
                completed = null,
                avgRepairMs = null,
                medianRepairMs = null,
                n = null,
                excluded = null,
            )
        } else {
            val list = durations[ym].orEmpty()
            out += MonthStats(
                month = ym.format(MONTH_FMT),
                received = received[ym] ?: 0,
                completed = completed[ym] ?: 0,
                avgRepairMs = averageOf(list),
                medianRepairMs = medianOf(list),
                n = list.size,
                excluded = excluded[ym] ?: 0,
            )
        }
        ym = ym.plusMonths(1)
    }
    return out
}

/** متوسط مدد بالميلي ثانية: المجموع على العدد (قسمة صحيحة، بلا كسور عائمة). */
private fun averageOf(values: List<Long>): Long? {
    if (values.isEmpty()) return null
    val sum = values.fold(0L) { acc, v -> acc + v }
    return sum / values.size.toLong()
}

/**
 * وسيط مدد بالميلي ثانية.
 *
 * في العدد الزوجي يُؤخذ العنصر الأصغر من الوسطين (العنصر رقم (n-1)/2 بترتيب تصاعدي)
 * حتى لا يختلف الوسيط بين جهازين أو بين إصدارات التطبيق.
 */
private fun medianOf(values: List<Long>): Long? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    return sorted[(sorted.size - 1) / 2]
}

/**
 * عدّ أكواد الأعطال في الورشة.
 *
 * القواعد:
 *  - الكود يُحسب مرة واحدة لكل (سيارة، يوم) مهما تكرّر في فحوصات ذلك اليوم،
 *    حتى لا يضخّم الفحص المتكرر العدّ.
 *  - الأكواد قيد الانتظار (pending) لا تُحسب، وتُعدّ في [CodeStats.pendingExcluded].
 *  - الأكواد المؤكدة والدائمة تُحسب معاً (الدائمة ليست قيد انتظار).
 *  - الترتيب: الأكثر تكراراً أولاً ثم الكود تصاعدياً، والأعلى [limit] فقط.
 *
 * @param snapshots لقطات الأعطال المحفوظة.
 * @param zone المنطقة الزمنية لتحديد اليوم المحلي.
 * @param limit عدد الأكواد المُعادة.
 */
fun codeStats(snapshots: List<FaultSnapshot>, zone: ZoneId, limit: Int = 10): CodeStats {
    val counts = HashMap<String, Int>()
    val seen = HashSet<String>()
    val pendingSeen = HashSet<String>()
    var pendingExcluded = 0
    for (s in snapshots) {
        val day = LocalDate.ofInstant(Instant.ofEpochMilli(s.timestamp), zone).toString()
        val car = s.vin.trim()
        for (c in s.codes) {
            val code = c.code.trim()
            if (code.isEmpty()) continue
            val key = "$car $day $code"
            if (c.pending) {
                if (pendingSeen.add(key)) pendingExcluded++
            } else if (seen.add(key)) {
                counts[code] = (counts[code] ?: 0) + 1
            }
        }
    }
    val ordered = counts.entries.sortedWith(
        compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key },
    )
    val top = ordered.take(if (limit < 0) 0 else limit).map { e ->
        CodeStat(code = e.key, count = e.value, title = DtcDb.find(e.key)?.title)
    }
    return CodeStats(top = top, pendingExcluded = pendingExcluded)
}
