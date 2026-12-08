package com.obddoctor.data

import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimBlockReason
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimSample
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * نتيجة تحليل تعديل الوقود المحفوظة مع السيارة.
 *
 * تُحفظ الأرقام كما قُرئت (بلا تقريب) لأن المقارنة بالحدود حسّاسة،
 * وتُحفظ العينات كلها لأن المخطط يُعاد رسمه منها.
 */
data class FuelTrimRecord(
    val id: String,
    val vin: String,
    val timestamp: Long,
    /** الحكم: طبيعي/انتبه/مشكلة/لا يمكن الجزم/موقوف/لا ينطبق. */
    val verdict: FuelTrimVerdict,
    /** الدرجة العددية التي بُني عليها الحكم. */
    val severity: TrimSeverity,
    /** حالة الحلقة المغلقة كما فهمناها. */
    val loopState: LoopState,
    /** سبب عدم الحكم (null إن وُجد حكم). */
    val blockReason: TrimBlockReason?,
    /** الأسباب المحتملة (معرّفات). */
    val causes: List<TrimCauseId>,
    /** عدد الأكواد المخزنة؛ null = لم تُقرأ. */
    val dtcCount: Int?,
    /** أكواد الأعطال المخزنة. */
    val dtcCodes: List<String>,
    /** متوسط حرارة الماء أثناء القياس (°C). */
    val coolantC: Float?,
    /** أرقام كل بنك في كل خطوة. */
    val banks: List<BankTrim>,
    /** عينات القياس (للرسم). */
    val samples: List<TrimSample>,
    /** مرحلة القياس: قبل الإصلاح أم بعده أم بلا تصنيف. */
    val phase: MeasurePhase = MeasurePhase.UNSET,
)

/**
 * ترقية مخطط ملف نتائج تحليل تعديل الوقود.
 *
 * الإصدار 0: عناصر على مستوى الجذر بلا حقل إصدار (الشكل الأول).
 * الإصدار 1: كائن يحوي [SCHEMA_VERSION] و«items».
 * الإصدار 2: كل عنصر يحمل حقل «phase» (مرحلة القياس: قبل / بعد / بلا تصنيف).
 */
object FuelTrimMigrator {

    /** إصدار مخطط الملف الذي يكتبه هذا الإصدار. */
    const val SCHEMA_VERSION = 2

    /** يرقيّ الحمولة إلى الإصدار الحالي. */
    fun migrate(payload: JSONObject): JSONObject {
        var current = JSONObject(payload.toString())
        var version = current.optInt("version", 0)
        // رقم إصدار سالب أو تالف يُعامل كأنه الشكل الأول (0): لولا ذلك لدار الحلقة بلا نهاية
        // وعلّق التطبيق عند قراءة ملف تالف.
        if (version < 0) {
            current.put("version", 0)
            version = 0
        }
        while (version < SCHEMA_VERSION) {
            val next = when (version) {
                0 -> migrate0to1(current)
                1 -> migrate1to2(current)
                else -> return current
            }
            current = next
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

    /**
     * 1 ← 2: إضافة حقل «phase» لكل عنصر (بلا تصنيف = قبل / بعد فارغ).
     *
     * القياسات القديمة بلا مرحلة: تُقرأ «بلا تصنيف» فلا تدخل في المقارنة.
     */
    private fun migrate1to2(p: JSONObject): JSONObject {
        val out = JSONObject(p.toString())
        out.put("version", 2)
        val items = out.optJSONArray("items") ?: JSONArray()
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            if (!o.has("phase")) o.put("phase", MeasurePhase.UNSET.key)
        }
        out.put("items", items)
        return out
    }
}

/**
 * نتائج تحليل تعديل الوقود: ملف واحد لكل السيارات (نتائج قليلة الحجم).
 *
 * الكتابة ذرّية ([AtomicFiles]) فلا يبقى الملف نصف مكتوب إن انقطعت العملية.
 */
class FuelTrimStore(private val file: File) {

    /** كل النتائج (الأحدث أولاً). */
    @Synchronized
    fun list(): List<FuelTrimRecord> {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        val out = ArrayList<FuelTrimRecord>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.timestamp }
        return out
    }

