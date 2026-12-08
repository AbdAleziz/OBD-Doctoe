package com.obddoctor.data

import com.obddoctor.obd.Pid

/** نوع لقطة الأعطال: مسح عادي، أو لقطة قبل تصفير الأكواد، أو بعدها. */
enum class SnapshotKind(val key: String) {
    SCAN("scan"),
    BEFORE_CLEAR("before_clear"),
    AFTER_CLEAR("after_clear");

    companion object {
        fun of(k: String?): SnapshotKind = entries.firstOrNull { it.key == k } ?: SCAN
    }
}

/**
 * مرحلة القياس: هل قيس قبل الإصلاح أم بعده أم بلا تصنيف.
 *
 * القياس بلا تصنيف ([UNSET]) لا يدخل في أي مقارنة «قبل / بعد»: فمقارنة
 * قياسين غير مرتبطين زمنياً بلا معنى، والورشة قد تقيس قبل الإصلاح
 * وبعده دون أن تنسى التصنيف.
 */
enum class MeasurePhase(val key: String) {
    UNSET(""),
    BEFORE("before"),
    AFTER("after");

    companion object {
        fun of(k: String?): MeasurePhase = entries.firstOrNull { it.key == k } ?: UNSET
    }
}

/** كود عطل داخل اللقطة: مؤكّد أو قيد الانتظار أو دائم. */
data class FaultCode(
    val code: String,
    val pending: Boolean = false,
    val permanent: Boolean = false,
)

/**
 * لقطة كاملة للأكواد كما كانت في لحظة معيّنة (التاريخ + السيارة + اللمبة + الكودات).
 *
 * [live] قيم حيّة مختارة لحظة التقاط اللقطة (اسم الحساس ← القيمة)، تُستعمل
 * في جدول «قبل / بعد» بتقرير الإصلاح. اللقطات القديمة (قبل هذه الإضافة) لا
 * تحمل هذه القيم، فتظهر في التقرير كـ«غير مسجّل» بدل قيم مفترضة.
 */
data class FaultSnapshot(
    val id: String,
    val vin: String,
    val carTitle: String,
    val timestamp: Long,
    val kind: SnapshotKind,
    val mil: Boolean,
    val codes: List<FaultCode>,
    val distanceSinceClear: Float? = null,
    val runtimeSinceClear: Float? = null,
    val live: Map<String, Float> = emptyMap(),
) {
    /** نصوص الكودات فقط (للمقارنة السريعة). */
    val codeSet: Set<String> get() = codes.map { it.code }.toSet()
}

/**
 * القيم الحية التي تُحفظ مع كل لقطة حتى يمكن مقارنة ما قبل الإصلاح بما بعده.
 * مجموعة صغيرة ومحدّدة: القيم المهمة للزبون (حرارة، دورات، جهد...) لا كل شيء.
 */
val KEY_LIVE_PIDS: List<Pid> = listOf(
    Pid.RPM,
    Pid.SPEED,
    Pid.COOLANT,
    Pid.INTAKE_TEMP,
    Pid.THROTTLE,
    Pid.LOAD,
    Pid.MAF,
    Pid.MAP,
    Pid.TIMING,
    Pid.VOLTS,
    Pid.SHORT_TRIM,
    Pid.LONG_TRIM,
)

/** نتيجة مقارنة بين لقطتين: ما بقي، وما ظهر، وما اختفى. */
data class FaultDiff(
    val kept: List<String>,
    val added: List<String>,
    val removed: List<String>,
) {
    val changed: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()
}

/** مقارنة لقطتين: ما بقي كما هو، وما ظهر، وما اختفى. */
fun diffSnapshots(before: FaultSnapshot, after: FaultSnapshot): FaultDiff {
    val b = before.codeSet
    val a = after.codeSet
    return FaultDiff(
        kept = a.intersect(b).sorted(),
        added = a.subtract(b).sorted(),
        removed = b.subtract(a).sorted(),
    )
}

