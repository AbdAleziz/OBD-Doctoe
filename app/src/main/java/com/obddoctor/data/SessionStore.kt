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

    companion object {
        /**
         * معرّف الجلسة المقبول: أحرف لاتينية وأرقام وشرطتان فقط، من 1 إلى 100 حرف.
         *
         * المعرّف يدخل في اسم ملف (`<id>.json` و`<id>.csv`)، ونسخة احتياطية مصنوعة يدوياً
         * قد تضع فيه `../` أو مساراً مطلقاً فتكتب خارج مجلد الجلسات. المعرّفات التي يولّدها
         * التطبيق (`log_<رقم>_<hex>`) تطابق هذا النمط.
         */
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,100}")

        fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)
    }

    fun dir(): File = root.apply { mkdirs() }

    private fun metaFile(id: String): File {
        require(isValidId(id)) { "invalid session id" }
        return File(dir(), id + ".json")
    }

    fun csvFile(id: String): File {
        require(isValidId(id)) { "invalid session id" }
        return File(dir(), id + ".csv")
    }

    /** مثل [csvFile] لكن يرجع null بدل أن يرمي إن كان المعرّف غير مقبول (للواجهة). */
    fun csvFileOrNull(id: String): File? =
        if (isValidId(id)) File(dir(), id + ".csv") else null

    /** يحفظ بيانات الجلسة الوصفية (يكتب فوق الموجود بالمعرف نفسه). */
    fun save(session: LogSession) {
        dir()
        runCatching { metaFile(session.id).writeText(encode(session), Charsets.UTF_8) }
    }

    /** محتوى ملف بيانات الجلسة (نص JSON): يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encode(session: LogSession): String {
        val o = JSONObject()
        o.put("id", session.id)
        o.put("vin", session.vin)
        o.put("title", session.carTitle)
        o.put("startedAt", session.startedAt)
        o.put("endedAt", session.endedAt)
        o.put("pids", JSONArray(session.pids))
        o.put("samples", session.sampleCount)
        o.put("note", session.note)
        return o.toString()
    }

    /** كل الجلسات المحفوظة، الأحدث أولاً. الملفات التالفة تُتجاهل ولا تُسقط الباقي. */
    fun list(): List<LogSession> {
        val files = dir().listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        val out = ArrayList<LogSession>(files.size)
        for (f in files) {
            val s = runCatching { decode(f.readText(Charsets.UTF_8)) }.getOrNull()
            if (s != null) out += s
        }
        out.sortByDescending { it.startedAt }
        return out
    }

    fun load(id: String): LogSession? {
        if (!isValidId(id)) return null
        val f = metaFile(id)
        if (!f.exists()) return null
        return runCatching { decode(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    /** يحذف الجلسة وملف CSV المرافق لها. */
    fun delete(id: String) {
        if (!isValidId(id)) return
        runCatching { metaFile(id).delete() }
        runCatching { csvFile(id).delete() }
    }

    /**
     * يفكّ محتوى ملف بيانات الجلسة.
     *
     * يرمي [IllegalArgumentException] إن كان المعرّف غير مقبول ([isValidId])؛ ومن يستدعيها
     * (القائمة والاستيراد) يتجاهل الجلسة المعطوبة ولا يُسقط الباقي.
     */
    fun decode(text: String): LogSession {
        val o = JSONObject(text)
        val id = o.optString("id")
        require(isValidId(id)) { "invalid session id" }
        val pids = ArrayList<String>()
        val arr = o.optJSONArray("pids") ?: JSONArray()
        for (i in 0 until arr.length()) pids += arr.optString(i)
        return LogSession(
            id = id,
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
