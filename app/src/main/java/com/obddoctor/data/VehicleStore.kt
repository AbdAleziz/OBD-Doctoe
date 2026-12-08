package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ملفات السيارات: لكل سيارة (من رقم الهيكل VIN) سجل خاص يحفظ أول وآخر ظهور،
 * واسمها المخصص، وإعداداتها (ترتيب شاشة الحالة والحساسات المختارة والوحدات)،
 * وبيانات زبونها وأمر العمل (المرحلة واللوحة والمسافة والملاحظات والأعمال المنجزة).
 *
 * الملفات كلها داخل ذاكرة التطبيق الخاصة، ولا تُرسل لأي جهة.
 */
class VehicleStore(private val file: File) {

    @Synchronized
    fun list(): List<VehicleProfile> {
        val arr = read()
        val out = ArrayList<VehicleProfile>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        out.sortByDescending { it.lastSeen }
        return out
    }

    @Synchronized
    fun find(vin: String): VehicleProfile? {
        val key = normalize(vin)
        if (key.isEmpty()) return null
        return list().firstOrNull { normalize(it.vin) == key }
    }

    /** ينشئ ملف السيارة أو يحدّثه، مع الحفاظ على الاسم المخصص والتاريخ الأول. */
    @Synchronized
    fun upsert(profile: VehicleProfile): VehicleProfile {
        val key = normalize(profile.vin)
        if (key.isEmpty()) return profile
        val all = list().toMutableList()
        val idx = all.indexOfFirst { normalize(it.vin) == key }
        val merged = if (idx >= 0) {
            val old = all[idx]
            profile.copy(
                nickname = profile.nickname.ifBlank { old.nickname },
                firstSeen = if (old.firstSeen > 0) old.firstSeen else profile.firstSeen,
                dashLayout = profile.dashLayout.ifBlank { old.dashLayout },
                sensors = profile.sensors.ifBlank { old.sensors },
                units = profile.units.ifBlank { old.units },
                thresholds = profile.thresholds.ifBlank { old.thresholds },
                // بيانات الزبون وأمر العمل لا يغيّرها إلا [updateJob]: القراءة من السيارة لا تمسحها
                customerName = old.customerName,
                customerPhone = old.customerPhone,
                plate = old.plate,
                mileageKm = old.mileageKm,
                jobStatus = old.jobStatus,
                techNotes = old.techNotes,
                workDone = old.workDone,
                jobUpdatedAt = old.jobUpdatedAt,
            )
        } else profile
        if (idx >= 0) all[idx] = merged else all += merged
        write(all)
        return merged
    }

    /** يضبط الاسم المخصص مباشرة (يقبل الفارغ لمسحه، بخلاف [upsert] الذي يحتفظ بالاسم القديم). */
    @Synchronized
    fun rename(vin: String, nickname: String) {
        val key = normalize(vin)
        val all = list().toMutableList()
        val idx = all.indexOfFirst { normalize(it.vin) == key }
        if (idx < 0) return
        all[idx] = all[idx].copy(nickname = nickname)
        write(all)
    }

    /**
     * يضبط بيانات الزبون وأمر العمل لسيارة موجودة (النصوص تُنظَّف وتُقصّ هنا).
     * يرجع الملف بعد التحديث، أو null إن لم تكن السيارة موجودة.
     */
    @Synchronized
    fun updateJob(
        vin: String,
        customerName: String,
        customerPhone: String,
        plate: String,
        mileageKm: Long,
        status: JobStatus,
        techNotes: String,
        workDone: String,
        now: Long,
    ): VehicleProfile? {
        val key = normalize(vin)
        val all = list().toMutableList()
        val idx = all.indexOfFirst { normalize(it.vin) == key }
        if (idx < 0) return null
        val updated = all[idx].copy(
            customerName = Fields.line(customerName, Fields.MAX_NAME),
            customerPhone = Fields.phone(customerPhone),
            plate = Fields.line(plate, Fields.MAX_PLATE),
            mileageKm = mileageKm.coerceAtLeast(0L),
            jobStatus = status,
            techNotes = Fields.multiline(techNotes, Fields.MAX_NOTES),
            workDone = Fields.multiline(workDone, Fields.MAX_NOTES),
            jobUpdatedAt = now,
        )
        all[idx] = updated
        write(all)
        return updated
    }

    /**
     * الصيغة القديمة من [updateJob] (بلا لوحة ولا مسافة): تبقى تعمل
     * كما هي فلا تكسر الاستدعاءات القديمة ولا الملفات المحفوظة.
     */
    @Synchronized
    fun updateJob(
        vin: String,
        customerName: String,
        customerPhone: String,
        status: JobStatus,
        techNotes: String,
        workDone: String,
        now: Long,
    ): VehicleProfile? = updateJob(
        vin, customerName, customerPhone, "", 0L, status, techNotes, workDone, now,
    )

    /**
     * يضيف سيارة يدوياً (لسيارات قديمة لا تعطي VIN). المعرّف يبدأ بـ [MANUAL_PREFIX] ولا يُعدّ VIN صالحاً.
     * يرجع null إن كان الاسم فارغاً.
     */
    @Synchronized
    fun addManual(title: String, now: Long): VehicleProfile? {
        val name = Fields.line(title, Fields.MAX_NAME)
        if (name.isEmpty()) return null
        val id = MANUAL_PREFIX + java.util.UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
        val profile = VehicleProfile(vin = id, title = name, firstSeen = now, lastSeen = now)
        write(list() + profile)
        return profile
    }

