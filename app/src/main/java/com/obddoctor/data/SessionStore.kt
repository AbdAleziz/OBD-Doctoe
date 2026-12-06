package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تخزين جلسات التسجيل: بيانات وصفية بصيغة JSON لكل جلسة، مع ملف CSV يحوي القراءات.
 *
 * الصيغة مرتّبة عمداً: CSV للأدوات (فتحه في Excel أو مشاركته)، وJSON لتفاصيل الجلسة
 * (السيارة، الحساسات، عدد العيّنات) ولإعادة رسم المخطط من داخل التطبيق.
 */
class SessionStore(private val root: File) {

    fun dir(): File = root.apply { mkdirs() }

    private fun metaFile(id: String) = File(dir(), id + ".json")
    fun csvFile(id: String) = File(dir(), id + ".csv")

    /** يحفظ بيانات الجلسة الوصفية (يكتب فوق الموجود بالمعرف نفسه). */
    fun save(session: LogSession) {
        dir()
        val o = JSONObject()
        o.put("id", session.id)
        o.put("vin", session.vin)
        o.put("title", session.carTitle)
        o.put("startedAt", session.startedAt)
        o.put("endedAt", session.endedAt)
        o.put("pids", JSONArray(session.pids))
        o.put("samples", session.sampleCount)
        o.put("note", session.note)
        runCatching { metaFile(session.id).writeText(o.toString(), Charsets.UTF_8) }
    }

    /** كل الجلسات المحفوظة، الأحدث أولاً. الملفات التالفة تُتجاهل ولا تُسقط الباقي. */
    fun list(): List<LogSession> {
        val files = dir().listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        val out = ArrayList<LogSession>(files.size)
        for (f in files) {
            val s = runCatching { parse(f.readText(Charsets.UTF_8)) }.getOrNull()
            if (s != null) out += s
        }
        out.sortByDescending { it.startedAt }
        return out
    }

    fun load(id: String): LogSession? {
        val f = metaFile(id)
        if (!f.exists()) return null
        return runCatching { parse(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    /** يحذف الجلسة وملف CSV المرافق لها. */
    fun delete(id: String) {
        runCatching { metaFile(id).delete() }
        runCatching { csvFile(id).delete() }
    }

    private fun parse(text: String): LogSession {
        val o = JSONObject(text)
        val pids = ArrayList<String>()
        val arr = o.optJSONArray("pids") ?: JSONArray()
        for (i in 0 until arr.length()) pids += arr.optString(i)
        return LogSession(
            id = o.optString("id"),
            vin = o.optString("vin"),
            carTitle = o.optString("title"),
            startedAt = o.optLong("startedAt"),
            endedAt = o.optLong("endedAt"),
            pids = pids,
            sampleCount = o.optInt("samples"),
            note = o.optString("note"),
        )
    }
}
