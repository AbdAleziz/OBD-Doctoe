package com.obddoctor.obd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/**
 * محرك بروتوكول ELM327 فوق بلوتوث أو واي فاي.
 *
 * لماذا هذا مكتوب بهذه الطريقة (دقة القراءة):
 *  - كل الأوامر متسلسلة عبر Mutex حتى لا يختلط الرد مع الطلب التالي.
 *  - الرد يُقرأ حتى محفّز '>' مع مهلة قابلة للضبط، ويُنظَّف من echo و"SEARCHING".
 *  - لا تُقبل أي قيمة إلا بعد مطابقة بايت الوضع (41/42/43...) ومعرّف الحساس (0C...)،
 *    فالبيانات المرتجعة من إطار غير مطابق تُهمَل.
 *  - الردود متعددة الإطارات (ISO 15765-4 / ISO-TP) تُدمج قبل التحليل.
 *  - كل قيمة تُختبر على حدودها المعقولة، والقيم خارجها تُعتبر غير صالحة.
 */
class Elm327(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClose: () -> Unit,
    /** بروتوكول نجح في اتصال سابق بهذا الجهاز (رقم 1..C): يتخطى البحث التلقائي البطيء. */
    private val preferredProtocol: String? = null,
) {
    private val lock = Mutex()

    /**
     * عدّاد الردود: إضافة رقم "1" بعد طلب الوضع 01 (مثل 010C1) تقول للجهاز أن ينتظر رداً واحداً فقط
     * ويرجع فوراً، بدل انتظار مهلة ATST (~200ms) في كل طلب. هذا أكبر مكسب في سرعة القراءة.
     * يُفعَّل فقط إذا اجتاز الجهاز اختباراً في التهيئة (بعض النسخ المقلّدة ترد بـ "?").
     */
    private var fastCount = false
    private fun pidCmd(cmd: String) = if (fastCount) cmd + "1" else cmd

    var protocolLabel: String = ""; private set

    /** رقم البروتوكول الحالي (مثل "6") لحفظه وإعادة استخدامه في الاتصال التالي. */
    val protocolCode: String? get() = protocolDigit()?.toString()
    var moduleVoltage: Float? = null; private set
    var ecuAddress: String = "7E0"; private set
    var lastRaw: String = ""; private set

    // ------------------------------------------------------------------ إرسال

    suspend fun send(cmd: String, timeoutMs: Long = 2500): String =
        lock.withLock { sendLocked(cmd, timeoutMs) }

    private suspend fun sendLocked(cmd: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val scratch = ByteArray(512)
        // تفريغ بقايا الرد السابق بحد زمني: جهاز يرسل بلا توقف لا يعلّق التطبيق
        val drainEnd = System.currentTimeMillis() + 300
        while (input.available() > 0 && System.currentTimeMillis() < drainEnd) {
            if (input.read(scratch) < 0) break
        }
        output.write((cmd + "\r").toByteArray())
        output.flush()
        val sb = StringBuilder()
        val end = System.currentTimeMillis() + timeoutMs
        var finished = false
        // الجهاز ينهي كل رد بالمحفّز '>' دائماً. لا نتوقف قبله لأن البحث التلقائي
        // عن البروتوكول يطبع SEARCHING... ثم يسكت عدة ثوانٍ قبل الرد الحقيقي.
        while (!finished && System.currentTimeMillis() < end) {
            val avail = input.available()
            if (avail > 0) {
                // قراءة دفعة كاملة بدل بايت بايت (كل read مفرد استدعاء نظام مكلف على البلوتوث)
                val n = input.read(scratch, 0, minOf(avail, scratch.size))
                if (n < 0) throw IOException("انقطع الاتصال بالجهاز")
                for (i in 0 until n) {
                    val ch = (scratch[i].toInt() and 0xFF).toChar()
                    if (ch == '>') { finished = true; break }
                    sb.append(ch)
                }
                // حد أقصى لحجم الرد: جهاز تالف أو خبيث لا يستهلك ذاكرة التطبيق
                if (sb.length > MAX_RESPONSE_CHARS) throw IOException("رد الجهاز أكبر من المعقول")
            } else {
                delay(1)
            }
        }
        sanitize(sb.toString(), cmd).also { lastRaw = it }
    }

    private fun sanitize(raw: String, cmd: String): String =
        raw.split('\r', '\n')
            .map { it.trim().removeSuffix(">").trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.equals(cmd, ignoreCase = true) }
            .filterNot { it.uppercase(Locale.US).startsWith("SEARCHING") }
            .joinToString("\n")

    // ------------------------------------------------------------ تهيئة الاتصال

    suspend fun init(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            sendLocked("ATZ", 6000)          // إعادة ضبط
            sendLocked("ATE0", 2500)         // بدون echo
            sendLocked("ATL0", 2500)         // بدون أرقام أسطر
            sendLocked("ATS0", 2500)         // بدون مسافات
            sendLocked("ATH0", 2500)         // بدون headers
            // بروتوكول محفوظ من اتصال سابق = اتصال فوري؛ وإلا بحث تلقائي (ATSP0)
            val pref = preferredProtocol?.takeIf { it.length == 1 && it[0] in "123456789ABC" }
            sendLocked(if (pref != null) "ATSP$pref" else "ATSP0", 4000)
            sendLocked("ATRV", 2500).let { r ->
                moduleVoltage = Regex("([0-9]+(?:\\.[0-9]+)?)V", RegexOption.IGNORE_CASE)
                    .find(r)?.groupValues?.get(1)?.toFloatOrNull()
            }
            // أول طلب يبدأ البحث التلقائي عن البروتوكول وقد يأخذ ~10 ثواني
            var test = sendLocked("0100", if (pref != null) 5000 else 20000)
            var ok = extractPayload(test, "01", "00") != null
            if (!ok && pref != null) {
                // البروتوكول المحفوظ لم يعد صالحاً (سيارة مختلفة): نرجع للبحث التلقائي
                sendLocked("ATSP0", 4000)
                test = sendLocked("0100", 20000)
                ok = extractPayload(test, "01", "00") != null
            }
            if (ok) {
                // البروتوكول يُعرف فقط بعد نجاح أول اتصال
                protocolLabel = sendLocked("ATDPN", 2500).trim()
                applyEcuLocked(ecuAddress)
                // اختبار عدّاد الردود: إن لم يفهمه الجهاز (؟) نبقى على الطريقة العادية
                val probe = sendLocked("01001", 3000)
                fastCount = !isFailure(probe) && extractPayload(probe, "01", "00") != null
            }
            ok
        }
    }

    /** يحدد وحدة التحكم (ECU) التي ستُقرأ منها البيانات. */
    suspend fun setEcu(address: String) = lock.withLock { applyEcuLocked(address) }

    private suspend fun applyEcuLocked(address: String) {
        ecuAddress = address
        // عناوين بصيغة 3 خانات (7E0 / 7E8) صالحة لـ CAN بمعرّف 11 بت فقط. على بقية البروتوكولات
        // (J1850 وISO 9141 وKWP وCAN بمعرّف 29 بت) تُفسد الاتصال فتفشل كل القراءات،
        // لذلك نترك عنونة الجهاز الافتراضية كما هي.
        if (!isCan11()) return
        sendLocked("ATSH$address", 2000)
        if (address == "7DF") {
            sendLocked("ATAR", 2000)                       // استقبال من كل الوحدات
        } else {
            // الرد يأتي من العنوان + 8 (7E0 -> 7E8). نقبله وحده كي لا يختلط مع وحدة ثانية.
            val reply = (address.toInt(16) + 8).toString(16).uppercase(Locale.US)
            sendLocked("ATCRA$reply", 2000)
        }
    }

    /** رقم البروتوكول من ATDPN (يرجع مثل A6 عند الاكتشاف التلقائي أو 6 عند التحديد اليدوي). */
    private fun protocolDigit(): Char? {
        val s = protocolLabel.trim().uppercase(Locale.US)
        // "A6" = بحث تلقائي ووجد 6، و"6" = محدد يدوياً. أي نص آخر (مثل AUTO) لا يُعد رقم بروتوكول.
        val d = if (s.length >= 2 && s[0] == 'A') s[1] else s.firstOrNull()
        return d?.takeIf { it in HEX_DIGITS }
    }

    /** هل البروتوكول CAN (ISO 15765-4)؟ يحدد شكل رد الأكواد. */
    private fun isCan(): Boolean {
        val c = protocolDigit() ?: return true
        return c in '6'..'9'
    }

    /** CAN بمعرّف 11 بت (البروتوكولان 6 و8): الحالة الوحيدة التي تقبل عناوين مثل 7E0. */
    private fun isCan11(): Boolean {
        val c = protocolDigit() ?: return true
        return c == '6' || c == '8'
    }

    // -------------------------------------------------------------- قراءة PID

    /**
     * يرجع البايتات بعد ترويسة الرد (وضع + معرّف)، أو null إذا لم يطابق الرد.
     */
    suspend fun query(mode: String, pid: String, timeoutMs: Long = 2500): String? {
        // عدّاد الردود للوضع 01 فقط؛ الأوضاع متعددة الإطارات (06/09) تُترك كما هي
        val r = send(if (mode == "01") pidCmd(mode + pid) else mode + pid, timeoutMs)
        if (isFailure(r)) return null
        return extractPayload(r, mode, pid)
    }

    /** يقرأ الحساس ويعيد القيمة (أو null إن لم تصح) مع السداس العشري الخام للتأكد من الدقة. */
    suspend fun readPidRaw(p: Pid): Pair<Float?, String> {
        val raw = send(pidCmd("01" + p.id), 1500)
        if (isFailure(raw)) return null to ""
        val hex = extractPayload(raw, "01", p.id) ?: return null to hexOf(raw)
        return decode(p, hex) to hexOf(raw)
    }

    // ----------------------------------------------------- قراءة دفعية (CAN فقط)

    private var batchEnabled = true
    private var batchFails = 0

    /**
     * يقرأ عدة حساسات: على CAN يطلب حتى 6 حساسات بأمر واحد (مثل 010C0D05) فيوفّر رحلات ذهاب وإياب.
     * لكل حساس نفس التحقق الكامل (مطابقة المعرّف + الطول + الحدود). أي حساس لم يرد في الرد الدفعي
     * يُقرأ منفرداً، وإذا ثبت أن السيارة لا تدمج الردود يتعطل الوضع الدفعي تلقائياً ونرجع للمنفرد.
     * النتيجة بنفس ترتيب الطلب، وكل عنصر مثل [readPidRaw].
     */
    suspend fun readPids(pids: List<Pid>): List<Pair<Pid, Pair<Float?, String>>> {
        val out = HashMap<Pid, Pair<Float?, String>>()
        if (batchEnabled && isCan()) {
            for (chunk in pids.chunked(6)) {
                if (chunk.size < 2) continue
                val got = readBatch(chunk)
                // رد ناقص = الوحدة لا تدمج الردود في رسالة واحدة: بعد 3 مرات متتالية نوقف الدفعي
                if (got.size < chunk.size) { if (++batchFails >= 3) batchEnabled = false } else batchFails = 0
                out.putAll(got)
            }
        }
        return pids.map { p -> p to (out[p] ?: readPidRaw(p)) }
    }

    private suspend fun readBatch(chunk: List<Pid>): Map<Pid, Pair<Float?, String>> {
        val raw = send(pidCmd("01" + chunk.joinToString("") { it.id }), 2000)
        if (isFailure(raw)) return emptyMap()
        val byId = chunk.associateBy { it.id }
        val out = HashMap<Pid, Pair<Float?, String>>()
        for (m in parseMessages(raw)) {
            if (!m.startsWith("41")) continue
            var pos = 2
            while (pos + 2 <= m.length) {
                // نمشي على الرد: معرّف ثم بايتاته حسب جدول الحساسات؛ معرّف غير متوقع = نتوقف ولا نخمّن
                val p = byId[m.substring(pos, pos + 2)] ?: break
                val end = pos + 2 + p.bytes * 2
                if (end > m.length) break
                val data = m.substring(pos + 2, end)
                if (!data.all { it in HEX_DIGITS }) break
                out[p] = decode(p, data) to ("41" + p.id + data)
                pos = end
            }
        }
        return out
    }

    /**
     * يحوّل البايتات إلى قيمة بعد التحقق من الطول والمعادلة وحدود المعقولية.
     * أي رد مبتور أو تالف يرجع null بدل رقم خاطئ.
     */
    private fun decode(p: Pid, hex: String): Float? {
        val bytes = hexBytes(hex, p.bytes) ?: return null
        val v = try { p.calc(bytes) } catch (e: Exception) { return null }
        if (v.isNaN() || v.isInfinite()) return null
        // حدود المعقولية: أي رقم خارجها بيانات تالفة
        if (v < p.min || v > p.max) return null
        return v
    }

    /** أول [count] بايت من نص سداسي عشري، أو null إن كان قصيراً أو فيه محارف غير سداسية. */
    private fun hexBytes(hex: String, count: Int): List<Int>? {
        if (hex.length < count * 2) return null
        val out = ArrayList<Int>(count)
        for (i in 0 until count) {
            val pair = hex.substring(i * 2, i * 2 + 2)
            if (!pair.all { it in HEX_DIGITS }) return null
            out += pair.toInt(16)
        }
        return out
    }

    // ------------------------------------------------------- الحساسات المدعومة

    /** يقرأ خرائط الدعم (0100, 0120, 0140...) ويرجع معرّفات الحساسات التي تدعمها الوحدة. */
    suspend fun readSupportedPids(): Set<String> {
        val out = mutableSetOf<String>()
        var base = 0x00
        while (base <= 0xE0) {
            val idHex = String.format(Locale.US, "%02X", base)
            val hex = query("01", idHex, 3000) ?: break
            val b = hexBytes(hex, 4) ?: break
            val mask = (b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()
            for (i in 0 until 32) {
                if ((mask and (1L shl (31 - i))) != 0L) {
                    val pid = base + i + 1
                    // آخر بت في كل نطاق يعني "النطاق التالي مدعوم" وليس حساساً
                    if (pid % 0x20 != 0) out += String.format(Locale.US, "%02X", pid)
                }
            }
            if ((mask and 1L) == 0L) break
            base += 0x20
        }
        return out
    }

    // --------------------------------------------------------------- الأعطال

    /**
     * mode: "03" أكواد مخزنة، "07" قيد الانتظار.
     *
     * يرجع null إذا فشلت القراءة (الوحدة لم ترد أو ردت بخطأ) كي لا يُعرض الفشل كأنه «لا أعطال».
     * القائمة الفارغة تعني أن الوحدة ردّت فعلاً وأكدت عدم وجود أكواد.
     */
    suspend fun readDtcs(mode: String): List<String>? {
        val raw = send(mode, 8000)
        if (isFailure(raw)) {
            // الوضع 07: كثير من السيارات ترد NO DATA عندما لا توجد أكواد قيد الانتظار
            val u = raw.uppercase(Locale.US)
            val onlyNoData = u.contains("NO DATA") && listOf("ERROR", "UNABLE", "STOPPED", "?").none { u.contains(it) }
            return if (mode == "07" && onlyNoData) emptyList() else null
        }
        val tag = (mode.toInt(16) + 0x40).toString(16).uppercase(Locale.US)
        val can = isCan()
        val codes = mutableListOf<String>()
        var answered = false
        for (m in parseMessages(raw)) {
            if (!m.startsWith(tag)) continue
            answered = true
            var h = m.substring(tag.length)
            var limit = Int.MAX_VALUE
            if (can) {
                // CAN: بايت عدد الأكواد ثم كل كود على بايتين
                if (h.length < 2) continue
                limit = h.substring(0, 2).toIntOrNull(16) ?: continue
                h = h.substring(2)
            }
            // غير CAN: لا يوجد بايت عدد، والفراغ مملوء بـ 0000
            var pos = 0
            var n = 0
            while (n < limit && pos + 4 <= h.length) {
                val chunk = h.substring(pos, pos + 4)
                pos += 4
                n++
                if (chunk != "0000" && chunk.all { it in HEX_DIGITS }) codes += decodeDtc(chunk)
            }
        }
        return if (answered) codes.distinct() else null
    }

    suspend fun clearDtcs(): Boolean {
        val raw = send("04", 8000)
        return parseMessages(raw).any { it.startsWith("44") }
    }

    // --------------------------------------------------------------- الفحص

    /** حالة مراقب واحد: 0 غير مدعوم، 1 غير جاهز، 2 جاهز. */
    data class Monitor(val name: String, val status: Int)

    data class Status(
        val mil: Boolean,
        val dtcCount: Int,
        val monitors: List<Monitor>,
    ) {
        private val supported get() = monitors.filter { it.status != 0 }
        val monitorsComplete get() = supported.isNotEmpty() && supported.all { it.status == 2 }
        val monitorsIncomplete get() = supported.any { it.status == 1 }
    }

    /** نوع الاشتعال (ديزل/بنزين) كما أعلنته الوحدة في 0101؛ يلزم لتفسير 0141. */
    private var diesel = false

    /** يحوّل بايتات الجاهزية (A..D) إلى قائمة مراقبات. للـ 0141: «مدعوم» تعني «مفعّل في هذه الدورة». */
    private fun parseMonitors(b: List<Int>, diesel: Boolean): List<Monitor> {
        fun mon(name: String, supported: Boolean, incomplete: Boolean) =
            Monitor(name, if (!supported) 0 else if (incomplete) 1 else 2)

        val monitors = mutableListOf<Monitor>()
        // البايت B: بتات 0..2 مدعوم، بتات 4..6 غير مكتمل (مشتركة بين البنزين والديزل)
        monitors += mon("كشف الاحتراق العشوائي", (b[1] and 0x01) != 0, (b[1] and 0x10) != 0)
        monitors += mon("نظام الوقود", (b[1] and 0x02) != 0, (b[1] and 0x20) != 0)
        monitors += mon("المكوّنات الشاملة", (b[1] and 0x04) != 0, (b[1] and 0x40) != 0)

        val names = if (diesel) {
            listOf("محفّز NMHC", "معالجة NOx / SCR", "", "ضغط التيربو", "", "حساس العادم", "فلتر الجسيمات", "EGR / VVT")
        } else {
            listOf("الكتلايزر", "الكتلايزر المسخّن", "نظام تبخير الوقود", "الهواء الثانوي",
                "مكيف الهواء", "حساس الأوكسجين", "تسخين حساس الأوكسجين", "EGR / VVT")
        }
        for (i in 0 until 8) {
            if (names[i].isEmpty()) continue
            monitors += mon(names[i], (b[2] and (1 shl i)) != 0, (b[3] and (1 shl i)) != 0)
        }
        return monitors
    }

    /** Mode 01 PID 01: لمبة المحرك + عدد الأكواد + جاهزية المراقبات (بايتات A..D). */
    suspend fun readStatus(): Status? {
        val hex = query("01", "01") ?: return null
        val b = hexBytes(hex, 4) ?: return null
        diesel = (b[1] and 0x08) != 0
        return Status(
            mil = (b[0] and 0x80) != 0,
            dtcCount = b[0] and 0x7F,
            monitors = parseMonitors(b, diesel),
        )
    }

    /** Mode 01 PID 41: جاهزية المراقبات في دورة القيادة الحالية. يُستدعى بعد readStatus. */
    suspend fun readMonitorsThisCycle(): List<Monitor>? {
        val hex = query("01", "41") ?: return null
        val b = hexBytes(hex, 4) ?: return null
        return parseMonitors(b, diesel)
    }

    // ------------------------------------------------------- خرائط الدعم (06/08/09)

    /** يقرأ خرائط الدعم للوضع [mode] (00, 20, 40...) ويرجع المعرّفات المدعومة، أو null إن لم يدعمه. */
    suspend fun readSupportedIds(mode: String): List<Int>? {
        val out = mutableListOf<Int>()
        var base = 0x00
        while (base <= 0xE0) {
            val idHex = String.format(Locale.US, "%02X", base)
            val hex = query(mode, idHex, 3000)
            val b = hex?.let { hexBytes(it, 4) }
            if (b == null) return if (base == 0) null else out
            val mask = (b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()
            for (i in 0 until 32) {
                if ((mask and (1L shl (31 - i))) != 0L) {
                    val id = base + i + 1
                    if (id % 0x20 != 0) out += id
                }
            }
            if ((mask and 1L) == 0L) break
            base += 0x20
        }
        return out
    }

    /** نتيجة اختبار واحد من الوضع 06. القيم خام (بدون تحويل وحدات)، والحكم بمقارنتها بالحدّين. */
    data class MonitorTest(val mid: Int, val tid: Int, val value: Int, val min: Int, val max: Int) {
        val failed get() = value < min || value > max
    }

    /**
     * Mode 06: نتائج اختبارات المراقبة الذاتية (CAN). كل اختبار 9 بايت:
     * MID, TID, UASID, القيمة(2), الحد الأدنى(2), الحد الأعلى(2).
     * يرجع null إن لم تدعم السيارة الوضع 06.
     */
    suspend fun readMode06(): List<MonitorTest>? {
        val mids = readSupportedIds("06") ?: return null
        val out = mutableListOf<MonitorTest>()
        val deadline = System.currentTimeMillis() + 25_000
        for (mid in mids.take(48)) {
            if (System.currentTimeMillis() > deadline) break
            val midHex = String.format(Locale.US, "%02X", mid)
            val raw = send("06$midHex", 2500)
            if (isFailure(raw)) continue
            val tag = "46$midHex"
            for (m in parseMessages(raw)) {
                val i = m.indexOf(tag)
                if (i !in 0..8 || i % 2 != 0) continue
                val data = m.substring(i + 2)
                var pos = 0
                while (pos + 18 <= data.length) {
                    val chunk = hexBytes(data.substring(pos), 9) ?: break
                    pos += 18
                    if (chunk[0] != mid) continue
                    val signed = chunk[2] >= 0x80
                    fun w(hi: Int, lo: Int): Int {
                        val v = (hi shl 8) or lo
                        return if (signed) v.toShort().toInt() else v
                    }
                    val t = MonitorTest(mid, chunk[1], w(chunk[3], chunk[4]), w(chunk[5], chunk[6]), w(chunk[7], chunk[8]))
                    if (out.none { it.mid == t.mid && it.tid == t.tid }) out += t
                }
            }
        }
        return out
    }

    /**
     * Mode 09 PID 08: عدّادات الأداء أثناء الاستخدام (بنزين). كل عنصر 2 بايت بعد بايت العدد.
     * يرجع قائمة (اسم, قيمة) أو null إن تعذّرت القراءة.
     */
    suspend fun readPerformanceCounters(): List<Pair<String, Int>>? {
        val hex = query("09", "08", 4000) ?: return null
        val head = hexBytes(hex, 1) ?: return null
        val names = listOf(
            "OBDCOND" to "مرات اكتمال ظروف الفحص", "IGNCNTR" to "عدد مرات تشغيل المحرك",
            "CATCOMP1" to "الكتلايزر 1: اكتمل", "CATCOND1" to "الكتلايزر 1: ظروف الفحص",
            "CATCOMP2" to "الكتلايزر 2: اكتمل", "CATCOND2" to "الكتلايزر 2: ظروف الفحص",
            "O2SCOMP1" to "حساس الأوكسجين 1: اكتمل", "O2SCOND1" to "حساس الأوكسجين 1: ظروف الفحص",
            "O2SCOMP2" to "حساس الأوكسجين 2: اكتمل", "O2SCOND2" to "حساس الأوكسجين 2: ظروف الفحص",
            "EGRCOMP" to "EGR/VVT: اكتمل", "EGRCOND" to "EGR/VVT: ظروف الفحص",
            "AIRCOMP" to "الهواء الثانوي: اكتمل", "AIRCOND" to "الهواء الثانوي: ظروف الفحص",
            "EVAPCOMP" to "تبخير الوقود: اكتمل", "EVAPCOND" to "تبخير الوقود: ظروف الفحص",
            "SO2SCOMP1" to "تسخين الأوكسجين 1: اكتمل", "SO2SCOND1" to "تسخين الأوكسجين 1: ظروف الفحص",
            "SO2SCOMP2" to "تسخين الأوكسجين 2: اكتمل", "SO2SCOND2" to "تسخين الأوكسجين 2: ظروف الفحص",
        )
        val body = hex.substring(2)
        val count = minOf(head[0], names.size, body.length / 4)
        if (count <= 0) return null
        val out = ArrayList<Pair<String, Int>>()
        for (i in 0 until count) {
            val b = hexBytes(body.substring(i * 4), 2) ?: break
            out += names[i].second to ((b[0] shl 8) or b[1])
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** Mode 02 - إطار التجميد: قيمة الحساس لحظة تسجيل أول عطل (الإطار 00). */
    suspend fun readFreezeFrame(pid: Pid): Float? {
        // طلب الوضع 02 يحتاج رقم الإطار بعد المعرّف، والرد يعيده: 42 <PID> 00 <بيانات>
        val hex = query("02", pid.id + "00", 3000) ?: return null
        return decode(pid, hex)
    }

    /** Mode 09 PID 02 - رقم الهيكل (17 حرفاً). */
    suspend fun readVin(): String? {
        val raw = send("0902", 5000)
        if (isFailure(raw)) return null
        val tag = "4902"
        val sb = StringBuilder()
        // غير CAN: عدة أسطر كلها تبدأ بـ 4902؛ CAN: رسالة واحدة مدمجة
        for (m in parseMessages(raw)) {
            if (!m.startsWith(tag)) continue
            m.substring(tag.length).chunked(2).forEach { c ->
                val v = c.toIntOrNull(16) ?: return@forEach
                val ch = v.toChar()
                if (ch in 'A'..'Z' || ch in '0'..'9') sb.append(ch)
            }
        }
        return sb.toString().takeIf { it.length >= 17 }?.take(17)
    }

    // ------------------------------------------------------------ أدوات داخلية

    private fun isFailure(r: String): Boolean {
        val u = r.uppercase(Locale.US)
        if (u.isBlank()) return true
        return u.contains("NO DATA") || u.contains("UNABLE") || u.contains("ERROR") ||
            u.contains("STOPPED") || u.contains("?")
    }

    /** يحوّل الرد إلى رسائل hex: كل رسالة إطار واحد أو سلسلة إطارات مرقّمة 0:/1:/... */
    private fun parseMessages(raw: String): List<String> {
        val messages = mutableListOf<StringBuilder>()
        for (line in raw.lines()) {
            val l = line.uppercase(Locale.US).replace(" ", "")
            if (l.isEmpty()) continue
            val framed = Regex("^([0-9A-F]):(.*)$").find(l)
            if (framed != null) {
                val idx = framed.groupValues[1]
                // ELM327 يحذف بايتات ISO-TP (PCI) بنفسه، فلا نقتطع أي بايت من البيانات
                val data = framed.groupValues[2]
                if (idx == "0" || messages.isEmpty()) messages += StringBuilder(data)
                else messages[messages.lastIndex].append(data)
            } else {
                messages += StringBuilder(l)
            }
        }
        return messages.map { it.toString() }
    }

    /** يستخرج حمولة الرد بعد مطابقة بايت الوضع ومعرّف الحساس. */
    private fun extractPayload(raw: String, mode: String, pid: String): String? {
        val tag = (mode.toInt(16) + 0x40).toString(16).uppercase(Locale.US) + pid.uppercase(Locale.US)
        val msgs = parseMessages(raw)
        for (m in msgs) {
            if (m.startsWith(tag)) return m.substring(tag.length)
        }
        // احتياطي: لو ظهرت ترويسة CAN (مثل 7E8 + طول) نبحث عن العلامة على حدود بايت
        for (m in msgs) {
            val i = m.indexOf(tag)
            if (i in 0..8 && i % 2 == 0) return m.substring(i + tag.length)
        }
        return null
    }

    private fun hexOf(raw: String): String = raw.uppercase(Locale.US).replace(Regex("[^0-9A-F]"), "")

    fun close() = onClose()
}

private const val HEX_DIGITS = "0123456789ABCDEF"
private const val MAX_RESPONSE_CHARS = 16_384

/** تحويل كود العطل من صيغة EPA/ISO 15031-6 (كلاوسون). */
fun decodeDtc(hex4: String): String {
    val v = hex4.toInt(16)
    val letter = "PCBU"[v shr 14]
    val d1 = (v shr 12) and 3
    val rest = (v and 0xFFF).toString(16).uppercase(Locale.US).padStart(3, '0')
    return "$letter$d1$rest"
}
