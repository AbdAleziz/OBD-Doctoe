package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** نوع التذكير: متابعة (نص حر + تاريخ) أو صيانة (فاصل كيلومترات و/أو أشهر). */
enum class ReminderKind(val key: String) {
    FOLLOW_UP("follow_up"),
    MAINTENANCE("maintenance");

    companion object {
        fun of(k: String?): ReminderKind = entries.firstOrNull { it.key == k } ?: FOLLOW_UP
    }
}

/** حالة التذكير: مفتوح أو منتهٍ أو مُستبعد. */
enum class ReminderStatus(val key: String) {
    OPEN("open"),
    DONE("done"),
    DISMISSED("dismissed");

    companion object {
        fun of(k: String?): ReminderStatus = entries.firstOrNull { it.key == k } ?: OPEN
    }
}

/** فئة الصيانة: زيت أو بطارية أو أخرى (مع عنوان يكتبه الفني). */
enum class MaintenanceCategory(val key: String) {
    OIL("oil"),
    BATTERY("battery"),
    OTHER("other");

    companion object {
        fun of(k: String?): MaintenanceCategory = entries.firstOrNull { it.key == k } ?: OTHER
    }
}

/**
 * تذكير واحد: متابعة لزبون أو صيانة دورية.
 *
 * لا يُنشأ أي تذكير تلقائياً: كله بإجراء صريح من الفني.
 * [baseEpochDay] هو يوم اعتماد التذكير (بلا ساعة: عدد أيام منذ 1970).
 */
data class Reminder(
    val id: String,
    val vin: String,
    val kind: ReminderKind,
    /** نص التذكير (≤ 200 حرف). */
    val note: String,
    /** تاريخ استحقاق المتابعة (epochDay) إن كان تذكير متابعة. */
    val dueEpochDay: Long?,
    /** فئة الصيانة. */
    val category: MaintenanceCategory,
    /** عنوان الصيانة حين تكون الفئة «أخرى». */
    val customLabel: String,
    /** المسافة التي بُني عليها الفاصل (كم). */
    val baseKm: Long?,
    /** يوم اعتماد التذكير (epochDay). */
    val baseEpochDay: Long,
    /** فاصل الكيلومترات. */
    val intervalKm: Int?,
    /** فاصل الأشهر. */
    val intervalMonths: Int?,
    val status: ReminderStatus,
    /** تأجيل مؤقت حتى يوم معيّن (لا يغيّر الاستحقاق الأصلي). */
    val snoozedUntilEpochDay: Long?,
    val createdAt: Long,
    /** وقت الإنجاز (إن أُنجز). */
    val doneAt: Long?,
)

/**
 * قراءة عداد: مسافة السيارة بالكيلومتر في لحظة معيّنة.
 *
 * «آخر قراءة» هي الأحدث **زمنياً** ([at]) لا الأكبر قيمةً.
 */
data class OdometerReading(
    val id: String,
    val vin: String,
    val km: Long,
    val at: Long,
)

/** محتوى ملف التذكيرات: التذكيرات وقراءات العداد معاً. */
data class ReminderData(
    val reminders: List<Reminder> = emptyList(),
    val odometer: List<OdometerReading> = emptyList(),
)

/**
 * ترقية مخطط ملف التذكيرات.
 *
 * الإصدار 0: عناصر على مستوى الجذر بلا حقل إصدار.
 * الإصدار 1: كائن فيه [StoreSchema.REMINDERS] و«items» و«odometer».
 */
object ReminderMigrator {

    /** إصدار المخطط الذي يكتبه هذا الإصدار. */
    const val SCHEMA_VERSION = StoreSchema.REMINDERS

    /** يرقيّ الحمولة إلى الإصدار الحالي. */
    fun migrate(payload: JSONObject): JSONObject {
        var current = JSONObject(payload.toString())
        var version = current.optInt("version", 0)
        if (version < 0) {
            current.put("version", 0)
            version = 0
        }
        while (version < SCHEMA_VERSION) {
            current = when (version) {
                0 -> migrate0to1(current)
                else -> return current
            }
            version = current.optInt("version", 0)
        }
        return current
    }

    /** 0 ← 1: وضع العناصر تحت حقل «items» مع قراءات العداد. */
    private fun migrate0to1(p: JSONObject): JSONObject {
        val out = JSONObject()
        out.put("version", 1)
        val items = p.optJSONArray("items")
        out.put("items", items ?: JSONArray())
        val odo = p.optJSONArray("odometer")
        out.put("odometer", odo ?: JSONArray())
        return out
    }
}

