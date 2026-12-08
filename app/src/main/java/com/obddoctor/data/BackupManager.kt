package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تصدير واستيراد نسخة واحدة من كل بيانات التطبيق.
 *
 * التصدير يجمع: ملفات السيارات (وزبائنها وأوامر عملها)، لقطات الأعطال،
 * جلسات التسجيل (بياناتها وقراءات CSV)، بيانات الورشة، قوائم الفحص ونتائجها،
 * نتائج اختبار البطارية والمولد، وإعدادات التطبيق.
 *
 * الاستيراد لا يبدأ قبل أن يمرّ الملف بالفحص: الصيغة، الإصدار، والبصمة.
 * وعند التطبيق تُكتب كل الملفات كعملية واحدة ([AtomicFiles])، فإن فشل شيء
 * رجعت البيانات كما كانت.
 */
class BackupManager(
    private val root: File,
    private val vehicles: VehicleStore,
    private val faults: FaultLogStore,
    private val workshop: WorkshopStore,
    private val sessions: SessionStore,
    private val checklists: ChecklistStore,
    private val batteries: BatteryStore,
    private val fuelTrims: FuelTrimStore,
    private val documents: WorkDocumentStore,
    private val reminders: ReminderStore,
    private val jobEvents: JobEventStore,
) {

    /** يبني حمولة النسخة: كل بيانات التطبيق في كائن JSON واحد. */
    fun buildPayload(settings: BackupSettings): JSONObject {
        val payload = JSONObject()
        payload.put("vehicles", JSONArray(vehicles.encodeAll(vehicles.list())))
        payload.put("faults", JSONArray(faults.encodeAll(faults.list())))
        payload.put("sessions", sessionsPayload())
        payload.put("workshop", JSONObject(workshop.encode(workshop.load())))
        payload.put("checklists", checklistsPayload())
        payload.put("batteries", JSONArray(batteries.encodeAll(batteries.list())))
        payload.put("fuelTrims", JSONObject(fuelTrims.encodeAll(fuelTrims.list())))
        payload.put("documents", JSONObject(documents.encodeAll(documents.list())))
        payload.put("reminders", JSONObject(reminders.encodeAll(reminderData())))
        payload.put("jobEvents", JSONObject(jobEvents.encodeAll(jobEvents.list())))
        payload.put("settings", settingsJson(settings))
        return payload
    }

    /**
     * يصدّر نسخة: نص JSON جاهز للكتابة في ملف.
     * إن مرّر [password] غير فارغ يُشفَّر الملف بالكامل (AES-GCM).
     */
    fun export(settings: BackupSettings, appVersion: String, password: String?): String {
        val payload = buildPayload(settings)
        val doc = buildBackupDocument(payload, appVersion, System.currentTimeMillis())
        val plain = doc.toString()
        val pw = password?.trim().orEmpty()
        return if (pw.isEmpty()) plain else BackupCrypto.encrypt(plain, pw).toString()
    }

    /** يفحص ملف نسخة: الصيغة والإصدار والبصمة — قبل لمس أي بيانات. */
    fun check(text: String, password: String?): BackupCheck = checkBackupDocument(text, password)

    /**
     * يستورد نسخة بعد نجاح الفحص.
     * يرجع [ImportOutcome.Failed] إن كان الملف غير صالح أو فشلت الكتابة،
     * ولا يترك البيانات الحالية متأثرة في تلك الحالة.
     */
    fun import(text: String, password: String?, mode: ImportMode): ImportOutcome {
        val checked = check(text, password)
        if (checked !is BackupCheck.Valid) {
            val bad = checked as BackupCheck.Invalid
            return ImportOutcome.Failed(bad.problem, bad.detail)
        }

        val payload = runCatching { BackupMigrator.migrate(checked.payload, checked.schemaVersion) }
            .getOrElse { return ImportOutcome.Failed(BackupProblem.CORRUPT, it.message.orEmpty()) }

        val writes = ArrayList<Pair<File, String>>()
        var added = 0
        var replaced = 0

        // ---- السيارات
        val importedVehicles = vehicles.decodeAll(payload.optJSONArray("vehicles")?.toString().orEmpty())
        val currentVehicles = vehicles.list()
        val finalVehicles = when (mode) {
            ImportMode.REPLACE -> importedVehicles
            ImportMode.MERGE -> vehicles.mergeList(currentVehicles, importedVehicles).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedVehicles.size
            replaced += currentVehicles.size
        }
        writes += StoreFiles.vehicles(root) to vehicles.encodeAll(finalVehicles)

        // ---- لقطات الأعطال
        val importedFaults = faults.decodeAll(payload.optJSONArray("faults")?.toString().orEmpty())
        val currentFaults = faults.list()
        val finalFaults = when (mode) {
            ImportMode.REPLACE -> importedFaults
            ImportMode.MERGE -> faults.mergeList(currentFaults, importedFaults).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedFaults.size
            replaced += currentFaults.size
        }
        writes += StoreFiles.faults(root) to faults.encodeAll(finalFaults)

        // ---- قوائم الفحص ونتائجها
        val checklistsJson = payload.optJSONObject("checklists")
        val importedRuns = checklists.decodeRuns(checklistsJson?.optJSONArray("runs")?.toString().orEmpty())
        val importedTemplates = checklists.decodeTemplates(checklistsJson?.optJSONObject("templates")?.toString().orEmpty())
        val currentRuns = checklists.allRuns()
        val finalRuns = when (mode) {
            ImportMode.REPLACE -> importedRuns
            ImportMode.MERGE -> checklists.mergeRunsList(currentRuns, importedRuns).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedRuns.size
            replaced += currentRuns.size
        }
        writes += StoreFiles.checklistRuns(root) to checklists.encodeRuns(finalRuns)
        val finalTemplates = if (mode == ImportMode.REPLACE) {
            importedTemplates
        } else {
            val merged = LinkedHashMap<ChecklistTemplate, List<ChecklistItem>>()
            ChecklistTemplate.entries.forEach { t ->
                val mine = checklists.templateItems(t)
                val theirs = importedTemplates[t]
                merged[t] = if (theirs == null) mine else mine + theirs.filter { item -> mine.none { it.id == item.id } }
            }
            merged
        }
        writes += StoreFiles.checklistTemplates(root) to checklists.encodeTemplates(finalTemplates)

        // ---- نتائج اختبار البطارية
        val importedBatteries = batteries.decodeAll(payload.optJSONArray("batteries")?.toString().orEmpty())
        val currentBatteries = batteries.list()
        val finalBatteries = when (mode) {
            ImportMode.REPLACE -> importedBatteries
            ImportMode.MERGE -> batteries.mergeList(currentBatteries, importedBatteries).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedBatteries.size
            replaced += currentBatteries.size
        }
        writes += StoreFiles.battery(root) to batteries.encodeAll(finalBatteries)

        // ---- نتائج تحليل تعديل الوقود
        val importedTrims = fuelTrims.decodeAll(payload.optJSONObject("fuelTrims")?.toString().orEmpty())
        val currentTrims = fuelTrims.list()
        val finalTrims = when (mode) {
            ImportMode.REPLACE -> importedTrims
            ImportMode.MERGE -> fuelTrims.mergeList(currentTrims, importedTrims).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedTrims.size
            replaced += currentTrims.size
        }
        writes += StoreFiles.fuelTrims(root) to fuelTrims.encodeAll(finalTrims)

        // ---- مستندات الورشة (عروض الأسعار والفواتير)
        val importedDocs = documents.decodeAll(payload.optJSONObject("documents")?.toString().orEmpty())
        val currentDocs = documents.list()
        val finalDocs = when (mode) {
            ImportMode.REPLACE -> importedDocs
            ImportMode.MERGE -> documents.mergeList(currentDocs, importedDocs).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedDocs.size
            replaced += currentDocs.size
        }
        writes += StoreFiles.documents(root) to documents.encodeAll(finalDocs)

        // ---- التذكيرات وقراءات العدّاد
        val importedReminders = reminders.decodeAll(payload.optJSONObject("reminders")?.toString().orEmpty())
        val currentReminders = reminderData()
        val finalReminders = when (mode) {
            ImportMode.REPLACE -> importedReminders
            ImportMode.MERGE -> reminders.mergeList(currentReminders, importedReminders).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedReminders.reminders.size + importedReminders.odometer.size
            replaced += currentReminders.reminders.size + currentReminders.odometer.size
        }
        writes += StoreFiles.reminders(root) to reminders.encodeAll(finalReminders)

        // ---- سجل أحداث الشغل
        val importedEvents = jobEvents.decodeAll(payload.optJSONObject("jobEvents")?.toString().orEmpty())
        val currentEvents = jobEvents.list()
        val finalEvents = when (mode) {
            ImportMode.REPLACE -> importedEvents
            ImportMode.MERGE -> jobEvents.mergeList(currentEvents, importedEvents).also {
                added += it.first
            }.second
        }
        if (mode == ImportMode.REPLACE) {
            added += importedEvents.size
            replaced += currentEvents.size
        }
        writes += StoreFiles.jobEvents(root) to jobEvents.encodeAll(finalEvents)

        // ---- بيانات الورشة
        val importedWorkshop = payload.optJSONObject("workshop")?.toString().orEmpty()
        val finalWorkshop = if (mode == ImportMode.REPLACE) {
            workshop.decode(importedWorkshop)
        } else {
            val mine = workshop.load()
            val theirs = workshop.decode(importedWorkshop)
            mine.copy(
                name = theirs.name.ifBlank { mine.name },
                phone = theirs.phone.ifBlank { mine.phone },
                address = theirs.address.ifBlank { mine.address },
                techName = theirs.techName.ifBlank { mine.techName },
                logoStamp = if (theirs.logoStamp > 0) theirs.logoStamp else mine.logoStamp,
                currency = theirs.currency,
            )
        }
        writes += StoreFiles.workshop(root) to workshop.encode(finalWorkshop)

        // ---- جلسات التسجيل (بيانات وصفية + قراءات CSV)
        val importedSessions = decodeSessions(payload.optJSONArray("sessions"))
        val currentSessions = sessions.list()
        val finalSessions = if (mode == ImportMode.REPLACE) {
            importedSessions
        } else {
            // الدمج: ما في الجهاز يبقى كما هو (مثل بقية الأقسام)، وتُضاف الجلسات الجديدة فقط
            val byId = currentSessions.associateBy { it.id }.toMutableMap()
            importedSessions.forEach { s ->
                if (byId.putIfAbsent(s.id, s) == null) added++
            }
            byId.values.toList()
        }
        if (mode == ImportMode.REPLACE) {
            added += importedSessions.size
            replaced += currentSessions.size
        }
        val csvById = decodeSessionCsv(payload.optJSONArray("sessions"))
        val localIds = currentSessions.map { it.id }.toSet()
        finalSessions.forEach { s ->
            writes += File(StoreFiles.sessions(root), s.id + ".json") to sessions.encode(s)
            // الدمج: قراءات (CSV) جلسة موجودة في الجهاز لا تُستبدل بقراءات الملف المستورد
            val keepLocalCsv = mode == ImportMode.MERGE && s.id in localIds
            if (!keepLocalCsv) {
                csvById[s.id]?.let { csv -> writes += File(StoreFiles.sessions(root), s.id + ".csv") to csv }
            }
        }

        // ---- الإعدادات
        val settings = payload.optJSONObject("settings")?.let { decodeSettings(it) }

        if (!AtomicFiles.commit(writes)) {
            return ImportOutcome.Failed(BackupProblem.CORRUPT, "write")
        }

        // في وضع الاستبدال: حذف ملفات الجلسات التي لم تعد في النسخة (بعد نجاح الكتابة)
        if (mode == ImportMode.REPLACE) {
            val keep = finalSessions.map { it.id }.toSet()
            sessions.list().filter { it.id !in keep }.forEach { s ->
                runCatching { sessions.csvFile(s.id).delete() }
                runCatching { File(StoreFiles.sessions(root), s.id + ".json").delete() }
            }
        }

        return ImportOutcome.Done(mode, added, replaced, settings)
    }

    // ------------------------------------------------------------ الحمولة

    private fun sessionsPayload(): JSONArray {
        val arr = JSONArray()
        sessions.list().forEach { s ->
            val o = JSONObject(sessions.encode(s))
            val csv = runCatching { sessions.csvFile(s.id).readText(Charsets.UTF_8) }.getOrDefault("")
            o.put("csv", csv)
            arr.put(o)
        }
        return arr
    }

    private fun decodeSessions(arr: JSONArray?): List<LogSession> {
        val out = ArrayList<LogSession>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            runCatching { sessions.decode(o.toString()) }.getOrNull()?.let { out += it }
        }
        return out
    }

    private fun decodeSessionCsv(arr: JSONArray?): Map<String, String> {
        val out = HashMap<String, String>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            out[id] = o.optString("csv")
        }
        return out
    }

    /** محتوى التذكيرات وقراءات العدّاد كما هي في الجهاز. */
    private fun reminderData(): ReminderData = ReminderData(
        reminders = reminders.reminders(),
        odometer = reminders.readings(),
    )

    private fun checklistsPayload(): JSONObject {
        val o = JSONObject()
        o.put("templates", JSONObject(checklists.encodeTemplates(currentTemplates())))
        o.put("runs", JSONArray(checklists.encodeRuns(checklists.allRuns())))
        return o
    }

    /** قوالب الورشة الحالية (المعدّلة أو الافتراضية). */
    private fun currentTemplates(): Map<ChecklistTemplate, List<ChecklistItem>> {
        val out = LinkedHashMap<ChecklistTemplate, List<ChecklistItem>>()
        ChecklistTemplate.entries.forEach { out[it] = checklists.templateItems(it) }
        return out
    }

    private fun settingsJson(s: BackupSettings): JSONObject {
        val o = JSONObject()
        o.put("units", s.units)
        o.put("thresholds", s.thresholds)
        o.put("alertsEnabled", s.alertsEnabled)
        o.put("alertSound", s.alertSound)
        o.put("alertVibrate", s.alertVibrate)
        o.put("wifiHost", s.wifiHost)
        o.put("wifiPort", s.wifiPort)
        o.put("dashLayout", s.dashLayout)
        o.put("sensors", s.sensors)
        return o
    }

    private fun decodeSettings(o: JSONObject): BackupSettings = BackupSettings(
        units = o.optString("units"),
        thresholds = o.optString("thresholds"),
        alertsEnabled = o.optBoolean("alertsEnabled", true),
        alertSound = o.optBoolean("alertSound", true),
        alertVibrate = o.optBoolean("alertVibrate", true),
        wifiHost = o.optString("wifiHost"),
        wifiPort = o.optString("wifiPort"),
        dashLayout = o.optString("dashLayout"),
        sensors = o.optString("sensors"),
    )
}