/** عينة واحدة أثناء تسجيل الجلسة: الزمن منذ البداية + قيم الحساسات. */
data class LogSample(
    val elapsedMs: Long,
    val values: Map<String, Float>,
)

/** جلسة تسجيل محفوظة: بيانات وصفية + ملف CSV يحوي القراءات. */
data class LogSession(
    val id: String,
    val vin: String,
    val carTitle: String,
    val startedAt: Long,
    val endedAt: Long,
    val pids: List<String>,
    val sampleCount: Int,
    val note: String = "",
) {
    val durationMs: Long get() = (endedAt - startedAt).coerceAtLeast(0)
}

/** مراحل الشغل على السيارة في الورشة: استلام ← قيد الفحص ← تم الإصلاح. */
enum class JobStatus(val key: String) {
    /** لا يوجد أمر عمل لهذه السيارة. */
    NONE(""),
    RECEIVED("received"),
    INSPECTING("inspecting"),
    REPAIRED("repaired");

    /** المرحلة التالية، أو null إن كانت هذه آخر مرحلة (أو لا يوجد أمر عمل بعد). */
    fun next(): JobStatus? = when (this) {
        NONE -> RECEIVED
        RECEIVED -> INSPECTING
        INSPECTING -> REPAIRED
        REPAIRED -> null
    }

    companion object {
        fun of(k: String?): JobStatus = entries.firstOrNull { it.key == k } ?: NONE
    }
}

/**
 * ملف سيارة: يُبنى من رقم الهيكل (VIN) ويحفظ التاريخ والإعدادات وبيانات الزبون وأمر العمل.
 *
 * [plate] رقم اللوحة و[mileageKm] المسافة المقطوعة بالكيلومتر: كتبهما الفني
 * عند الاستلام ليظهرا في تقرير الإصلاح الذي يُعطى للزبون.
 */
data class VehicleProfile(
    val vin: String,
    val title: String,
    val nickname: String = "",
    val firstSeen: Long = 0L,
    val lastSeen: Long = 0L,
    /** ترتيب عناصر شاشة الحالة المحفوظ لهذه السيارة (نص DashLayout). */
    val dashLayout: String = "",
    /** الحساسات المختارة لهذه السيارة (أسماء مفصولة بفاصلة). */
    val sensors: String = "",
    /** تفضيلات الوحدات لهذه السيارة (نص مضغوط: M/I لكل بُعد). */
    val units: String = "",
    /** حدود التنبيه لهذه السيارة (نص مضغوط). */
    val thresholds: String = "",
    /** اسم الزبون صاحب السيارة (للورشات). */
    val customerName: String = "",
    /** رقم هاتف الزبون (أرقام لاتينية فقط، انظر [Fields.phone]). */
    val customerPhone: String = "",
    /** رقم اللوحة كما يكتبه الفني. */
    val plate: String = "",
    /** المسافة المقطوعة بالكيلومتر كما يقرؤها الفني عند الاستلام. */
    val mileageKm: Long = 0L,
    /** مرحلة أمر العمل الحالي. */
    val jobStatus: JobStatus = JobStatus.NONE,
    /** ملاحظات الفني (الشكوى، ما لوحظ أثناء الفحص). */
    val techNotes: String = "",
    /** الأعمال المنجزة (ما تم تبديله أو إصلاحه). */
    val workDone: String = "",
    /** وقت آخر تعديل على بيانات الزبون أو أمر العمل. */
    val jobUpdatedAt: Long = 0L,
) {
    /** الاسم المعروض: الاسم المخصص إن وُجد، وإلا وصف السيارة. */
    val display: String get() = nickname.ifBlank { title.ifBlank { vin } }

    /** هل فيها أي بيانات زبون أو أمر عمل؟ */
    val hasJob: Boolean
        get() = customerName.isNotBlank() || customerPhone.isNotBlank() ||
            jobStatus != JobStatus.NONE || techNotes.isNotBlank() || workDone.isNotBlank()
}