/**
 * مخزن التذكيرات وقراءات العداد: ملف واحد داخل ذاكرة التطبيق الخاصة.
 *
 * القراءة المتسامحة: عنصر تالف يُتجاهل ولا يُسقط الباقي.
 */
class ReminderStore(private val file: File) {

    /** كل التذكيرات (الأحدث إنشاءً أولاً). */
    @Synchronized
    fun reminders(): List<Reminder> {
        val data = readData()
        return data.reminders.sortedWith(compareByDescending<Reminder> { it.createdAt }.thenBy { it.id })
    }

    /** تذكيرات سيارة معيّنة. */
    @Synchronized
    fun remindersFor(vin: String): List<Reminder> =
        reminders().filter { it.vin.equals(vin, ignoreCase = true) }

    /** قراءات العداد (الأحدث زمنياً أولاً). */
    @Synchronized
    fun readings(): List<OdometerReading> {
        val data = readData()
        return data.odometer.sortedWith(compareByDescending<OdometerReading> { it.at }.thenBy { it.id })
    }

    /** قراءات عداد سيارة معيّنة (الأحدث زمنياً أولاً). */
    @Synchronized
    fun readingsFor(vin: String): List<OdometerReading> =
        readings().filter { it.vin.equals(vin, ignoreCase = true) }

    /**
     * آخر قراءة عداد للسيارة: الأحدث **زمنياً** ([at]) لا الأكبر قيمةً.
     *
     * تُستعمل في حساب حالة تذكيرات الصيانة وفي شاشة العدّاد.
     */
    @Synchronized
    fun latestReading(vin: String): OdometerReading? = readingsFor(vin).firstOrNull()

    /** يحفظ تذكيراً (يستبدل ما له نفس المعرّف). */
    @Synchronized
    fun saveReminder(reminder: Reminder) {
        val data = readData()
        val arr = JSONArray()
        var replaced = false
        data.reminders.forEach { r ->
            if (r.id == reminder.id) {
                arr.put(toJson(reminder))
                replaced = true
            } else {
                arr.put(toJson(r))
            }
        }
        if (!replaced) arr.put(toJson(reminder))
        write(data.copy(reminders = decodeReminders(arr.toString())))
    }

    /** يحذف تذكيراً بمعرّفه. */
    @Synchronized
    fun deleteReminder(id: String) {
        val data = readData()
        write(data.copy(reminders = data.reminders.filter { it.id != id }))
    }

    /** يحفظ قراءة عداد (تستبدل ما لها نفس المعرّف). */
    @Synchronized
    fun saveReading(reading: OdometerReading) {
        val data = readData()
        val arr = JSONArray()
        var replaced = false
        data.odometer.forEach { r ->
            if (r.id == reading.id) {
                arr.put(toJsonReading(reading))
                replaced = true
            } else {
                arr.put(toJsonReading(r))
            }
        }
        if (!replaced) arr.put(toJsonReading(reading))
        write(data.copy(odometer = decodeReadings(arr.toString())))
    }

    /** يستبدل كل المحتوى (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(data: ReminderData) {
        write(data)
    }

    /**
     * دمج نقي (بلا كتابة): يضيف ما لا وجود له بالمعرّف نفسه، ويُبقي ما في الجهاز.
     */
    fun mergeList(
        current: ReminderData,
        incoming: ReminderData,
    ): Pair<Int, ReminderData> {
        var added = 0
        val remIds = current.reminders.map { it.id }.toHashSet()
        val mergedReminders = current.reminders.toMutableList()
        incoming.reminders.forEach { r ->
            if (remIds.add(r.id)) {
                mergedReminders += r
                added++
            }
        }
        val odoIds = current.odometer.map { it.id }.toHashSet()
        val mergedOdo = current.odometer.toMutableList()
        incoming.odometer.forEach { r ->
            if (odoIds.add(r.id)) {
                mergedOdo += r
                added++
            }
        }
        return added to ReminderData(mergedReminders, mergedOdo)
    }

    // --------------------------------------------------------------- الملفات

    private fun readData(): ReminderData {
        if (!file.exists()) return ReminderData()
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return ReminderData()
        if (text.isBlank()) return ReminderData()
        return decodeAll(text)
    }

    private fun write(data: ReminderData) {
        val o = JSONObject()
        o.put("version", ReminderMigrator.SCHEMA_VERSION)
        val items = JSONArray()
        data.reminders.forEach { items.put(toJson(it)) }
        o.put("items", items)
        val odo = JSONArray()
        data.odometer.forEach { odo.put(toJsonReading(it)) }
        o.put("odometer", odo)
        runCatching {
            file.parentFile?.mkdirs()
            AtomicFiles.commit(listOf(file to o.toString()))
        }
    }