    /** نتائج سيارة معيّنة (الأحدث أولاً). */
    @Synchronized
    fun forVehicle(vin: String): List<FuelTrimRecord> =
        list().filter { it.vin.equals(vin, ignoreCase = true) }

    /** أحدث نتيجة تحليل لسيارة. */
    @Synchronized
    fun latest(vin: String): FuelTrimRecord? = forVehicle(vin).firstOrNull()

    /** يحفظ نتيجة (تستبدل ما لها نفس المعرّف). */
    @Synchronized
    fun save(record: FuelTrimRecord) {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == record.id) {
                arr.put(i, toJson(record))
                replaced = true
                break
            }
        }
        if (!replaced) arr.put(toJson(record))
        write(arr)
    }

    /** يحذف نتيجة بمعرّفها. */
    @Synchronized
    fun delete(id: String) {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) kept.put(o)
        }
        write(kept)
    }

    /** يستبدل كل النتائج (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(list: List<FuelTrimRecord>) {
        write(listToArray(list))
    }

    /** يدمج النتائج الواردة (المفتاح: المعرّف). يرجع عدد المضاف. */
    @Synchronized
    fun merge(list: List<FuelTrimRecord>): Int {
        val merged = mergeList(list(), list)
        write(listToArray(merged.second))
        return merged.first
    }

    /** دمج نقي (بلا كتابة): يضيف النتائج التي لا وجود لها بالمعرّف نفسه. */
    fun mergeList(
        current: List<FuelTrimRecord>,
        incoming: List<FuelTrimRecord>,
    ): Pair<Int, List<FuelTrimRecord>> {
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

    // --------------------------------------------------------------- الملفات

    private fun readRoot(): JSONObject {
        if (!file.exists()) return emptyRoot()
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyRoot()
        if (text.isBlank()) return emptyRoot()
        // الشكل القديم (الإصدار 0): مصفوفة على مستوى الجذر
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            return FuelTrimMigrator.migrate(legacy)
        }
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyRoot()
        return FuelTrimMigrator.migrate(obj)
    }

    private fun emptyRoot(): JSONObject {
        val o = JSONObject()
        o.put("version", FuelTrimMigrator.SCHEMA_VERSION)
        o.put("items", JSONArray())
        return o
    }

    /** كتابة ذرّية: إمّا يُكتب الملف كاملاً أو يبقى كما كان. */
    private fun write(arr: JSONArray) {
        val o = emptyRoot()
        o.put("items", arr)
        runCatching {
            file.parentFile?.mkdirs()
            AtomicFiles.commit(listOf(file to o.toString()))
        }
    }

    private fun listToArray(list: List<FuelTrimRecord>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr
    }

    /** محتوى ملف النتائج كاملاً (نص JSON): يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encodeAll(list: List<FuelTrimRecord>): String {
        val o = emptyRoot()
        o.put("items", listToArray(list))
        return o.toString()
    }

    /** يفكّ محتوى ملف النتائج. */
    fun decodeAll(text: String): List<FuelTrimRecord> {
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        val root = if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            FuelTrimMigrator.migrate(legacy)
        } else {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
            FuelTrimMigrator.migrate(obj)
        }
        val arr = root.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<FuelTrimRecord>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    // ------------------------------------------------------------ التحويل

    private fun toJson(r: FuelTrimRecord): JSONObject {
        val o = JSONObject()
        o.put("id", r.id)
        o.put("vin", r.vin)
        o.put("ts", r.timestamp)
        o.put("verdict", r.verdict.key)
        o.put("severity", r.severity.key)
        o.put("loop", r.loopState.key)
        o.put("block", r.blockReason?.key ?: "")
        o.put("causes", JSONArray(r.causes.map { it.key }))
        if (r.dtcCount != null) o.put("dtcCount", r.dtcCount) else o.put("dtcCount", JSONObject.NULL)
        o.put("dtcCodes", JSONArray(r.dtcCodes))
        if (r.coolantC != null) o.put("coolant", r.coolantC.toDouble()) else o.put("coolant", JSONObject.NULL)
        val banks = JSONArray()
        r.banks.forEach { b ->
            val bo = JSONObject()
            bo.put("bank", b.bank)
            bo.put("step", b.step.key)
            putFloat(bo, "stft", b.stft)
            putFloat(bo, "ltft", b.ltft)
            putFloat(bo, "total", b.total)
            bo.put("n", b.samples)
            bo.put("sev", b.severity.key)
            banks.put(bo)
        }
        o.put("banks", banks)
        val samples = JSONArray()
        r.samples.forEach { s ->
            val so = JSONObject()
            so.put("t", s.elapsedMs)
            so.put("rpm", s.rpm.toDouble())
            putFloat(so, "coolant", s.coolantC)
            putFloat(so, "stft", s.stft)
            putFloat(so, "ltft", s.ltft)
            putFloat(so, "stft2", s.stftBank2)
            putFloat(so, "ltft2", s.ltftBank2)
            putInt(so, "fs", s.fuelStatus)
            putInt(so, "fs2", s.fuelStatusBank2)
            samples.put(so)
        }
        o.put("samples", samples)
        o.put("phase", r.phase.key)
        return o
    }

    private fun parse(o: JSONObject): FuelTrimRecord {
        val banks = ArrayList<BankTrim>()
        val arr = o.optJSONArray("banks") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            val total = optFloat(b, "total")
            banks += BankTrim(
                bank = b.optInt("bank", 1),
                step = TrimStep.of(b.optString("step")),
                stft = optFloat(b, "stft"),
                ltft = optFloat(b, "ltft"),
                total = total,
                samples = b.optInt("n", 0),
                severity = TrimSeverity.of(b.optString("sev")),
            )
        }
        val samples = ArrayList<TrimSample>()
        val sarr = o.optJSONArray("samples") ?: JSONArray()
        for (i in 0 until sarr.length()) {
            val s = sarr.optJSONObject(i) ?: continue
            samples += TrimSample(
                elapsedMs = s.optLong("t"),
                rpm = s.optDouble("rpm", 0.0).toFloat(),
                coolantC = optFloat(s, "coolant"),
                stft = optFloat(s, "stft"),
                ltft = optFloat(s, "ltft"),
                stftBank2 = optFloat(s, "stft2"),
                ltftBank2 = optFloat(s, "ltft2"),
                fuelStatus = optInt(s, "fs"),
                fuelStatusBank2 = optInt(s, "fs2"),
            )
        }
        return FuelTrimRecord(
            id = o.optString("id"),
            vin = o.optString("vin"),
            timestamp = o.optLong("ts"),
            verdict = FuelTrimVerdict.of(o.optString("verdict")),
            severity = TrimSeverity.of(o.optString("severity")),
            loopState = LoopState.of(o.optString("loop")),
            blockReason = TrimBlockReason.of(o.optString("block")),
            causes = (o.optJSONArray("causes") ?: JSONArray()).let { arr2 ->
                (0 until arr2.length()).mapNotNull { i -> TrimCauseId.of(arr2.optString(i)) }
            },
            dtcCount = if (o.isNull("dtcCount")) null else o.optInt("dtcCount"),
            dtcCodes = (o.optJSONArray("dtcCodes") ?: JSONArray()).let { arr2 ->
                (0 until arr2.length()).map { arr2.optString(it) }
            },
            coolantC = optFloat(o, "coolant"),
            banks = banks,
            samples = samples,
            phase = MeasurePhase.of(o.optString("phase")),
        )
    }

    private fun putFloat(o: JSONObject, key: String, value: Float?) {
        if (value == null) o.put(key, JSONObject.NULL) else o.put(key, value.toDouble())
    }

    /** قيمة عدد صحيح أو null (بلا رقم بديل). */
    private fun putInt(o: JSONObject, key: String, value: Int?) {
        if (value == null) o.put(key, JSONObject.NULL) else o.put(key, value)
    }

    /** يقرأ عدداً صحيحاً أو null إن لم يكن موجوداً أو كان null. */
    private fun optInt(o: JSONObject, key: String): Int? {
        if (!o.has(key) || o.isNull(key)) return null
        return o.optInt(key)
    }

    private fun optFloat(o: JSONObject, key: String): Float? {
        if (!o.has(key) || o.isNull(key)) return null
        return o.optDouble(key, Double.NaN).takeIf { !it.isNaN() }?.toFloat()
    }
}
