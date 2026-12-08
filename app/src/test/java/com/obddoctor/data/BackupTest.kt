package com.obddoctor.data

import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimSample
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * فحص ملفات النسخة قبل الاستيراد، وترقية النسخ القديمة، والتطبيق فعلياً.
 */
class BackupTest {

    private lateinit var dir: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-backup").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun payload(): JSONObject = JSONObject()
        .put("vehicles", JSONArray())
        .put("faults", JSONArray())
        .put("batteries", JSONArray())

    // ------------------------------------------------------------- الفحص

    @Test fun a_freshly_built_document_passes_the_check() {
        val doc = buildBackupDocument(payload(), "1.0.0", 1000L)
        val check = checkBackupDocument(doc.toString(), null)
        assertTrue(check is BackupCheck.Valid)
        val valid = check as BackupCheck.Valid
        assertEquals(BACKUP_SCHEMA_VERSION, valid.schemaVersion)
        assertEquals("1.0.0", valid.appVersion)
        assertEquals(1000L, valid.exportedAt)
    }

    @Test fun a_foreign_file_is_rejected() {
        val check = checkBackupDocument("{\"hello\":\"world\"}", null)
        assertEquals(BackupProblem.WRONG_FORMAT, (check as BackupCheck.Invalid).problem)
    }

    @Test fun broken_json_is_rejected() {
        val check = checkBackupDocument("not json at all", null)
        assertEquals(BackupProblem.NOT_JSON, (check as BackupCheck.Invalid).problem)
    }

    @Test fun a_tampered_payload_fails_the_checksum() {
        val doc = buildBackupDocument(payload(), "1.0.0", 1000L)
        doc.getJSONObject("payload").put("batteries", JSONArray().put("x"))
        val check = checkBackupDocument(doc.toString(), null)
        assertEquals(BackupProblem.CHECKSUM_MISMATCH, (check as BackupCheck.Invalid).problem)
    }

    @Test fun a_newer_schema_is_rejected() {
        val doc = buildBackupDocument(payload(), "1.0.0", 1000L)
        doc.put("schemaVersion", BACKUP_SCHEMA_VERSION + 5)
        val check = checkBackupDocument(doc.toString(), null)
        assertEquals(BackupProblem.UNSUPPORTED_SCHEMA, (check as BackupCheck.Invalid).problem)
    }

    // --------------------------------------------------------- التشفير

    @Test fun an_encrypted_file_opens_only_with_the_right_password() {
        val doc = buildBackupDocument(payload(), "1.0.0", 1000L)
        val envelope = BackupCrypto.encrypt(doc.toString(), "s3cret-pass")

        val wrong = checkBackupDocument(envelope.toString(), "other-pass")
        assertEquals(BackupProblem.WRONG_PASSWORD, (wrong as BackupCheck.Invalid).problem)

        val right = checkBackupDocument(envelope.toString(), "s3cret-pass")
        assertTrue(right is BackupCheck.Valid)
    }

    @Test fun encryption_round_trip_keeps_the_text() {
        val text = "{\"a\":1,\"b\":\"عربي\"}"
        val envelope = BackupCrypto.encrypt(text, "pw")
        val back = BackupCrypto.decrypt(envelope, "pw")
        assertEquals(text, back)
        assertNull(BackupCrypto.decrypt(envelope, "bad"))
    }

    // --------------------------------------------------------- الترقية

    @Test fun an_old_schema_is_upgraded_before_use() {
        val old = JSONObject().put("vehicles", JSONArray().put(JSONObject().put("vin", "V1")))
        val migrated = BackupMigrator.migrate(old, 1)
        assertTrue(migrated.has("checklists"))
        assertTrue(migrated.has("batteries"))
        val vehicle = migrated.getJSONArray("vehicles").getJSONObject(0)
        assertEquals("", vehicle.getString("plate"))
        assertEquals(0L, vehicle.getLong("mileage"))
    }

    @Test fun migrating_the_current_schema_changes_nothing() {
        val current = payload()
        val migrated = BackupMigrator.migrate(current, BACKUP_SCHEMA_VERSION)
        assertEquals(current.toString(), migrated.toString())
    }

    // -------------------------------------------------------- التطبيق

