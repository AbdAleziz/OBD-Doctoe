package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ترقية مخطط ملف المستندات.
 *
 * الإصدار 0: عناصر على مستوى الجذر بلا حقل إصدار.
 * الإصدار 1: كائن فيه [StoreSchema.DOCUMENTS] و«items».
 */
object WorkDocumentMigrator {

    /** إصدار المخطط الذي يكتبه هذا الإصدار. */
    const val SCHEMA_VERSION = StoreSchema.DOCUMENTS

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
 * مخزن عروض الأسعار والفواتير: ملف واحد لكل المستندات.
 *
 * القراءة المتسامحة: مستند تالف يُتجاهل ولا يُسقط الباقي.
 */
class WorkDocumentStore(private val file: File) {

    /** كل المستندات (الأحدث أولاً). */
    @Synchronized
    fun list(): List<WorkDocument> {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        val out = ArrayList<WorkDocument>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.issuedAt ?: 0L }
        return out
    }

    /** مستندات سيارة معيّنة. */
    @Synchronized
    fun forVehicle(vin: String): List<WorkDocument> =
        list().filter { it.vin.equals(vin, ignoreCase = true) }

    /** يبحث عن مستند بمعرّفه. */
    @Synchronized
    fun find(id: String): WorkDocument? = list().firstOrNull { it.id == id }

