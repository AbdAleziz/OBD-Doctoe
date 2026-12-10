package com.obddoctor.obd

import com.obddoctor.R
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * اختبارات محرك ELM327 على جهاز محاكى ([FakeElm]). الهدف حماية قاعدة «لا قيمة بلا تحقق»:
 * أي رد غير مطابق أو مبتور أو خارج الحدود يجب أن يصير null، لا رقماً خاطئاً.
 */
class Elm327Test {

    private fun elmFor(
        fake: FakeElm,
        preferred: String? = null,
        maxTimeouts: Int = 4,
    ) = Elm327(fake.input, fake.output, { }, preferred, maxTimeouts)

    /** جهاز CAN سليم يدعم الحساسات الشائعة، ومتصل (init نجح). */
    private fun connected(
        configure: FakeElm.() -> Unit = {},
        preferred: String? = null,
    ): Pair<FakeElm, Elm327> {
        val fake = FakeElm().apply {
            pidData["0C"] = "1AF8"
            pidData["0D"] = "3C"
            pidData["05"] = "7B"
            configure()
        }
        val elm = elmFor(fake, preferred)
        assertTrue("init must succeed on a healthy device", runBlocking { elm.init() })
        fake.log.clear()
        return fake to elm
    }

    private fun assertFloat(expected: Float, actual: Float?) {
        assertNotNull("value should not be null", actual)
        assertEquals(expected, actual!!, 0.001f)
    }

    // ================================================================ التهيئة

    @Test fun `init on CAN reads protocol name and voltage`() {
        val (_, elm) = connected()
        assertEquals("6", elm.protocolCode)
        assertEquals("ISO 15765-4 CAN (11 bit, 500k)", elm.protocolName)
        assertEquals(12.6f, elm.moduleVoltage!!, 0.001f)
    }

    @Test fun `init fails when the ECU never answers 0100`() {
        val fake = FakeElm()   // لا حساسات = UNABLE TO CONNECT
        assertFalse(runBlocking { elmFor(fake).init() })
    }

    @Test fun `saved protocol is used first and auto search is skipped when it works`() {
        val fake = FakeElm().apply { pidData["0C"] = "1AF8"; connectsOnlyOnSp = "6" }
        assertTrue(runBlocking { elmFor(fake, preferred = "6").init() })
        assertTrue("ATSP6" in fake.log)
        assertFalse("ATSP0" in fake.log)
    }

    @Test fun `stale saved protocol falls back to auto search`() {
        // بروتوكول محفوظ من سيارة سابقة (6) لا يعمل هنا؛ الجهاز لا يتصل إلا بالبحث التلقائي (0)
        val fake = FakeElm().apply { pidData["0C"] = "1AF8"; connectsOnlyOnSp = "0" }
        assertTrue(runBlocking { elmFor(fake, preferred = "6").init() })
        assertTrue(fake.log.indexOf("ATSP6") in 0 until fake.log.indexOf("ATSP0"))
    }

    @Test fun `invalid saved protocol value is ignored`() {
        val fake = FakeElm().apply { pidData["0C"] = "1AF8" }
        assertTrue(runBlocking { elmFor(fake, preferred = "ZZ").init() })
        assertFalse(fake.log.any { it == "ATSPZZ" })
        assertTrue("ATSP0" in fake.log)
    }

    @Test fun `reply counter suffix is used when the device accepts it`() {
        val (fake, elm) = connected()
        runBlocking { elm.query("01", "0C") }
        assertEquals(listOf("010C1"), fake.log.toList())
    }

    @Test fun `reply counter is dropped for clones that answer question mark`() {
        val (fake, elm) = connected({ rejectCountSuffix = true })
        val hex = runBlocking { elm.query("01", "0C") }
        assertEquals("1AF8", hex)
        assertEquals(listOf("010C"), fake.log.toList())
    }

    @Test fun `ECU addressing is applied on CAN 11 bit only`() {
        // CAN 11 بت: عنوان الوحدة يُرسل
        val can = FakeElm().apply { pidData["0C"] = "1AF8" }
        runBlocking { elmFor(can).init() }
        assertTrue("ATSH7E0" in can.log)
        assertTrue("ATCRA7E8" in can.log)

        // ISO 9141-2: عنونة 3 خانات تفسد الاتصال، فلا يُرسل أي ATSH
        val iso = FakeElm('3').apply { pidData["0C"] = "1AF8" }
        assertTrue(runBlocking { elmFor(iso).init() })
        assertFalse(iso.log.any { it.startsWith("ATSH") || it.startsWith("ATCRA") })
    }

