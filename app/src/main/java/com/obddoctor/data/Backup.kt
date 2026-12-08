package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** معرّف صيغة ملف النسخة: يمنع فتح أي ملف آخر بالخطأ. */
const val BACKUP_FORMAT = "obddoctor-backup"

/** إصدار بنية الملف نفسه (يرتفع إذا تغيّر شكل الترويسة). */
const val BACKUP_FORMAT_VERSION = 1

/** إصدار مخطط البيانات: كل قسم جديد أو حقل جديد يرفعه. */
const val BACKUP_SCHEMA_VERSION = 5

/** أعلى إصدار مخطط يقرأه هذا الإصدار من التطبيق. */
const val BACKUP_MAX_SCHEMA = BACKUP_SCHEMA_VERSION

/** كيف تُطبَّق بيانات النسخة على الموجود في الجهاز. */
enum class ImportMode {
    /** دمج: نضيف الجديد ونُبقي الموجود (عند التعارض تبقى قيمة الجهاز). */
    MERGE,

    /** استبدال الكل: محتوى الملف يصبح كل ما في التطبيق. */
    REPLACE,
}

/** سبب رفض ملف النسخة (يُعرض بالعربية في الواجهة). */
enum class BackupProblem {
    NOT_JSON,
    WRONG_FORMAT,
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_SCHEMA,
    MISSING_PAYLOAD,
    CHECKSUM_MISMATCH,
    WRONG_PASSWORD,
    CORRUPT,
}

/** نتيجة فحص ملف نسخة: إمّا صالح وإمّا مرفوض بسبب معلوم. */
sealed class BackupCheck {
    class Valid(
        val payload: JSONObject,
        val schemaVersion: Int,
        val appVersion: String,
        val exportedAt: Long,
    ) : BackupCheck()

    class Invalid(val problem: BackupProblem, val detail: String = "") : BackupCheck()
}

/** نتيجة الاستيراد بعد التطبيق. */
sealed class ImportOutcome {
    class Done(
        val mode: ImportMode,
        val added: Int,
        val replaced: Int,
        val settings: BackupSettings?,
    ) : ImportOutcome()

    class Failed(val problem: BackupProblem, val detail: String = "") : ImportOutcome()
}

/**
 * إعدادات التطبيق التي تُحفظ ضمن النسخة (الوحدات والحدود والتنبيهات وشاشة الحالة).
 * تُخزَّن بنفس صيغة التطبيق (نصّ مضغوط) فتبقى متوافقة مع الإصدارات.
 */
data class BackupSettings(
    val units: String = "",
    val thresholds: String = "",
    val alertsEnabled: Boolean = true,
    val alertSound: Boolean = true,
    val alertVibrate: Boolean = true,
    val wifiHost: String = "",
    val wifiPort: String = "",
    val dashLayout: String = "",
    val sensors: String = "",
)

/** بصمة SHA-256 للنص (ستّة عشرية). */
fun sha256Hex(text: String): String {
    val md = MessageDigest.getInstance("SHA-256")
    val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
    val out = StringBuilder(bytes.size * 2)
    bytes.forEach { out.append("%02x".format(it)) }
    return out.toString()
}

/**
 * نص JSON قانوني (ترتيب المفاتيح ثابت) لحساب بصمة قابلة للتكرار.
 * لولا ذلك لاختلفت البصمة بين نسختين من الملف نفسه، فيُحسب الملف التالف.
 */
fun canonicalJson(o: JSONObject): String {
    val sb = StringBuilder()
    canonicalObject(o, sb)
    return sb.toString()
}

private fun canonicalObject(o: JSONObject, sb: StringBuilder) {
    sb.append('{')
    val keys = ArrayList<String>()
    for (k in o.keys()) keys += k
    keys.sort()
    keys.forEachIndexed { i, k ->
        if (i > 0) sb.append(',')
        sb.append(JSONObject.quote(k)).append(':')
        canonicalValue(o.opt(k), sb)
    }
    sb.append('}')
}