    /** يحفظ مستنداً (يستبدل ما له نفس المعرّف). */
    @Synchronized
    fun save(doc: WorkDocument) {
        val arr = readRoot().optJSONArray("items") ?: JSONArray()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == doc.id) {
                arr.put(i, toJson(doc))
                replaced = true
                break
            }
        }
        if (!replaced) arr.put(toJson(doc))
        write(arr)
    }

    /** يحذف مستنداً (المستندات الصادرة لا تُحذف: القرار في [DocumentRules]). */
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

    /** يستبدل كل المستندات (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(list: List<WorkDocument>) {
        write(listToArray(list))
    }

    /** يدمج المستندات الواردة (المفتاح: المعرّف). يرجع عدد المضاف. */
    @Synchronized
    fun merge(list: List<WorkDocument>): Int {
        val merged = mergeList(list(), list)
        write(listToArray(merged.second))
        return merged.first
    }

    /** دمج نقي (بلا كتابة): يضيف المستندات التي لا وجود لها بالمعرّف نفسه. */
    fun mergeList(
        current: List<WorkDocument>,
        incoming: List<WorkDocument>,
    ): Pair<Int, List<WorkDocument>> {
        val all = current.toMutableList()
        val ids = all.map { it.id }.toHashSet()
        var added = 0
        incoming.forEach { d ->
            if (ids.add(d.id)) {
                all += d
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
            return WorkDocumentMigrator.migrate(legacy)
        }
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyRoot()
        return WorkDocumentMigrator.migrate(obj)
    }

    private fun emptyRoot(): JSONObject {
        val o = JSONObject()
        o.put("version", WorkDocumentMigrator.SCHEMA_VERSION)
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

    private fun listToArray(list: List<WorkDocument>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr
    }

    /** محتوى ملف المستندات كاملاً (نص JSON): يُستعمل في التصدير والكتابة الذرّية. */
    fun encodeAll(list: List<WorkDocument>): String {
        val o = emptyRoot()
        o.put("items", listToArray(list))
        return o.toString()
    }

    /** يفكّ محتوى ملف المستندات (مستند تالف يُتجاهل ولا يُسقط الباقي). */
    fun decodeAll(text: String): List<WorkDocument> {
        val asArray = runCatching { JSONArray(text) }.getOrNull()
        val root = if (asArray != null) {
            val legacy = JSONObject()
            legacy.put("version", 0)
            legacy.put("items", asArray)
            WorkDocumentMigrator.migrate(legacy)
        } else {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
            WorkDocumentMigrator.migrate(obj)
        }
        val arr = root.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<WorkDocument>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    // --------------------------------------------------------------- التحويل

    private fun toJson(d: WorkDocument): JSONObject {
        val o = JSONObject()
        o.put("id", d.id)
        o.put("type", d.type.key)
        o.put("status", d.status.key)
        if (d.number != null) o.put("number", d.number) else o.put("number", JSONObject.NULL)
        o.put("vin", d.vin)
        if (d.issuedAt != null) o.put("issuedAt", d.issuedAt) else o.put("issuedAt", JSONObject.NULL)
        o.put("customerName", d.customerName)
        o.put("customerPhone", d.customerPhone)
        o.put("plate", d.plate)
        o.put("vehicleTitle", d.vehicleTitle)
        o.put("mileageKm", d.mileageKm)
        o.put("currency", d.currency.key)
        val items = JSONArray()
        d.items.forEach { item ->
            val io = JSONObject()
            io.put("id", item.id)
            io.put("title", item.title)
            io.put("codes", JSONArray(item.codes))
            val lines = JSONArray()
            item.lines.forEach { line ->
                val lo = JSONObject()
                lo.put("id", line.id)
                lo.put("kind", line.kind.key)
                lo.put("description", line.description)
                lo.put("qty", line.qty)
                lo.put("unitPrice", line.unitPrice)
                lines.put(lo)
            }
            io.put("lines", lines)
            items.put(io)
        }
        o.put("items", items)
        o.put("discount", d.discount)
        o.put("notes", d.notes)
        if (d.validDays != null) o.put("validDays", d.validDays) else o.put("validDays", JSONObject.NULL)
        if (d.sourceQuoteId != null) o.put("sourceQuoteId", d.sourceQuoteId) else o.put("sourceQuoteId", JSONObject.NULL)
        if (d.paidAt != null) o.put("paidAt", d.paidAt) else o.put("paidAt", JSONObject.NULL)
        if (d.voidedAt != null) o.put("voidedAt", d.voidedAt) else o.put("voidedAt", JSONObject.NULL)
        o.put("voidReason", d.voidReason)
        return o
    }

    private fun parse(o: JSONObject): WorkDocument {
        val docId = o.optString("id")
        if (docId.isBlank()) throw IllegalArgumentException("document without id")
        val items = ArrayList<WorkItem>()
        val itemsArr = o.optJSONArray("items") ?: JSONArray()
        for (i in 0 until itemsArr.length()) {
            val io = itemsArr.optJSONObject(i) ?: continue
            val lines = ArrayList<WorkLine>()
            val linesArr = io.optJSONArray("lines") ?: JSONArray()
            for (j in 0 until linesArr.length()) {
                val lo = linesArr.optJSONObject(j) ?: continue
                lines += WorkLine(
                    id = lo.optString("id"),
                    kind = LineKind.of(lo.optString("kind")),
                    description = lo.optString("description"),
                    qty = lo.optInt("qty"),
                    unitPrice = lo.optLong("unitPrice"),
                )
            }
            val codes = ArrayList<String>()
            val codesArr = io.optJSONArray("codes") ?: JSONArray()
            for (j in 0 until codesArr.length()) codes += codesArr.optString(j)
            items += WorkItem(
                id = io.optString("id"),
                title = io.optString("title"),
                codes = codes,
                lines = lines,
            )
        }
        return WorkDocument(
            id = docId,
            type = WorkDocType.of(o.optString("type")),
            status = WorkDocStatus.of(o.optString("status")),
            number = if (o.isNull("number")) null else o.optString("number"),
            vin = o.optString("vin"),
            issuedAt = if (o.isNull("issuedAt")) null else o.optLong("issuedAt"),
            customerName = o.optString("customerName"),
            customerPhone = o.optString("customerPhone"),
            plate = o.optString("plate"),
            vehicleTitle = o.optString("vehicleTitle"),
            mileageKm = o.optLong("mileageKm"),
            currency = Currency.of(o.optString("currency")),
            items = items,
            discount = o.optLong("discount"),
            notes = o.optString("notes"),
            validDays = if (o.isNull("validDays")) null else o.optInt("validDays"),
            sourceQuoteId = if (o.isNull("sourceQuoteId")) null else o.optString("sourceQuoteId"),
            paidAt = if (o.isNull("paidAt")) null else o.optLong("paidAt"),
            voidedAt = if (o.isNull("voidedAt")) null else o.optLong("voidedAt"),
            voidReason = o.optString("voidReason"),
        )
    }
}