    @Test fun `switching to the broadcast ECU sets headers then accepts all replies`() {
        val (fake, elm) = connected()
        runBlocking { elm.setEcu("7DF") }
        assertEquals(listOf("ATSH7DF", "ATAR"), fake.log.toList())
        fake.log.clear()
        runBlocking { elm.setEcu("7E1") }
        assertEquals(listOf("ATSH7E1", "ATCRA7E9"), fake.log.toList())
    }

    // ============================================================ قراءة الحساسات

    @Test fun `RPM is decoded from two bytes`() {
        val (_, elm) = connected()
        val (v, raw) = runBlocking { elm.readPidRaw(Pid.RPM) }
        assertFloat(1726f, v)           // 0x1AF8 = 6904 ÷ 4
        assertEquals("410C1AF8", raw)
    }

    @Test fun `common sensors decode with their official formulas`() {
        val cases = listOf(
            Triple(Pid.COOLANT, "7B", 83f),          // 123 - 40
            Triple(Pid.SPEED, "3C", 60f),
            Triple(Pid.LOAD, "FF", 100f),
            Triple(Pid.TIMING, "80", 0f),            // 128/2 - 64
            Triple(Pid.SHORT_TRIM, "80", 0f),
            Triple(Pid.SHORT_TRIM, "FF", 99.21875f), // أقصى قيمة تنتجها المعادلة يجب ألا تُرفض
            Triple(Pid.SHORT_TRIM, "00", -100f),
            Triple(Pid.MAF, "0190", 4.0f),           // 400 ÷ 100
            Triple(Pid.VOLTS, "3A98", 15.0f),        // 15000 ÷ 1000
            Triple(Pid.VOLTS, "6B6C", 27.5f),        // نظام 24V: 27500 ÷ 1000
            Triple(Pid.FUEL_PRESSURE, "80", 384f),   // 128 × 3
            Triple(Pid.ECONOMY, "0064", 5.0f),       // 100 ÷ 20
        )
        for ((pid, data, expected) in cases) {
            val fake = FakeElm().apply { pidData[pid.id] = data }
            val (v, _) = runBlocking { elmFor(fake).readPidRaw(pid) }
            assertEquals("${pid.name}=$data", expected, v ?: Float.NaN, 0.001f)
        }
    }

