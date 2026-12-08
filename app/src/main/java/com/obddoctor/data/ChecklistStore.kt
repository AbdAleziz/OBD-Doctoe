package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * قوائم الفحص: قوالب قابلة للتعديل من قبل الورشة + نتائج التشغيل لكل سيارة.
 *
 * ملفان منفصلان: القوالب (نصوص البنود) وو النتائج (ما جاوبه الفني).
 * [defaults] يوفّر البنود الافتراضية: تأتي من الموارد (عربية) لا من الشيفرة.
 */
class ChecklistStore(
    private val templatesFile: File,
    private val runsFile: File,
    private val defaults: (ChecklistTemplate) -> List<ChecklistItem>,
) {

    // ------------------------------------------------------------- القوالب

    /** بنود قالب معيّن: المُعدّلة إن وُجدت، وإلا الافتراضية. */
    @Synchronized
    fun templateItems(template: ChecklistTemplate): List<ChecklistItem> {
        val arr = readTemplates().optJSONArray(template.key)
        if (arr == null) return defaults(template).sortedBy { it.order }
        val out = ArrayList<ChecklistItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = Fields.line(o.optString("text"), Fields.MAX_NOTES)
            if (text.isEmpty()) continue
            out += ChecklistItem(o.optString("id"), text, out.size)
        }
        if (out.isEmpty()) return defaults(template).sortedBy { it.order }
        return out
    }

    /** يحفظ بنود قالب بعد تنظيف النصوص (ترتيب الحفظ هو ترتيب العرض). */
    @Synchronized
    fun saveTemplate(template: ChecklistTemplate, items: List<ChecklistItem>) {
        val all = readTemplates()
        val arr = JSONArray()
        items.forEach { item ->
            val o = JSONObject()
            o.put("id", item.id)
            o.put("text", Fields.line(item.text, Fields.MAX_NOTES))
            o.put("order", arr.length())
            arr.put(o)
        }
        all.put(template.key, arr)
        writeTemplates(all)
    }

    /** يرجّع القالب إلى بنوده الافتراضية. */
    @Synchronized
    fun resetTemplate(template: ChecklistTemplate) {
        val all = readTemplates()
        all.remove(template.key)
        writeTemplates(all)
    }

    // ------------------------------------------------------------ النتائج

    /** كل التشغيلات (الأحدث أولاً). */
    @Synchronized
    fun allRuns(): List<ChecklistRun> {
        val arr = readRuns()
        val out = ArrayList<ChecklistRun>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parseRun(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.timestamp }
        return out
    }

    /** تشغيلات سيارة معيّنة. */
    @Synchronized
    fun runs(vin: String): List<ChecklistRun> =
        allRuns().filter { it.vin.equals(vin, ignoreCase = true) }

    /** أحدث تشغيل لسيارة ولقالب معيّن. */
    @Synchronized
    fun latestRun(vin: String, template: ChecklistTemplate): ChecklistRun? =
        runs(vin).firstOrNull { it.template == template }

    /** يحفظ تشغيلاً (يستبدل ما له نفس المعرّف). */
    @Synchronized
    fun saveRun(run: ChecklistRun) {
        val arr = readRuns()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == run.id) {
                arr.put(i, toJson(run))
                replaced = true
                break
            }
        }
        if (!replaced) arr.put(toJson(run))
        writeRuns(arr)
    }

    /** يستبدل كل التشغيلات (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAllRuns(list: List<ChecklistRun>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        writeRuns(arr)
    }

    /** يدمج التشغيلات الواردة (المفتاح: المعرّف). يرجع عدد المضاف. */
    @Synchronized
    fun mergeRuns(list: List<ChecklistRun>): Int {
        val merged = mergeRunsList(allRuns(), list)
        writeRuns(JSONArray().also { arr -> merged.second.forEach { arr.put(toJson(it)) } })
        return merged.first
    }

    /** دمج نقي (بلا كتابة): يضيف التشغيلات التي لا وجود لها بالمعرّف نفسه. */
    fun mergeRunsList(
        current: List<ChecklistRun>,
        incoming: List<ChecklistRun>,
    ): Pair<Int, List<ChecklistRun>> {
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

    // ----------------------------------------------------------- الملفات

    private fun readTemplates(): JSONObject {
        if (!templatesFile.exists()) return JSONObject()
        return runCatching { JSONObject(templatesFile.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
    }

    private fun writeTemplates(o: JSONObject) {
        runCatching {
            templatesFile.parentFile?.mkdirs()
            templatesFile.writeText(o.toString(), Charsets.UTF_8)
        }
    }

    private fun readRuns(): JSONArray {
        if (!runsFile.exists()) return JSONArray()
        return runCatching { JSONArray(runsFile.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }
    }

    private fun writeRuns(arr: JSONArray) {
        runCatching {
            runsFile.parentFile?.mkdirs()
            runsFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    /** محتوى ملف القوالب (نص JSON): يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encodeTemplates(templates: Map<ChecklistTemplate, List<ChecklistItem>>): String {
        val o = JSONObject()
        templates.forEach { (template, items) ->
            val arr = JSONArray()
            items.forEach { item ->
                val c = JSONObject()
                c.put("id", item.id)
                c.put("text", item.text)
                c.put("order", arr.length())
                arr.put(c)
            }
            o.put(template.key, arr)
        }
        return o.toString()
    }

    /** يفكّ محتوى ملف القوالب. القوالب الفارغة تُتجاهل (تُستخدم الافتراضية). */
    fun decodeTemplates(text: String): Map<ChecklistTemplate, List<ChecklistItem>> {
        val o = runCatching { JSONObject(text) }.getOrElse { return emptyMap() }
        val out = LinkedHashMap<ChecklistTemplate, List<ChecklistItem>>()
        ChecklistTemplate.entries.forEach { template ->
            val arr = o.optJSONArray(template.key) ?: return@forEach
            val items = ArrayList<ChecklistItem>()
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val label = Fields.line(c.optString("text"), Fields.MAX_NOTES)
                if (label.isEmpty()) continue
                items += ChecklistItem(c.optString("id"), label, items.size)
            }
            if (items.isNotEmpty()) out[template] = items
        }
        return out
    }

    /** محتوى ملف النتائج (نص JSON). */
    fun encodeRuns(list: List<ChecklistRun>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr.toString()
    }

    /** يفكّ محتوى ملف النتائج. */
    fun decodeRuns(text: String): List<ChecklistRun> {
        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<ChecklistRun>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parseRun(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    private fun toJson(r: ChecklistRun): JSONObject {
        val o = JSONObject()
        o.put("id", r.id)
        o.put("vin", r.vin)
        o.put("template", r.template.key)
        o.put("timestamp", r.timestamp)
        o.put("tech", r.techName)
        val entries = JSONArray()
        r.entries.forEach { e ->
            val c = JSONObject()
            c.put("item", e.itemId)
            c.put("status", e.status.key)
            c.put("note", e.note)
            entries.put(c)
        }
        o.put("entries", entries)
        return o
    }

    private fun parseRun(o: JSONObject): ChecklistRun {
        val entries = ArrayList<ChecklistEntry>()
        val arr = o.optJSONArray("entries") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            entries += ChecklistEntry(
                itemId = c.optString("item"),
                status = ChecklistStatus.of(c.optString("status")),
                note = Fields.line(c.optString("note"), Fields.MAX_NOTES),
            )
        }
        return ChecklistRun(
            id = o.optString("id"),
            vin = o.optString("vin"),
            template = ChecklistTemplate.of(o.optString("template")),
            timestamp = o.optLong("timestamp"),
            entries = entries,
            techName = Fields.line(o.optString("tech"), Fields.MAX_NAME),
        )
    }
}