    private fun manager(): BackupManager {
        val vehicles = VehicleStore(StoreFiles.vehicles(dir))
        val faults = FaultLogStore(StoreFiles.faults(dir))
        val workshop = WorkshopStore(StoreFiles.workshop(dir))
        val sessions = SessionStore(StoreFiles.sessions(dir))
        val checklists = ChecklistStore(
            StoreFiles.checklistTemplates(dir),
            StoreFiles.checklistRuns(dir),
            defaults = { listOf(ChecklistItem("i1", "فحص", 0)) },
        )
        val batteries = BatteryStore(StoreFiles.battery(dir))
        val fuelTrims = FuelTrimStore(StoreFiles.fuelTrims(dir))
        return BackupManager(
            dir, vehicles, faults, workshop, sessions, checklists, batteries, fuelTrims,
            WorkDocumentStore(StoreFiles.documents(dir)),
            ReminderStore(StoreFiles.reminders(dir)),
            JobEventStore(StoreFiles.jobEvents(dir)),
        )
    }

    private fun sampleData() {
        val vehicles = VehicleStore(StoreFiles.vehicles(dir))
        vehicles.upsert(
            VehicleProfile(
                vin = "4T1BF1FK5JU000000",
                title = "Toyota Camry",
                customerName = "أبو أحمد",
                customerPhone = "07701234567",
                plate = "12345 بغداد",
                mileageKm = 120000L,
                jobStatus = JobStatus.REPAIRED,
            ),
        )
        val faults = FaultLogStore(StoreFiles.faults(dir))
        faults.append(
            FaultSnapshot(
                id = "f1",
                vin = "4T1BF1FK5JU000000",
                carTitle = "Toyota Camry",
                timestamp = 1000L,
                kind = SnapshotKind.BEFORE_CLEAR,
                mil = true,
                codes = listOf(FaultCode("P0420")),
                live = mapOf("RPM" to 800f),
            ),
        )
        WorkshopStore(StoreFiles.workshop(dir)).save(WorkshopProfile(name = "ورشة النور", phone = "123"))
        BatteryStore(StoreFiles.battery(dir)).save(
            BatteryResult(id = "b1", vin = "4T1BF1FK5JU000000", timestamp = 2000L, resting = 12.6f),
        )
    }

    @Test fun export_then_replace_restores_everything() {
        sampleData()
        val m = manager()
        val text = m.export(BackupSettings(units = "M"), "1.0.0", null)
        assertTrue(m.check(text, null) is BackupCheck.Valid)

        // نمسح كل شيء ثم نستورد
        StoreFiles.vehicles(dir).delete()
        StoreFiles.faults(dir).delete()
        StoreFiles.workshop(dir).delete()
        StoreFiles.battery(dir).delete()

        val outcome = m.import(text, null, ImportMode.REPLACE)
        assertTrue(outcome is ImportOutcome.Done)

        val vehicles = VehicleStore(StoreFiles.vehicles(dir))
        val restored = vehicles.find("4T1BF1FK5JU000000")
        assertNotNull(restored)
        assertEquals("أبو أحمد", restored!!.customerName)
        assertEquals("12345 بغداد", restored.plate)
        assertEquals(120000L, restored.mileageKm)

        val faults = FaultLogStore(StoreFiles.faults(dir)).list()
        assertEquals(1, faults.size)
        assertEquals("P0420", faults[0].codes[0].code)
        assertEquals(800f, faults[0].live["RPM"]!!, 0.001f)

        assertEquals("ورشة النور", WorkshopStore(StoreFiles.workshop(dir)).load().name)
        assertEquals(1, BatteryStore(StoreFiles.battery(dir)).list().size)
    }

    @Test fun merge_keeps_what_is_already_here() {
        sampleData()
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)

        // سيارة أخرى في الجهاز قبل الاستيراد
        VehicleStore(StoreFiles.vehicles(dir)).upsert(
            VehicleProfile(vin = "OTHER", title = "سيارة أخرى", customerName = "زبون آخر"),
        )

        val outcome = m.import(text, null, ImportMode.MERGE)
        assertTrue(outcome is ImportOutcome.Done)