    @Test fun `values outside sane limits are rejected but raw hex is kept as evidence`() {
        val volts = FakeElm().apply { pidData["42"] = "9C40" }     // 40.0V > 32V
        val (v1, raw1) = runBlocking { elmFor(volts).readPidRaw(Pid.VOLTS) }
        assertNull(v1)
        assertEquals("41424E20", raw1)

        val rpm = FakeElm().apply { pidData["0C"] = "FFFF" }       // 16383 rpm
        assertNull(runBlocking { elmFor(rpm).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `truncated payload is rejected`() {
        val fake = FakeElm().apply { pidData["0C"] = "1A" }        // RPM يحتاج بايتين
        assertNull(runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `reply for a different PID is rejected`() {
        val fake = FakeElm().apply { overrides["010C"] = "410D3C" } // سألنا عن 0C فجاء 0D
        assertNull(runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `reply with a wrong mode byte is rejected`() {
        val fake = FakeElm().apply { overrides["010C"] = "420C1AF8" }
        assertNull(runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `non hex garbage is rejected`() {
        val fake = FakeElm().apply { overrides["010C"] = "41 0C ZZ ZZ" }
        assertNull(runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `NO DATA gives null and empty raw`() {
        val fake = FakeElm()
        val (v, raw) = runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }
        assertNull(v)
        assertEquals("", raw)
    }

    @Test fun `lowercase spaced reply from a clone is decoded`() {
        val fake = FakeElm().apply { overrides["010C"] = "41 0c 1a f8" }
        assertFloat(1726f, runBlocking { elmFor(fake).readPidRaw(Pid.RPM) }.first)
    }

    @Test fun `echo and SEARCHING lines are stripped from the reply`() {
        val fake = FakeElm().apply {
            pidData["0C"] = "1AF8"; echo = true; printSearching = true
        }
        val r = runBlocking { elmFor(fake).send("0100", 2000) }
        assertTrue("reply was: $r", r.startsWith("4100"))
        assertFalse(r.uppercase().contains("SEARCHING"))
        assertFalse(r.lines().any { it == "0100" })
    }

    // ============================================================= القراءة الدفعية

    @Test fun `batch read on CAN uses a single command`() {
        val (fake, elm) = connected()
        val res = runBlocking { elm.readPids(listOf(Pid.RPM, Pid.SPEED, Pid.COOLANT)) }
        assertEquals(listOf("010C0D051"), fake.log.toList())
        assertEquals(listOf(Pid.RPM, Pid.SPEED, Pid.COOLANT), res.map { it.first })
        assertFloat(1726f, res[0].second.first)
        assertFloat(60f, res[1].second.first)
        assertFloat(83f, res[2].second.first)
    }

    @Test fun `ECU that does not merge replies falls back to single reads and disables batching`() {
        val (fake, elm) = connected({ mergeBatch = false })
        val wanted = listOf(Pid.RPM, Pid.SPEED, Pid.COOLANT)
        repeat(5) {
            val res = runBlocking { elm.readPids(wanted) }
            // القيم صحيحة دائماً رغم أن الرد الدفعي ناقص
            assertFloat(1726f, res[0].second.first)
            assertFloat(60f, res[1].second.first)
            assertFloat(83f, res[2].second.first)
        }
        val batchCommands = fake.log.count { it.length > 5 && it.startsWith("01") }
        assertEquals("batching must stop after 3 incomplete replies", 3, batchCommands)
    }

    @Test fun `batch read keeps per sensor validation`() {
        val (_, elm) = connected({ pidData["42"] = "4E20" })   // جهد 20V غير معقول
        val res = runBlocking { elm.readPids(listOf(Pid.RPM, Pid.VOLTS)) }.toMap()
        assertFloat(1726f, res[Pid.RPM]!!.first)
        assertNull(res[Pid.VOLTS]!!.first)
    }

    @Test fun `unsupported sensor in a batch yields null without breaking the others`() {
        val (_, elm) = connected()
        val res = runBlocking { elm.readPids(listOf(Pid.RPM, Pid.OIL_TEMP)) }.toMap()
        assertFloat(1726f, res[Pid.RPM]!!.first)
        assertNull(res[Pid.OIL_TEMP]!!.first)
    }

    @Test fun `two rows of the same pid are cut from one reply and the pid is requested once`() {
        // PID 24: البايتان AB نسبة لامدا (0x8000 = 1.0) و CD الجهد (0x8000 = 4.0 V)
        val (fake, elm) = connected({ pidData["24"] = "80008000" })
        val res = runBlocking {
            elm.readPids(listOf(Pid.O2_WIDE_LAMBDA_1, Pid.O2_WIDE_VOLT_1))
        }.toMap()
        assertFloat(1f, res[Pid.O2_WIDE_LAMBDA_1]!!.first)
        assertFloat(4f, res[Pid.O2_WIDE_VOLT_1]!!.first)
        val requests = fake.log.filter { it.startsWith("01") }
        assertEquals("the pid must be asked once", 1, requests.size)
        assertEquals("the request must carry the pid once", 1, requests[0].count { it == '2' })
    }

    @Test fun `a pid shared by several rows is not repeated in the batch command`() {
        val (fake, elm) = connected({ pidData["24"] = "80008000" })
        runBlocking {
            elm.readPids(listOf(Pid.RPM, Pid.O2_WIDE_LAMBDA_1, Pid.O2_WIDE_VOLT_1))
        }
        val batch = fake.log.first { it.startsWith("010C") }
        assertTrue("the batch must start with the two pids", batch.startsWith("010C24"))
        assertEquals("the shared pid must not be repeated", 1, Regex("24").findAll(batch).count())
    }

    @Test fun `fuel system status is read as two bytes one per bank`() {
        val (fake, elm) = connected({ pidData["03"] = "0201" })
        val res = runBlocking { elm.readPids(listOf(Pid.FUEL_SYSTEM_1, Pid.FUEL_SYSTEM_2)) }.toMap()
        assertFloat(2f, res[Pid.FUEL_SYSTEM_1]!!.first)
        assertFloat(1f, res[Pid.FUEL_SYSTEM_2]!!.first)
        assertEquals("the pid must be asked once", 1, fake.log.count { it.startsWith("0103") })
    }

    @Test fun `rows without a published formula keep their raw bytes but no number`() {
        val (_, elm) = connected({ pidData["69"] = "01020304050607" })
        val res = runBlocking { elm.readPids(listOf(Pid.EGR_DIESEL)) }.toMap()
        assertNull("no standard formula means no value", res[Pid.EGR_DIESEL]!!.first)
        assertTrue("the raw bytes are kept as evidence", res[Pid.EGR_DIESEL]!!.second.isNotEmpty())
    }

    // ================================================================ الدعم

    @Test fun `supported PIDs from a raw bitmask`() {
        // BE1FA813: آخر بت = 1 فيُسأل النطاق التالي (0120) وهنا لا يدعم شيئاً
        val fake = FakeElm().apply {
            overrides["0100"] = "4100BE1FA813"
            overrides["0120"] = "412000000000"
        }
        val got = runBlocking { elmFor(fake).readSupportedPids() }
        assertEquals(
            setOf("01", "03", "04", "05", "06", "07", "0C", "0D", "0E", "0F", "10", "11", "13", "15", "1C", "1F"),
            got,
        )
    }

    @Test fun `supported PIDs across several ranges`() {
        val fake = FakeElm().apply {
            listOf("04", "05", "0C", "0D", "11", "1F", "21", "2F", "31", "42", "46", "5C").forEach { pidData[it] = "00" }
        }
        val got = runBlocking { elmFor(fake).readSupportedPids() }
        assertEquals(
            setOf("04", "05", "0C", "0D", "11", "1F", "21", "2F", "31", "42", "46", "5C"),
            got,
        )
    }

    @Test fun `supported ids for mode 09 and unsupported mode`() {
        val fake = FakeElm().apply { overrides["0900"] = "490041000000" }
        assertEquals(listOf(2, 8), runBlocking { elmFor(fake).readSupportedIds("09") })
        assertNull(runBlocking { elmFor(fake).readSupportedIds("08") })   // NO DATA = الوضع غير مدعوم
    }

    // ================================================================ الأعطال

    @Test fun `stored codes on CAN`() {
        val fake = FakeElm().apply { dtcs["03"] = listOf("0133", "0420") }
        assertEquals(listOf("P0133", "P0420"), runBlocking { elmFor(fake).readDtcs("03") })
    }

    @Test fun `CAN count byte limits parsing and zero padding is skipped`() {
        val fake = FakeElm().apply {
            overrides["03"] = "43030133" + "0000" + "0420"      // 3 مقاطع، أحدها فارغ
            overrides["07"] = "470101330420"                     // العدد 1 لكن هناك مقطعان
        }
        assertEquals(listOf("P0133", "P0420"), runBlocking { elmFor(fake).readDtcs("03") })
        assertEquals(listOf("P0133"), runBlocking { elmFor(fake).readDtcs("07") })
    }

    @Test fun `empty answer means no codes while NO DATA on mode 03 means read failure`() {
        val fake = FakeElm().apply { dtcs["03"] = emptyList() }
        assertEquals(emptyList<String>(), runBlocking { elmFor(fake).readDtcs("03") })

        val failing = FakeElm()   // لا ردّ على 03: فشل وليس «لا أعطال»
        assertNull(runBlocking { elmFor(failing).readDtcs("03") })
    }

    @Test fun `NO DATA on pending mode means no pending codes but errors stay failures`() {
        val noData = FakeElm()
        assertEquals(emptyList<String>(), runBlocking { elmFor(noData).readDtcs("07") })

        val unable = FakeElm().apply { overrides["07"] = "UNABLE TO CONNECT" }
        assertNull(runBlocking { elmFor(unable).readDtcs("07") })
    }

    @Test fun `stored codes on a non CAN protocol have no count byte`() {
        val fake = FakeElm('3').apply {
            pidData["0C"] = "1AF8"
            dtcs["03"] = listOf("0133", "0420", "0671", "C100")
        }
        val elm = elmFor(fake)
        assertTrue(runBlocking { elm.init() })
        assertEquals(listOf("P0133", "P0420", "P0671", "U0100"), runBlocking { elm.readDtcs("03") })
    }

    @Test fun `duplicate codes are reported once`() {
        val fake = FakeElm().apply { dtcs["03"] = listOf("0133", "0133") }
        assertEquals(listOf("P0133"), runBlocking { elmFor(fake).readDtcs("03") })
    }

    @Test fun `clear codes succeeds only on positive response`() {
        assertTrue(runBlocking { elmFor(FakeElm()).clearDtcs() })
        val refused = FakeElm().apply { overrides["04"] = "NO DATA" }
        assertFalse(runBlocking { elmFor(refused).clearDtcs() })
    }

    @Test fun `DTC letters and digits follow the SAE mapping`() {
        assertEquals("P0133", decodeDtc("0133"))
        assertEquals("P2000", decodeDtc("2000"))
        assertEquals("C0123", decodeDtc("4123"))
        assertEquals("B1ABC", decodeDtc("9ABC"))
        assertEquals("U0100", decodeDtc("C100"))
        assertEquals("U3FFF", decodeDtc("FFFF"))
    }

    // ================================================================ الحالة

    @Test fun `status for a gasoline car with one incomplete monitor`() {
        // A=82: لمبة + عدد 2 | B=07: ثلاثة مراقبات مستمرة، مكتملة | C=65 و D=04: التبخير غير مكتمل
        val fake = FakeElm().apply { overrides["0101"] = "41018207" + "6504" }
        val s = runBlocking { elmFor(fake).readStatus() }!!
        assertTrue(s.mil)
        assertEquals(2, s.dtcCount)
        assertEquals(11, s.monitors.size)
        assertEquals(6, s.monitors.count { it.status == 2 })
        assertEquals(4, s.monitors.count { it.status == 0 })
        assertEquals(listOf(R.string.mon_evap), s.monitors.filter { it.status == 1 }.map { it.nameRes })
        assertFalse(s.monitorsComplete)
        assertTrue(s.monitorsIncomplete)
    }

    @Test fun `status without lamp and all monitors complete`() {
        val fake = FakeElm().apply { overrides["0101"] = "41010007" + "6500" }
        val s = runBlocking { elmFor(fake).readStatus() }!!
        assertFalse(s.mil)
        assertEquals(0, s.dtcCount)
        assertTrue(s.monitorsComplete)
        assertFalse(s.monitorsIncomplete)
    }

    @Test fun `diesel flag switches the monitor names`() {
        // B=0F: بت 3 = ديزل | C=40: فلتر الجسيمات مدعوم
        val fake = FakeElm().apply { overrides["0101"] = "4101000F" + "4000" }
        val s = runBlocking { elmFor(fake).readStatus() }!!
        assertTrue(s.monitors.any { it.nameRes == R.string.mon_dpf && it.status == 2 })
        assertTrue(s.monitors.none { it.nameRes == R.string.mon_catalyst })
    }

    @Test fun `status is null when the unit does not answer`() {
        assertNull(runBlocking { elmFor(FakeElm()).readStatus() })
    }

    // ============================================================ التجميد / VIN

    @Test fun `freeze frame requires the frame number to match`() {
        val ok = FakeElm().apply { overrides["020C00"] = "420C001AF8" }
        assertFloat(1726f, runBlocking { elmFor(ok).readFreezeFrame(Pid.RPM) })

        val wrongFrame = FakeElm().apply { overrides["020C00"] = "420C011AF8" }
        assertNull(runBlocking { elmFor(wrongFrame).readFreezeFrame(Pid.RPM) })
    }

    @Test fun `VIN from a multi frame CAN reply`() {
        val fake = FakeElm().apply { vin = "WAUZZZ8T8BA012345" }
        assertEquals("WAUZZZ8T8BA012345", runBlocking { elmFor(fake).readVin() })
    }

    @Test fun `VIN from a non CAN multi line reply`() {
        val fake = FakeElm('3').apply { vin = "WAUZZZ8T8BA012345"; pidData["0C"] = "1AF8" }
        val elm = elmFor(fake)
        assertTrue(runBlocking { elm.init() })
        assertEquals("WAUZZZ8T8BA012345", runBlocking { elm.readVin() })
    }

    @Test fun `VIN is null when unsupported or incomplete`() {
        assertNull(runBlocking { elmFor(FakeElm()).readVin() })
        val short = FakeElm().apply { overrides["0902"] = "0\r0: 49 02 01 57 41 55" }
        assertNull(runBlocking { elmFor(short).readVin() })
    }

    // ============================================================ انقطاع الاتصال

    @Test fun `silent device throws after the configured number of consecutive timeouts`() {
        val fake = FakeElm().apply { silent = true }
        val elm = elmFor(fake, maxTimeouts = 3)
        runBlocking {
            assertEquals("", elm.send("ATI", 30))
            assertEquals("", elm.send("ATI", 30))
            try {
                elm.send("ATI", 30)
                fail("third consecutive timeout must throw")
            } catch (e: DeviceUnresponsiveException) {
                assertEquals(3, e.timeouts)
            }
        }
        assertEquals(3, elm.consecutiveTimeouts)
    }

    @Test fun `any complete reply resets the timeout counter`() {
        val fake = FakeElm()
        val elm = elmFor(fake, maxTimeouts = 3)
        runBlocking {
            fake.silent = true
            elm.send("ATI", 30); elm.send("ATI", 30)
            assertEquals(2, elm.consecutiveTimeouts)
            fake.silent = false
            elm.send("ATRV", 500)
            assertEquals(0, elm.consecutiveTimeouts)
            fake.silent = true
            elm.send("ATI", 30); elm.send("ATI", 30)    // لا استثناء: العدّاد بدأ من جديد
        }
        assertEquals(2, elm.consecutiveTimeouts)
    }

    @Test fun `NO DATA replies never count as timeouts`() {
        val fake = FakeElm()
        val elm = elmFor(fake, maxTimeouts = 2)
        runBlocking { repeat(30) { assertEquals("NO DATA", elm.send("0900", 500)) } }
        assertEquals(0, elm.consecutiveTimeouts)
    }

    @Test fun `a reply without the prompt counts as a timeout`() {
        val fake = FakeElm().apply { noPrompt = true; pidData["0C"] = "1AF8" }
        val elm = elmFor(fake, maxTimeouts = 3)
        runBlocking {
            elm.query("01", "0C", 30); elm.query("01", "0C", 30)
            try {
                elm.query("01", "0C", 30)
                fail("expected DeviceUnresponsiveException")
            } catch (_: DeviceUnresponsiveException) {
            }
        }
    }

    @Test fun `high level reads surface a dead device instead of returning null forever`() {
        val fake = FakeElm().apply { silent = true }
        val elm = elmFor(fake, maxTimeouts = 3)
        var thrown = false
        runBlocking {
            try {
                repeat(10) { elm.query("01", "0C", 20) }
            } catch (_: DeviceUnresponsiveException) {
                thrown = true
            }
        }
        assertTrue(thrown)
        assertEquals(3, fake.log.size)   // توقفنا عند الحد ولم نواصل الطرق على جهاز ميت
    }

    @Test fun `oversized reply is an error not a memory problem`() {
        val fake = FakeElm().apply {
            noPrompt = true
            overrides["ATI"] = "A".repeat(20_000)
        }
        val elm = elmFor(fake)
        try {
            runBlocking { elm.send("ATI", 2000) }
            fail("expected IOException")
        } catch (e: IOException) {
            assertFalse(e is DeviceUnresponsiveException)
        }
    }

    // ================================================================ التزامن

    @Test fun `parallel commands never mix their replies`() {
        val fake = FakeElm().apply { latencyMs = 2 }
        repeat(50) { fake.overrides["ATX$it"] = "R$it" }
        val elm = elmFor(fake)
        val results = runBlocking {
            (0 until 50).map { i -> async(kotlinx.coroutines.Dispatchers.Default) { i to elm.send("ATX$i", 2000) } }.awaitAll()
        }
        for ((i, r) in results) assertEquals("R$i", r)
        assertEquals("commands must be serialized on the link", 1, fake.maxInFlight)
    }
}
