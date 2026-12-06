package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ملفات السيارات: لكل سيارة (من رقم الهيكل VIN) سجل خاص يحفظ أول وآخر ظهور،
 * واسمها المخصص، وإعداداتها (ترتيب شاشة الحالة والحساسات المختارة والوحدات).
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

    @Synchronized
    fun delete(vin: String) {
        val key = normalize(vin)
        write(list().filter { normalize(it.vin) != key })
    }

    private fun read(): JSONArray {
        if (!file.exists()) return JSONArray()
        return runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }
    }

    private fun write(list: List<VehicleProfile>) {
        runCatching {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            list.forEach { arr.put(toJson(it)) }
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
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
    )

    companion object {
        /** VIN صالح فقط: ما عداه لا يستحق ملفاً خاصاً. */
        fun isTrackable(vin: String): Boolean =
            vin.length == 17 && vin.all { it in "ABCDEFGHJKLMNPRSTUVWXYZ0123456789" }

        fun normalize(vin: String): String = vin.trim().uppercase()
    }
}