private fun canonicalValue(v: Any?, sb: StringBuilder) {
    when (v) {
        null -> sb.append("null")
        is JSONObject -> canonicalObject(v, sb)
        is JSONArray -> {
            sb.append('[')
            for (i in 0 until v.length()) {
                if (i > 0) sb.append(',')
                canonicalValue(v.opt(i), sb)
            }
            sb.append(']')
        }
        is Number -> sb.append(v.toString())
        is Boolean -> sb.append(v.toString())
        else -> sb.append(JSONObject.quote(v.toString()))
    }
}

/**
 * يبني مستند النسخة (غير مشفّر) من حمولة البيانات.
 * البصمة تُحسب على الحمولة بترتيب ثابت فأي تعديل عليها يُكتشف عند الاستيراد.
 */
fun buildBackupDocument(payload: JSONObject, appVersion: String, exportedAt: Long): JSONObject {
    val doc = JSONObject()
    doc.put("format", BACKUP_FORMAT)
    doc.put("formatVersion", BACKUP_FORMAT_VERSION)
    doc.put("encrypted", false)
    doc.put("schemaVersion", BACKUP_SCHEMA_VERSION)
    doc.put("appVersion", appVersion)
    doc.put("exportedAt", exportedAt)
    doc.put("payload", payload)
    doc.put("checksum", "sha256:" + sha256Hex(canonicalJson(payload)))
    return doc
}

/**
 * فحص ملف نسخة: الصيغة، الإصدار، والبصمة — كل ذلك قبل لمس أي بيانات.
 * الملف المشفّر يُفتح بكلمة المرور أولاً ثم يُفحص كملف عادي.
 */
fun checkBackupDocument(text: String, password: String?): BackupCheck {
    val root = runCatching { JSONObject(text) }.getOrElse {
        return BackupCheck.Invalid(BackupProblem.NOT_JSON)
    }
    if (root.optString("format") != BACKUP_FORMAT) {
        return BackupCheck.Invalid(BackupProblem.WRONG_FORMAT)
    }
    if (root.optInt("formatVersion", -1) != BACKUP_FORMAT_VERSION) {
        return BackupCheck.Invalid(BackupProblem.UNSUPPORTED_FORMAT)
    }
    val plain = if (root.optBoolean("encrypted")) {
        val pw = password ?: return BackupCheck.Invalid(BackupProblem.WRONG_PASSWORD)
        val decrypted = BackupCrypto.decrypt(root, pw)
            ?: return BackupCheck.Invalid(BackupProblem.WRONG_PASSWORD)
        decrypted
    } else {
        text
    }
    val doc = runCatching { JSONObject(plain) }.getOrElse {
        return BackupCheck.Invalid(BackupProblem.CORRUPT)
    }
    val payload = doc.optJSONObject("payload")
        ?: return BackupCheck.Invalid(BackupProblem.MISSING_PAYLOAD)
    val expected = doc.optString("checksum")
    val actual = "sha256:" + sha256Hex(canonicalJson(payload))
    if (expected.isNotBlank() && expected != actual) {
        return BackupCheck.Invalid(BackupProblem.CHECKSUM_MISMATCH, actual)
    }
    val schema = doc.optInt("schemaVersion", 0)
    if (schema > BACKUP_MAX_SCHEMA) {
        return BackupCheck.Invalid(BackupProblem.UNSUPPORTED_SCHEMA, schema.toString())
    }
    return BackupCheck.Valid(
        payload = payload,
        schemaVersion = schema,
        appVersion = doc.optString("appVersion"),
        exportedAt = doc.optLong("exportedAt"),
    )
}

/**
 * ترقية حمولة من إصدار مخطط أقدم إلى الإصدار الحالي.
 * الترقية تتم قبل أي كتابة على القرص، فلا تُلمس البيانات القديمة إن فشل شيء.
 */
object BackupMigrator {

