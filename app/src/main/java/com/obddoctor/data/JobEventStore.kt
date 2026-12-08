package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * حدث واحد في سجل مراحل الشغل.
 *
 * [at] لحظة الحدث بالميلي ثانية، و[status] المرحلة التي وصلت إليها السيارة.
 * السجل لا يُعدَّل ولا يُحذف منه (append-only): أحداث السيارات المحذوفة تبقى.
 */
data class JobEvent(
    val id: String,
    val vin: String,
    val status: JobStatus,
    val at: Long,
)

/**
 * يسجّل أحداث تغيّر مرحلة الشغل.
 *
 * القاعدة: لا يُسجَّل حدث إلا إذا تغيّرت المرحلة فعلاً عن المرحلة السابقة
 * المحفوظة للسيارة. تعديل الملاحظات أو الهاتف أو المسافة لا يسجّل شيئاً.
 */
object JobEventRecorder {

    /** بادئة معرّف الحدث. */
    const val ID_PREFIX = "jev"

    /**
     * يبني حدثاً إن تغيّرت المرحلة، ويرجع null إن لم تتغيّر.
     *
     * @param old المرحلة المحفوظة قبل التعديل (null إن لم تكن هناك سيارة محفوظة).
     * @param new المرحلة الجديدة بعد التعديل.
     * @param now لحظة الحدث بالميلي ثانية.
     * @param vin معرّف السيارة (رقم الهيكل أو معرّفها اليدوي).
     */
    fun recordIfChanged(old: JobStatus?, new: JobStatus, now: Long, vin: String = ""): JobEvent? {
        if (new == JobStatus.NONE) return null
        if (old != null && old == new) return null
        return JobEvent(
            id = Ids.newId(ID_PREFIX, now),
            vin = vin,
            status = new,
            at = now,
        )
    }
}

/**
 * ترقية مخطط ملف سجل أحداث الشغل.
 *
 * الإصدار 0: عناصر على مستوى الجذر بلا حقل إصدار.
 * الإصدار 1: كائن فيه [StoreSchema.JOB_EVENTS] و«items».
 */
object JobEventMigrator {

    /** إصدار المخطط الذي يكتبه هذا الإصدار. */
    const val SCHEMA_VERSION = StoreSchema.JOB_EVENTS

    /** يرقيّ الحمولة إلى الإصدار الحالي. */
    fun migrate(payload: JSONObject): JSONObject {
        var current = JSONObject(payload.toString())
        var version = current.optInt("version", 0)
        // رقم إصدار تالف أو سالب يُعامل كالشكل الأول (0): لولا ذلك لدارت الحلقة بلا نهاية.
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

    /** 0 ← 1: وضع العناصر تحت حقل «items» مع تثبيت رقم الإصدار. */
    private fun migrate0to1(p: JSONObject): JSONObject {
        val out = JSONObject()
        out.put("version", 1)
        val items = p.optJSONArray("items")
        out.put("items", items ?: JSONArray())
        return out
    }
}

/**
 * سجل أحداث الشغل: ملف واحد لكل السيارات.
 *
 * الأحداث تُضاف فقط (لا تعديل ولا حذف)، وهي المصدر الوحيد لإحصائيات
 * الورشة: «استُلمت» و«أُنجزت» لا تُحسب من الملف الحالي للسيارة.
 */
class JobEventStore(private val file: File) {

    /** كل الأحداث (الأقدم أولاً: ترتيب السجل). */
    @Synchronized
    fun list(): List<JobEvent> {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        val out = ArrayList<JobEvent>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortWith(compareBy({ it.at }, { it.id }))
        return out
    }

    /** أحداث سيارة معيّنة (الأقدم أولاً). */
    @Synchronized
    fun forVehicle(vin: String): List<JobEvent> =
        list().filter { it.vin.equals(vin, ignoreCase = true) }

    /** يضيف حدثاً (السجل يُكتب من جديد مع كل إضافة: الملف صغير). */
    @Synchronized
    fun append(event: JobEvent) {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        arr.put(toJson(event))
        write(arr)
    }

    /** يستبدل كل الأحداث (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(list: List<JobEvent>) {
        write(listToArray(list))
    }

    /** يدمج الأحداث الواردة (المفتاح: المعرّف). يرجع عدد المضاف. */
    @Synchronized
    fun merge(list: List<JobEvent>): Int {
        val merged = mergeList(list(), list)
        write(listToArray(merged.second))
        return merged.first
    }

    /** دمج نقي (بلا كتابة): يضيف الأحداث التي لا وجود لها بالمعرّف نفسه. */
    fun mergeList(
        current: List<JobEvent>,
        incoming: List<JobEvent>,
    ): Pair<Int, List<JobEvent>> {
        val all = current.toMutableList()
        val ids = all.map { it.id }.toHashSet()
        var added = 0
        incoming.forEach { e ->
            if (ids.add(e.id)) {
                all += e
                added++
            }
        }
        return added to all
    }

    // --------------------------------------------------------------- الملفات

    private fun readRoot(): JSONObject {
        if (!file.exists()) return emptyRoot()
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyRoot()
        if (text.isBlank()) return emptyRoot()
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            return JobEventMigrator.migrate(legacy)
        }
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyRoot()
        return JobEventMigrator.migrate(obj)
    }

    private fun emptyRoot(): JSONObject {
        val o = JSONObject()
        o.put("version", JobEventMigrator.SCHEMA_VERSION)
        o.put("items", JSONArray())
        return o
    }

    private fun write(arr: JSONArray) {
        val o = emptyRoot()
        o.put("items", arr)
        runCatching {
            file.parentFile?.mkdirs()
            AtomicFiles.commit(listOf(file to o.toString()))
        }
    }

    private fun listToArray(list: List<JobEvent>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr
    }

    /** محتوى ملف الأحداث كاملاً (نص JSON): يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encodeAll(list: List<JobEvent>): String {
        val o = emptyRoot()
        o.put("items", listToArray(list))
        return o.toString()
    }

    /** يفكّ محتوى ملف الأحداث (عنصر تالف يُتجاهل ولا يُسقط الباقي). */
    fun decodeAll(text: String): List<JobEvent> {
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        val root = if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            JobEventMigrator.migrate(legacy)
        } else {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
            JobEventMigrator.migrate(obj)
        }
        val arr = root.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<JobEvent>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    // --------------------------------------------------------------- التحويل

    private fun toJson(e: JobEvent): JSONObject {
        val o = JSONObject()
        o.put("id", e.id)
        o.put("vin", e.vin)
        o.put("status", e.status.key)
        o.put("at", e.at)
        return o
    }

    private fun parse(o: JSONObject): JobEvent {
        val id = o.optString("id")
        if (id.isBlank()) throw IllegalArgumentException("event without id")
        return JobEvent(
            id = id,
            vin = o.optString("vin"),
            status = JobStatus.of(o.optString("status")),
            at = o.optLong("at"),
        )
    }
}