        val vehicles = VehicleStore(StoreFiles.vehicles(dir)).list()
        assertEquals(2, vehicles.size)
        assertNotNull(vehicles.firstOrNull { it.vin == "OTHER" })
        assertNotNull(vehicles.firstOrNull { it.vin == "4T1BF1FK5JU000000" })
    }

    @Test fun a_failed_import_leaves_the_data_untouched() {
        sampleData()
        val m = manager()
        val outcome = m.import("{\"not\":\"a backup\"}", null, ImportMode.REPLACE)
        assertTrue(outcome is ImportOutcome.Failed)
        assertEquals(BackupProblem.WRONG_FORMAT, (outcome as ImportOutcome.Failed).problem)

        // البيانات كما هي
        assertEquals(1, VehicleStore(StoreFiles.vehicles(dir)).list().size)
        assertEquals(1, FaultLogStore(StoreFiles.faults(dir)).list().size)
    }

    @Test fun fuel_trim_results_survive_export_and_replace() {
        val trims = FuelTrimStore(StoreFiles.fuelTrims(dir))
        trims.save(sampleTrim("t1", 5000L))
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)
        StoreFiles.fuelTrims(dir).delete()
        assertTrue(m.import(text, null, ImportMode.REPLACE) is ImportOutcome.Done)
        val back = FuelTrimStore(StoreFiles.fuelTrims(dir)).list()
        assertEquals(1, back.size)
        assertEquals("t1", back[0].id)
        assertEquals(FuelTrimVerdict.PROBLEM, back[0].verdict)
        assertEquals(1, back[0].samples.size)
    }

    @Test fun merging_fuel_trims_adds_only_new_ids() {
        val trims = FuelTrimStore(StoreFiles.fuelTrims(dir))
        trims.save(sampleTrim("t1", 5000L))
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)
        trims.save(sampleTrim("t2", 6000L))
        assertTrue(m.import(text, null, ImportMode.MERGE) is ImportOutcome.Done)
        assertEquals(2, FuelTrimStore(StoreFiles.fuelTrims(dir)).list().size)
    }

    @Test fun a_schema_2_backup_gets_an_empty_fuel_trim_section() {
        val old = JSONObject().put("vehicles", JSONArray())
        val migrated = BackupMigrator.migrate(old, 2)
        assertTrue(migrated.has("fuelTrims"))
        assertEquals(0, migrated.getJSONObject("fuelTrims").getJSONArray("items").length())
    }

    @Test fun an_absurd_pbkdf2_iteration_count_is_refused_quickly() {
        val envelope = BackupCrypto.encrypt("{}", "pw")
        envelope.getJSONObject("kdf").put("iterations", 2_000_000_000)
        val started = System.currentTimeMillis()
        assertNull(BackupCrypto.decrypt(envelope, "pw"))
        assertTrue("must refuse without deriving a key", System.currentTimeMillis() - started < 2000)
        envelope.getJSONObject("kdf").put("iterations", -5)
        assertNull(BackupCrypto.decrypt(envelope, "pw"))
    }

    private fun sampleTrim(id: String, ts: Long) = FuelTrimRecord(
        id = id, vin = "4T1BF1FK5JU000000", timestamp = ts,
        verdict = FuelTrimVerdict.PROBLEM, severity = TrimSeverity.PROBLEM,
        loopState = LoopState.CLOSED, blockReason = null,
        causes = listOf(TrimCauseId.WEAK_FUEL), dtcCount = 0, dtcCodes = emptyList(),
        coolantC = 90f,
        banks = listOf(BankTrim(1, TrimStep.IDLE, 10f, 12f, 22f, 12, TrimSeverity.PROBLEM)),
        samples = listOf(TrimSample(0L, 800f, 90f, 10f, 12f)),
    )

    // ---------------------------------------- معرّف جلسة خبيث في النسخة

    private fun sessionEntry(id: String, csv: String = "elapsed_s,clock\n") = JSONObject()
        .put("id", id).put("vin", "V1").put("title", "Car").put("startedAt", 1000L)
        .put("endedAt", 2000L).put("pids", JSONArray().put("RPM")).put("samples", 1)
        .put("note", "").put("csv", csv)

    private fun backupWithSessions(vararg entries: JSONObject): String {
        val arr = JSONArray()
        entries.forEach { arr.put(it) }
        val doc = buildBackupDocument(payload().put("sessions", arr), "1.0.0", 1000L)
        return doc.toString()
    }

    @Test fun import_never_writes_a_session_outside_the_sessions_folder() {
        val text = backupWithSessions(
            sessionEntry("../escaped", "pwned"),
            sessionEntry("../../escaped2", "pwned"),
            sessionEntry("log_1767225600000_ab12cd"),
        )
        for (mode in ImportMode.values()) {
            val outcome = manager().import(text, null, mode)
            assertTrue(outcome is ImportOutcome.Done)
        }
        val parent = dir.parentFile
        assertFalse(File(dir, "escaped.json").exists())
        assertFalse(File(dir, "escaped.csv").exists())
        assertFalse(File(parent, "escaped2.json").exists())
        assertFalse(File(parent, "escaped2.csv").exists())

        // الجلسة السليمة وحدها استُوردت، وكل ما في مجلد الجلسات ضمنه
        val folder = StoreFiles.sessions(dir)
        val names = folder.listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf("log_1767225600000_ab12cd.csv", "log_1767225600000_ab12cd.json"), names)
    }

    @Test fun import_skips_sessions_with_empty_or_absolute_ids() {
        val victim = File(dir, "victim.json")
        victim.writeText("keep", Charsets.UTF_8)
        val abs = File(dir, "victim").absolutePath
        val text = backupWithSessions(sessionEntry(""), sessionEntry(abs), sessionEntry("ok_1"))
        assertTrue(manager().import(text, null, ImportMode.REPLACE) is ImportOutcome.Done)
        assertEquals("keep", victim.readText(Charsets.UTF_8))
        assertEquals(listOf("ok_1"), SessionStore(StoreFiles.sessions(dir)).list().map { it.id })
    }

    // ----------------------------------------------- مرحلة القياس في النسخة

    @Test fun a_schema_3_backup_is_imported_and_its_measurements_stay_unclassified() {
        val old = JSONObject()
            .put("vehicles", JSONArray())
            .put("faults", JSONArray())
            .put("batteries", JSONArray().put(JSONObject().put("id", "b1").put("vin", "V")))
            .put(
                "fuelTrims",
                JSONObject().put("version", 1).put("items", JSONArray().put(JSONObject().put("id", "t1"))),
            )
        val doc = JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("formatVersion", BACKUP_FORMAT_VERSION)
            .put("encrypted", false)
            .put("schemaVersion", 3)
            .put("appVersion", "1.0.0")
            .put("exportedAt", 1000L)
            .put("payload", old)
            .put("checksum", "sha256:" + sha256Hex(canonicalJson(old)))
        val outcome = manager().import(doc.toString(), null, ImportMode.REPLACE)
        assertTrue(outcome is ImportOutcome.Done)

        val battery = BatteryStore(StoreFiles.battery(dir)).list()
        assertEquals(1, battery.size)
        assertEquals(MeasurePhase.UNSET, battery.first().phase)
        val trim = FuelTrimStore(StoreFiles.fuelTrims(dir)).list()
        assertEquals(1, trim.size)
        assertEquals(MeasurePhase.UNSET, trim.first().phase)
    }

    // ------------------------------------- الأقسام الجديدة (مخطط 5)

    @Test fun the_new_sections_survive_export_and_replace() {
        sampleNewSections()
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)

        StoreFiles.documents(dir).delete()
        StoreFiles.reminders(dir).delete()
        StoreFiles.jobEvents(dir).delete()

        assertTrue(m.import(text, null, ImportMode.REPLACE) is ImportOutcome.Done)

        val docs = WorkDocumentStore(StoreFiles.documents(dir)).list()
        assertEquals(1, docs.size)
        assertEquals("qt_1", docs[0].id)
        assertEquals(WorkDocType.QUOTE, docs[0].type)

        val reminders = ReminderStore(StoreFiles.reminders(dir)).readings()
        assertEquals(1, reminders.size)
        assertEquals(100L, reminders[0].km)

        val events = JobEventStore(StoreFiles.jobEvents(dir)).list()
        assertEquals(1, events.size)
        assertEquals(JobStatus.RECEIVED, events[0].status)
    }

    @Test fun merging_keeps_the_documents_already_on_the_device() {
        sampleNewSections()
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)

        WorkDocumentStore(StoreFiles.documents(dir)).save(
            WorkDocumentStore(StoreFiles.documents(dir)).list().first().copy(id = "qt_local"),
        )

        assertTrue(m.import(text, null, ImportMode.MERGE) is ImportOutcome.Done)
        val ids = WorkDocumentStore(StoreFiles.documents(dir)).list().map { it.id }
        assertTrue(ids.contains("qt_local"))
        assertTrue(ids.contains("qt_1"))
    }

    @Test fun replace_clears_the_sections_that_the_backup_does_not_contain() {
        sampleNewSections()
        val m = manager()
        // نسخة قديمة بلا الأقسام الجديدة
        val old = buildBackupDocument(payload(), "1.0.0", 1000L)
        assertTrue(m.import(old.toString(), null, ImportMode.REPLACE) is ImportOutcome.Done)

        assertTrue(WorkDocumentStore(StoreFiles.documents(dir)).list().isEmpty())
        assertTrue(ReminderStore(StoreFiles.reminders(dir)).reminders().isEmpty())
        assertTrue(JobEventStore(StoreFiles.jobEvents(dir)).list().isEmpty())
    }

    @Test fun a_schema_4_backup_is_imported_and_the_new_sections_stay_empty() {
        val old = JSONObject()
            .put("vehicles", JSONArray())
            .put("faults", JSONArray())
            .put("batteries", JSONArray())
        val doc = JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("formatVersion", BACKUP_FORMAT_VERSION)
            .put("encrypted", false)
            .put("schemaVersion", 4)
            .put("appVersion", "1.0.0")
            .put("exportedAt", 1000L)
            .put("payload", old)
            .put("checksum", "sha256:" + sha256Hex(canonicalJson(old)))
        val outcome = manager().import(doc.toString(), null, ImportMode.REPLACE)
        assertTrue(outcome is ImportOutcome.Done)
        assertTrue(WorkDocumentStore(StoreFiles.documents(dir)).list().isEmpty())
        assertTrue(ReminderStore(StoreFiles.reminders(dir)).reminders().isEmpty())
        assertTrue(JobEventStore(StoreFiles.jobEvents(dir)).list().isEmpty())
    }

    @Test fun a_tampered_new_section_fails_the_checksum() {
        sampleNewSections()
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)
        val doc = JSONObject(text)
        doc.getJSONObject("payload").getJSONObject("documents")
            .getJSONArray("items").getJSONObject(0).put("customerName", "متلاعب")
        val check = m.check(doc.toString(), null)
        assertEquals(BackupProblem.CHECKSUM_MISMATCH, (check as BackupCheck.Invalid).problem)
    }

    private fun sampleNewSections() {
        WorkDocumentStore(StoreFiles.documents(dir)).save(
            WorkDocument(
                id = "qt_1",
                type = WorkDocType.QUOTE,
                status = WorkDocStatus.DRAFT,
                number = null,
                vin = "4T1BF1FK5JU000000",
                issuedAt = null,
                customerName = "أبو أحمد",
                customerPhone = "07701234567",
                plate = "12345",
                vehicleTitle = "Toyota Camry",
                mileageKm = 120000L,
                currency = Currency.IQD,
                items = emptyList(),
                discount = 0L,
                notes = "",
                validDays = null,
                sourceQuoteId = null,
                paidAt = null,
                voidedAt = null,
                voidReason = "",
            ),
        )
        ReminderStore(StoreFiles.reminders(dir)).saveReading(
            OdometerReading("odo_1", "4T1BF1FK5JU000000", 100L, 1000L),
        )
        JobEventStore(StoreFiles.jobEvents(dir)).append(
            JobEvent("jev_1", "4T1BF1FK5JU000000", JobStatus.RECEIVED, 1000L),
        )
    }

    @Test fun the_stage_of_a_measurement_survives_export_and_import() {
        FuelTrimStore(StoreFiles.fuelTrims(dir)).save(sampleTrim("t1", 5000L).copy(phase = MeasurePhase.BEFORE))
        BatteryStore(StoreFiles.battery(dir)).save(
            BatteryResult(
                id = "b1",
                vin = "4T1BF1FK5JU000000",
                timestamp = 2000L,
                cranking = 9.4f,
                phase = MeasurePhase.AFTER,
            ),
        )
        val m = manager()
        val text = m.export(BackupSettings(), "1.0.0", null)
        StoreFiles.fuelTrims(dir).delete()
        StoreFiles.battery(dir).delete()

        assertTrue(m.import(text, null, ImportMode.REPLACE) is ImportOutcome.Done)
        assertEquals(
            MeasurePhase.BEFORE,
            FuelTrimStore(StoreFiles.fuelTrims(dir)).list().first().phase,
        )
        assertEquals(
            MeasurePhase.AFTER,
            BatteryStore(StoreFiles.battery(dir)).list().first().phase,
        )
    }
}