    /** يرقّي الحمولة خطوة خطوة حتى [BACKUP_SCHEMA_VERSION]. */
    fun migrate(payload: JSONObject, fromSchema: Int): JSONObject {
        var current = JSONObject(payload.toString())
        var version = fromSchema
        while (version < BACKUP_SCHEMA_VERSION) {
            val next = when (version) {
                1 -> migrate1to2(current)
                2 -> migrate2to3(current)
                3 -> migrate3to4(current)
                4 -> migrate4to5(current)
                else -> current
            }
            current = next
            version++
        }
        return current
    }

    /**
     * 4 ← 5: أُضيفت الأقسام الثلاثة الجديدة: المستندات (عروض الأسعار والفواتير)،
     * والتذكيرات مع قراءات العدّاد، وسجل أحداث الشغل.
     *
     * نسخة قديمة تُستورد بنجاح وتترك هذه الأقسام فارغة (لا أثر رجعي).
     */
    private fun migrate4to5(p: JSONObject): JSONObject {
        val out = JSONObject(p.toString())
        if (!out.has("documents")) {
            val empty = JSONObject()
            empty.put("version", StoreSchema.DOCUMENTS)
            empty.put("items", JSONArray())
            out.put("documents", empty)
        }
        if (!out.has("reminders")) {
            val empty = JSONObject()
            empty.put("version", StoreSchema.REMINDERS)
            empty.put("items", JSONArray())
            empty.put("odometer", JSONArray())
            out.put("reminders", empty)
        }
        if (!out.has("jobEvents")) {
            val empty = JSONObject()
            empty.put("version", StoreSchema.JOB_EVENTS)
            empty.put("items", JSONArray())
            out.put("jobEvents", empty)
        }
        return out
    }

    /**
     * 3 ← 4: أُضيف حقل «phase» (مرحلة القياس: قبل / بعد / بلا تصنيف)
     * لنتائج تعديل الوقود ولنتائج البطارية.
     *
     * القياسات القديمة بلا مرحلة: تُقرأ «بلا تصنيف» (لا تدخل في المقارنة).
     */
    private fun migrate3to4(p: JSONObject): JSONObject {
        val out = JSONObject(p.toString())
        val trims = out.optJSONObject("fuelTrims")
        val items = trims?.optJSONArray("items")
        if (items != null) {
            for (i in 0 until items.length()) {
                val o = items.optJSONObject(i) ?: continue
                if (!o.has("phase")) o.put("phase", MeasurePhase.UNSET.key)
            }
            trims.put("version", FuelTrimMigrator.SCHEMA_VERSION)
        }
        val batteries = out.optJSONArray("batteries")
        if (batteries != null) {
            for (i in 0 until batteries.length()) {
                val o = batteries.optJSONObject(i) ?: continue
                if (!o.has("phase")) o.put("phase", MeasurePhase.UNSET.key)
            }
        }
        return out
    }

    /**
     * 2 ← 3: أُضيفت نتائج تحليل تعديل الوقود.
     */
    private fun migrate2to3(p: JSONObject): JSONObject {
        if (!p.has("fuelTrims")) {
            val empty = JSONObject()
            empty.put("version", FuelTrimMigrator.SCHEMA_VERSION)
            empty.put("items", JSONArray())
            p.put("fuelTrims", empty)
        }
        return p
    }

    /**
     * 1 ← 2: أُضيفت قوائم الفحص ونتائج اختبار البطارية،
     * وأضيفت اللوحة والمسافة المقطوعة لملف السيارة.
     */
    private fun migrate1to2(p: JSONObject): JSONObject {
        if (!p.has("checklists")) p.put("checklists", JSONObject())
        if (!p.has("batteries")) p.put("batteries", JSONArray())
        val vehicles = p.optJSONArray("vehicles") ?: return p
        for (i in 0 until vehicles.length()) {
            val v = vehicles.optJSONObject(i) ?: continue
            if (!v.has("plate")) v.put("plate", "")
            if (!v.has("mileage")) v.put("mileage", 0L)
        }
        return p
    }
}