    @Synchronized
    fun delete(vin: String) {
        val key = normalize(vin)
        write(list().filter { normalize(it.vin) != key })
    }

    /** يستبدل كل الملفات المحفوظة (استيراد نسخة: «استبدال الكل»). */
    @Synchronized
    fun replaceAll(list: List<VehicleProfile>) = write(list)

    /** يدمج الملفات الواردة مع الموجود (المفتاح: رقم الهيكل). */
    @Synchronized
    fun merge(list: List<VehicleProfile>): Int {
        val merged = mergeList(list(), list)
        write(merged.second)
        return merged.first
    }

    /**
     * دمج نقي (بلا كتابة): يجمع الحالي مع الوارد بلا مسح ما هو محفوظ عندنا.
     * يرجع (عدد المضاف، القائمة النهائية).
     */
    fun mergeList(
        current: List<VehicleProfile>,
        incoming: List<VehicleProfile>,
    ): Pair<Int, List<VehicleProfile>> {
        val all = current.toMutableList()
        var added = 0
        incoming.forEach { p ->
            val idx = all.indexOfFirst { normalize(it.vin) == normalize(p.vin) }
            if (idx < 0) {
                all += p
                added++
            } else {
                // الدمج لا يمسح ما هو محفوظ عندنا: الحقول الفارغة في الملف الوارد تُبقي قيمنا
                val old = all[idx]
                all[idx] = p.copy(
                    nickname = p.nickname.ifBlank { old.nickname },
                    dashLayout = p.dashLayout.ifBlank { old.dashLayout },
                    sensors = p.sensors.ifBlank { old.sensors },
                    units = p.units.ifBlank { old.units },
                    thresholds = p.thresholds.ifBlank { old.thresholds },
                    customerName = p.customerName.ifBlank { old.customerName },
                    customerPhone = p.customerPhone.ifBlank { old.customerPhone },
                    plate = p.plate.ifBlank { old.plate },
                    mileageKm = if (p.mileageKm > 0) p.mileageKm else old.mileageKm,
                    techNotes = p.techNotes.ifBlank { old.techNotes },
                    workDone = p.workDone.ifBlank { old.workDone },
                    firstSeen = if (old.firstSeen > 0) old.firstSeen else p.firstSeen,
                    lastSeen = maxOf(old.lastSeen, p.lastSeen),
                )
            }
        }
        return added to all
    }

    private fun read(): JSONArray {
        if (!file.exists()) return JSONArray()
        return runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }
    }

    private fun write(list: List<VehicleProfile>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(encodeAll(list), Charsets.UTF_8)
        }
    }

    /** محتوى ملف السيارات كاملاً: يُستعمل في التصدير وفي الكتابة الذرّية. */
    fun encodeAll(list: List<VehicleProfile>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr.toString()
    }

    /** يفكّ محتوى ملف السيارات (ملف تالف يُتجاهل ولا يُسقط الباقي). */
    fun decodeAll(text: String): List<VehicleProfile> {
        val arr = runCatching { JSONArray(text) }.getOrElse { return emptyList() }
        val out = ArrayList<VehicleProfile>(arr.length())
        for (i in 0 until arr.length()) {
            runCatching { parse(arr.getJSONObject(i)) }.getOrNull()?.let { out += it }
        }
        return out
    }

    private fun toJson(p: VehicleProfile): JSONObject {
        val o = JSONObject()
        o.put("vin", p.vin)
        o.put("title", p.title)
        o.put("nickname", p.nickname)
        o.put("firstSeen", p.firstSeen)
        o.put("lastSeen", p.lastSeen)
        o.put("dash", p.dashLayout)
        o.put("sensors", p.sensors)
        o.put("units", p.units)
        o.put("thresholds", p.thresholds)
        o.put("customer", p.customerName)
        o.put("phone", p.customerPhone)
        o.put("plate", p.plate)
        o.put("mileage", p.mileageKm)
        o.put("job", p.jobStatus.key)
        o.put("notes", p.techNotes)
        o.put("work", p.workDone)
        o.put("jobAt", p.jobUpdatedAt)
        return o
    }

    private fun parse(o: JSONObject): VehicleProfile = VehicleProfile(
        vin = o.optString("vin"),
        title = o.optString("title"),
        nickname = o.optString("nickname"),
        firstSeen = o.optLong("firstSeen"),
        lastSeen = o.optLong("lastSeen"),
        dashLayout = o.optString("dash"),
        sensors = o.optString("sensors"),
        units = o.optString("units"),
        thresholds = o.optString("thresholds"),
        customerName = o.optString("customer"),
        customerPhone = o.optString("phone"),
        plate = o.optString("plate"),
        mileageKm = o.optLong("mileage"),
        jobStatus = JobStatus.of(o.optString("job")),
        techNotes = o.optString("notes"),
        workDone = o.optString("work"),
        jobUpdatedAt = o.optLong("jobAt"),
    )

    companion object {
        /** VIN صالح فقط: ما عداه لا يستحق ملفاً خاصاً. */
        fun isTrackable(vin: String): Boolean =
            vin.length == 17 && vin.all { it in "ABCDEFGHJKLMNPRSTUVWXYZ0123456789" }

        fun normalize(vin: String): String = vin.trim().uppercase()

        /** بادئة معرّف السيارة المضافة يدوياً (بلا VIN). */
        const val MANUAL_PREFIX = "MANUAL-"

        fun isManual(vin: String): Boolean = vin.startsWith(MANUAL_PREFIX)
    }
}
