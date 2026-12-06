package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * سجل الأعطال: لقطات محفوظة لكل مسح (وقبل التصفير وبعده) مع التاريخ والسيارة.
 *
 * الملف قائمة JSON واحدة: السجل صغير الحجم (أكواد لا قراءات) فإعادة كتابته كاملة
 * أبسط وأأمن من إدارة ملف سجل مضاف إليه.
 */
class FaultLogStore(private val file: File, private val maxEntries: Int = 400) {

    @Synchronized
    fun list(): List<FaultSnapshot> {
        val arr = read()
        val out = ArrayList<FaultSnapshot>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.timestamp }
        return out
    }

    /** يضيف لقطة. اللقطات المكررة (نفس النوع ونفس الأكواد خلال دقيقتين) تُتجاهل. */
    @Synchronized
    fun append(snapshot: FaultSnapshot): Boolean {
        val arr = read()
        val newest = list()
        val dup = newest.firstOrNull {
            it.kind == snapshot.kind &&
                it.vin == snapshot.vin &&
                it.codeSet == snapshot.codeSet &&
                snapshot.timestamp - it.timestamp < DUPLICATE_WINDOW_MS
        }
        if (dup != null) return false
        arr.put(toJson(snapshot))
        trim(arr)
        write(arr)
        return true
    }

    @Synchronized
    fun delete(id: String) {
        val arr = read()
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) kept.put(o)
        }
        write(kept)
    }

    @Synchronized
    fun clear() = write(JSONArray())

    private fun trim(arr: JSONArray) {
        while (arr.length() > maxEntries) arr.remove(0)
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

    private fun toJson(s: FaultSnapshot): JSONObject {
        val o = JSONObject()
        o.put("id", s.id)
        o.put("vin", s.vin)
        o.put("title", s.carTitle)
        o.put("timestamp", s.timestamp)
        o.put("kind", s.kind.key)
        o.put("mil", s.mil)
        val codes = JSONArray()
        s.codes.forEach {
            val c = JSONObject()
            c.put("code", it.code)
            c.put("pending", it.pending)
            c.put("permanent", it.permanent)
            codes.put(c)
        }
        o.put("codes", codes)
        if (s.distanceSinceClear != null) o.put("dist", s.distanceSinceClear.toDouble())
        if (s.runtimeSinceClear != null) o.put("runtime", s.runtimeSinceClear.toDouble())
        return o
    }

    private fun parse(o: JSONObject): FaultSnapshot {
        val codes = ArrayList<FaultCode>()
        val arr = o.optJSONArray("codes") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            codes += FaultCode(
                code = c.optString("code"),
                pending = c.optBoolean("pending"),
                permanent = c.optBoolean("permanent"),
            )
        }
        return FaultSnapshot(
            id = o.optString("id"),
            vin = o.optString("vin"),
            carTitle = o.optString("title"),
            timestamp = o.optLong("timestamp"),
            kind = SnapshotKind.of(o.optString("kind")),
            mil = o.optBoolean("mil"),
            codes = codes,
            distanceSinceClear = if (o.has("dist")) o.optDouble("dist").toFloat() else null,
            runtimeSinceClear = if (o.has("runtime")) o.optDouble("runtime").toFloat() else null,
        )
    }

    companion object {
        /** نافذة اعتبار اللقطتين المتطابقتين لقطة واحدة (مللي ثانية). */
        const val DUPLICATE_WINDOW_MS = 120_000L
    }
}
