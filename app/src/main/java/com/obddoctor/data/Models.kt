package com.obddoctor.data

/** نوع لقطة الأعطال: مسح عادي، أو لقطة قبل تصفير الأكواد، أو بعدها. */
enum class SnapshotKind(val key: String) {
    SCAN("scan"),
    BEFORE_CLEAR("before_clear"),
    AFTER_CLEAR("after_clear");

    companion object {
        fun of(k: String?): SnapshotKind = entries.firstOrNull { it.key == k } ?: SCAN
    }
}

/** كود عطل داخل اللقطة: مؤكّد أو قيد الانتظار أو دائم. */
data class FaultCode(
    val code: String,
    val pending: Boolean = false,
    val permanent: Boolean = false,
)

/** لقطة كاملة للأكواد كما كانت في لحظة معيّنة (التاريخ + السيارة + اللمبة + الكودات). */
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
) {
    /** نصوص الكودات فقط (للمقارنة السريعة). */
    val codeSet: Set<String> get() = codes.map { it.code }.toSet()
}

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

/** ملف سيارة: يُبنى من رقم الهيكل (VIN) ويحفظ التاريخ والإعدادات. */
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
) {
    /** الاسم المعروض: الاسم المخصص إن وُجد، وإلا وصف السيارة. */
    val display: String get() = nickname.ifBlank { title.ifBlank { vin } }
}
