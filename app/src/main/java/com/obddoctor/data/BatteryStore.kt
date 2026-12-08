package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * نتيجة اختبار البطارية والمولد المحفوظة مع السيارة.
 *
 * القيم المنخفضة تُحفظ كما قُرئت (بلا تقريب) لأن المقارنة بالحدود حسّاسة،
 * والقيم اليدوية تُوسم بعلامة [crankingManual]/[runningManual] ليعرف الفني
 * في التقرير أن الرقم جاء من الأفوميتر لا من جهاز ELM327.
 */
data class BatteryResult(
    val id: String,
    val vin: String,
    val timestamp: Long,
    /** الجهد الساكن (المحرك متوقف). */
    val resting: Float? = null,
    /** أقل جهد لوحظ أثناء التقليب. */
    val cranking: Float? = null,
    /** جهد التشغيل عند الدورق. */
    val running: Float? = null,
    /** جهد التشغيل عند ~2000 دورة. */
    val runningFast: Float? = null,
    /** القراءة اليدوية (من الأفوميتر) أثناء التقليب. */
    val crankingManual: Boolean = false,
    /** القراءة اليدوية (من الأفوميتر) عند التشغيل. */
    val runningManual: Boolean = false,
    /** ملاحظة الفني. */
    val notes: String = "",
    /** عيّنات الجهد أثناء التقليب (زمن ← جهد) لرسم المخطط. */
    val samples: List<Pair<Long, Float>> = emptyList(),
    /** مرحلة القياس: قبل الإصلاح أم بعده أم بلا تصنيف. */
    val phase: MeasurePhase = MeasurePhase.UNSET,
)

/** يخزّن نتائج اختبار البطارية والمولد (ملف واحد). */
class BatteryStore(private val file: File) {

    @Synchronized
    fun list(): List<BatteryResult> {
        val arr = read()
        val out = ArrayList<BatteryResult>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.timestamp }
        return out
    }

    /** نتائج سيارة معيّنة (الأحدث أولاً). */
    @Synchronized
    fun forVehicle(vin: String): List<BatteryResult> =
        list().filter { it.vin.equals(vin, ignoreCase = true) }

    /** أحدث نتيجة اختبار لسيارة. */
    @Synchronized
    fun latest(vin: String): BatteryResult? = forVehicle(vin).firstOrNull()

    /** يحفظ نتيجة (تستبدل ما لها نفس المعرّف). */
    @Synchronized
    fun save(result: BatteryResult) {
        val arr = read()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == result.id) {
                arr.put(i, toJson(result))
                replaced = true
                break
            }
        }
        if (!replaced) arr.put(toJson(result))
        write(arr)
    }

    /** يستبدل كل النتائج (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(list: List<BatteryResult>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        write(arr)
    }

    /** يدمج النتائج الواردة (المفتاح: المعرّف). يرجع عدد المضاف. */
    @Synchronized
    fun merge(list: List<BatteryResult>): Int {
        val merged = mergeList(list(), list)
        val arr = JSONArray()
        merged.second.forEach { arr.put(toJson(it)) }
        write(arr)
        return merged.first
    }

    /** دمج نقي (بلا كتابة): يضيف النتائج التي لا وجود لها بالمعرّف نفسه. */
    fun mergeList(
        current: List<BatteryResult>,
        incoming: List<BatteryResult>,
    ): Pair<Int, List<BatteryResult>> {
        val all = current.toMutableList()
        val ids = all.map { it.id }.toHashSet()
        var added = 0
        incoming.forEach { r ->
            if (ids.add(r.id)) {
                all += r
                added++
            }
        }
        return added to all
    }

    private fun read(): JSONArray {
        if (!file.exists()) return JSONArray()
        return runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }
    }

    private fun write(arr: JSONArray) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    /** محتوى ملف النتائج كاملاً: يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encodeAll(list: List<BatteryResult>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr.toString()
    }

    /** يفكّ محتوى ملف النتائج. */
    fun decodeAll(text: String): List<BatteryResult> {
        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<BatteryResult>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    private fun toJson(r: BatteryResult): JSONObject {
        val o = JSONObject()
        o.put("id", r.id)
        o.put("vin", r.vin)
        o.put("timestamp", r.timestamp)
        r.resting?.let { o.put("resting", it.toDouble()) }
        r.cranking?.let { o.put("cranking", it.toDouble()) }
        r.running?.let { o.put("running", it.toDouble()) }
        r.runningFast?.let { o.put("runningFast", it.toDouble()) }
        o.put("crankManual", r.crankingManual)
        o.put("runManual", r.runningManual)
        o.put("notes", r.notes)
        o.put("phase", r.phase.key)
        if (r.samples.isNotEmpty()) {
            val arr = JSONArray()
            r.samples.forEach { (t, v) ->
                val s = JSONObject()
                s.put("t", t)
                s.put("v", v.toDouble())
                arr.put(s)
            }
            o.put("samples", arr)
        }
        return o
    }

    private fun parse(o: JSONObject): BatteryResult {
        val samples = ArrayList<Pair<Long, Float>>()
        val arr = o.optJSONArray("samples") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            samples += s.optLong("t") to s.optDouble("v", 0.0).toFloat()
        }
        return BatteryResult(
            id = o.optString("id"),
            vin = o.optString("vin"),
            timestamp = o.optLong("timestamp"),
            resting = if (o.has("resting")) o.optDouble("resting").toFloat() else null,
            cranking = if (o.has("cranking")) o.optDouble("cranking").toFloat() else null,
            running = if (o.has("running")) o.optDouble("running").toFloat() else null,
            runningFast = if (o.has("runningFast")) o.optDouble("runningFast").toFloat() else null,
            crankingManual = o.optBoolean("crankManual"),
            runningManual = o.optBoolean("runManual"),
            notes = Fields.multiline(o.optString("notes"), Fields.MAX_NOTES),
            samples = samples,
            phase = MeasurePhase.of(o.optString("phase")),
        )
    }
}