    /** محتوى ملف التذكيرات كاملاً (نص JSON): يُستعمل في التصدير والكتابة الذرّية. */
    fun encodeAll(data: ReminderData): String {
        val o = JSONObject()
        o.put("version", ReminderMigrator.SCHEMA_VERSION)
        val items = JSONArray()
        data.reminders.forEach { items.put(toJson(it)) }
        o.put("items", items)
        val odo = JSONArray()
        data.odometer.forEach { odo.put(toJsonReading(it)) }
        o.put("odometer", odo)
        return o.toString()
    }

    /** يفكّ محتوى ملف التذكيرات (عنصر تالف يُتجاهل ولا يُسقط الباقي). */
    fun decodeAll(text: String): ReminderData {
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        val root = if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            ReminderMigrator.migrate(legacy)
        } else {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return ReminderData()
            ReminderMigrator.migrate(obj)
        }
        val items = root.optJSONArray("items") ?: JSONArray()
        val odo = root.optJSONArray("odometer") ?: JSONArray()
        return ReminderData(decodeReminders(items.toString()), decodeReadings(odo.toString()))
    }

    private fun decodeReminders(text: String): List<Reminder> {
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Reminder>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    private fun decodeReadings(text: String): List<OdometerReading> {
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<OdometerReading>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parseReading(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    // --------------------------------------------------------------- التحويل

    private fun toJson(r: Reminder): JSONObject {
        val o = JSONObject()
        o.put("id", r.id)
        o.put("vin", r.vin)
        o.put("kind", r.kind.key)
        o.put("note", r.note)
        if (r.dueEpochDay != null) o.put("due", r.dueEpochDay) else o.put("due", JSONObject.NULL)
        o.put("category", r.category.key)
        o.put("label", r.customLabel)
        if (r.baseKm != null) o.put("baseKm", r.baseKm) else o.put("baseKm", JSONObject.NULL)
        o.put("baseDay", r.baseEpochDay)
        if (r.intervalKm != null) o.put("intKm", r.intervalKm) else o.put("intKm", JSONObject.NULL)
        if (r.intervalMonths != null) o.put("intMo", r.intervalMonths) else o.put("intMo", JSONObject.NULL)
        o.put("status", r.status.key)
        if (r.snoozedUntilEpochDay != null) o.put("snooze", r.snoozedUntilEpochDay) else o.put("snooze", JSONObject.NULL)
        o.put("createdAt", r.createdAt)
        if (r.doneAt != null) o.put("doneAt", r.doneAt) else o.put("doneAt", JSONObject.NULL)
        return o
    }

    private fun parse(o: JSONObject): Reminder {
        val id = o.optString("id")
        if (id.isBlank()) throw IllegalArgumentException("reminder without id")
        return Reminder(
            id = id,
            vin = o.optString("vin"),
        kind = ReminderKind.of(o.optString("kind")),
        note = o.optString("note"),
        dueEpochDay = if (o.isNull("due")) null else o.optLong("due"),
        category = MaintenanceCategory.of(o.optString("category")),
        customLabel = o.optString("label"),
        baseKm = if (o.isNull("baseKm")) null else o.optLong("baseKm"),
        baseEpochDay = o.optLong("baseDay"),
        intervalKm = if (o.isNull("intKm")) null else o.optInt("intKm"),
        intervalMonths = if (o.isNull("intMo")) null else o.optInt("intMo"),
        status = ReminderStatus.of(o.optString("status")),
        snoozedUntilEpochDay = if (o.isNull("snooze")) null else o.optLong("snooze"),
        createdAt = o.optLong("createdAt"),
        doneAt = if (o.isNull("doneAt")) null else o.optLong("doneAt"),
        )
    }

    private fun toJsonReading(r: OdometerReading): JSONObject {
        val o = JSONObject()
        o.put("id", r.id)
        o.put("vin", r.vin)
        o.put("km", r.km)
        o.put("at", r.at)
        return o
    }

    private fun parseReading(o: JSONObject): OdometerReading {
        val id = o.optString("id")
        if (id.isBlank()) throw IllegalArgumentException("reading without id")
        // القراءة التالفة (رقم غير رقمي) تُتجاهل ولا تُسقط الباقي
        val km = o.opt("km") as? Number ?: throw IllegalArgumentException("reading without km")
        val at = o.opt("at") as? Number ?: throw IllegalArgumentException("reading without at")
        return OdometerReading(
            id = id,
            vin = o.optString("vin"),
            km = km.toLong(),
            at = at.toLong(),
        )
    }
}
