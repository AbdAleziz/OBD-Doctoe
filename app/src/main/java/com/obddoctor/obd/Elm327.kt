package com.obddoctor.obd

import androidx.annotation.StringRes
import com.obddoctor.R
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
    /**
     * عدد المهل المتتالية (انتهت المهلة دون محفّز '>') التي نعتبر بعدها الجهاز مفقوداً. الجهاز السليم
     * ينهي كل رد بـ '>' حتى عند الفشل (NO DATA / UNABLE TO CONNECT)، فالصمت المتكرر يعني أن الوصلة
     * عالقة بلا استثناء (بلوتوث بعيد، واي فاي بلا إنترنت...) وليس أن السيارة لا تجيب.
     */
    private val maxConsecutiveTimeouts: Int = DEFAULT_MAX_CONSECUTIVE_TIMEOUTS,
    /**
     * هل ينهي الجهاز كل رد بالمحفّز '>'؟ أغلب أجهزة BLE لا تفعل، فننهي الرد عند سكون
     * البيانات بدل انتظار المهلة كلها؛ لولا ذلك لانتهت كل مهلة بلا فائدة.
     */
    private val expectPrompt: Boolean = true,
) {
    private val lock = Mutex()

    /** عدد المهل المتتالية الحالي؛ يُصفَّر بأول رد كامل. للقراءة فقط (يُعدَّل داخل القفل). */
    @Volatile var consecutiveTimeouts: Int = 0; private set

    /**
     * عدّاد الردود: إضافة رقم "1" بعد طلب الوضع 01 (مثل 010C1) تقول للجهاز أن ينتظر رداً واحداً فقط
     * ويرجع فوراً، بدل انتظار مهلة ATST (~200ms) في كل طلب. هذا أكبر مكسب في سرعة القراءة.
     * يُفعَّل فقط إذا اجتاز الجهاز اختباراً في التهيئة (بعض النسخ المقلّدة ترد بـ "?").
     */
    private var fastCount = false
    private fun pidCmd(cmd: String) = if (fastCount) cmd + "1" else cmd

    var protocolLabel: String = ""; private set

    /** اسم البروتوكول المقروء من الجهاز (مثل «CAN 11bit / 500k») للعرض. null إن لم يُعرف بعد. */
    val protocolName: String?
        get() = when (protocolDigit()) {
            '1' -> "SAE J1850 PWM (41.6k)"
            '2' -> "SAE J1850 VPW (10.4k)"
            '3' -> "ISO 9141-2"
            '4' -> "ISO 14230-4 KWP (5 baud)"
            '5' -> "ISO 14230-4 KWP (fast)"
            '6' -> "ISO 15765-4 CAN (11 bit, 500k)"
            '7' -> "ISO 15765-4 CAN (29 bit, 500k)"
            '8' -> "ISO 15765-4 CAN (11 bit, 250k)"
            '9' -> "ISO 15765-4 CAN (29 bit, 250k)"
            'A' -> "SAE J1939 CAN (29 bit, 250k)"
            else -> null
        }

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
        var lastData = System.currentTimeMillis()
        // الجهاز ينهي كل رد بالمحفّز '>' دائماً. لا نتوقف قبله لأن البحث التلقائي
        // عن البروتوكول يطبع SEARCHING... ثم يسكت عدة ثوانٍ قبل الرد الحقيقي.
        while (!finished && System.currentTimeMillis() < end) {
            val avail = input.available()
            if (avail > 0) {
                // قراءة دفعة كاملة بدل بايت بايت (كل read مفرد استدعاء نظام مكلف على البلوتوث)
                val n = input.read(scratch, 0, minOf(avail, scratch.size))
                if (n < 0) throw IOException(localized("انقطع الاتصال بالجهاز", "Connection to the device was lost"))
                for (i in 0 until n) {
                    val ch = (scratch[i].toInt() and 0xFF).toChar()
                    if (ch == '>') { finished = true; break }
                    sb.append(ch)
                }
                lastData = System.currentTimeMillis()
                // حد أقصى لحجم الرد: جهاز تالف أو خبيث لا يستهلك ذاكرة التطبيق
                if (sb.length > MAX_RESPONSE_CHARS) throw IOException(localized("رد الجهاز أكبر من المعقول", "The device response is unreasonably large"))
            } else {
                // أجهزة BLE لا ترسل محفّز '>': نعدّ الرد منتهياً بسكون البيانات.
                // الشرط أن تكون بيانات قد وصلت فعلاً: فإن لم يرد الجهاز شيء ننتظر
                // المهلة الكاملة فنعرف أنه صامت بدل أن نحكم برد فارغ.
                if (!expectPrompt && sb.isNotEmpty() &&
                    System.currentTimeMillis() - lastData >= IDLE_GAP_MS
                ) {
                    finished = true
                }
                delay(1)
            }
        }
        if (finished) {
            consecutiveTimeouts = 0
        } else if (++consecutiveTimeouts >= maxConsecutiveTimeouts) {
            // الجهاز صامت: نرمي استثناء ليتعامل معه المستدعي كانقطاع حقيقي بدل عرض «--» للأبد
            throw DeviceUnresponsiveException(consecutiveTimeouts)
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

    /**
     * يقرأ رد PID كاملاً ويعيد حمولته السداسية (من أول بايت للبيانات) مع السداس الخام للرد كله.
     *
     * الرد قد يحمل عدة قياسات (0x24 مثلاً: لامدا ثم جهد)، فالفكّ يترك للصفوف نفسها.
     */
    private suspend fun readPidPayload(p: Pid): Pair<String, String> {
        val raw = send(pidCmd("01" + p.id), 1500)
        if (isFailure(raw)) return "" to ""
        val hex = extractPayload(raw, "01", p.id) ?: return "" to hexOf(raw)
        return hex to hexOf(raw)
    }

    /** يقرأ الحساس ويعيد القيمة (أو null إن لم تصح) مع السداس العشري الخام للتأكد من الدقة. */
    suspend fun readPidRaw(p: Pid): Pair<Float?, String> {
        val (payload, hex) = readPidPayload(p)
        if (payload.isEmpty()) return null to hex
        return decodeRow(p, payload) to hex
    }

    /**
     * يقطع بايتات هذا الصف من حمولة الـ PID ويفكّها.
     *
     * يقرأ ما يحتاجه الصف فقط (offset + bytes) فلا يُرفض صفٌّ كاملٌ لأن بايتات صفٍّ آخر ناقصة،
     * ويرجع null إن كانت بيانات الصف ناقصة أو خارج المدى.
     */
    private fun decodeRow(p: Pid, payloadHex: String): Float? {
        val data = hexBytes(payloadHex, p.offset + p.bytes) ?: return null
        return p.decode(data)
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
        // القياسات المحسوبة داخل التطبيق (مشتقّة) لا تُقرأ من وحدة التحكم أبداً
        val wanted = pids.filter { !it.derived }
        val out = HashMap<Pid, Pair<Float?, String>>()
        // عدة صفوف قد تشترك في PID واحد (0x24 مثلاً: لامدا + جهد)، فنجمّعها:
        // كل PID يُطلب مرة واحدة، وتُقطّع صفوفه من الرد نفسه
        val groups = LinkedHashMap<String, MutableList<Pid>>()
        for (p in wanted) groups.getOrPut(p.id) { ArrayList(1) }.add(p)
        if (batchEnabled && isCan()) {
            for (chunk in groups.entries.chunked(6)) {
                if (chunk.size < 2) continue
                val got = readBatch(chunk)
                // رد ناقص = الوحدة لا تدمج الردود في رسالة واحدة: بعد 3 مرات متتالية نوقف الدفعي
                val expected = chunk.sumOf { it.value.size }
                if (got.size < expected) { if (++batchFails >= 3) batchEnabled = false } else batchFails = 0
                out.putAll(got)
            }
        }
        // ما لم يرد في الرد الدفعي: نقرأه منفرداً — مرة واحدة لكل PID لا لكل صف
        for ((_, rows) in groups) {
            val missing = rows.filter { !out.containsKey(it) }
            if (missing.isEmpty()) continue
            val (payload, hex) = readPidPayload(rows.first())
            for (row in missing) {
                out[row] = (if (payload.isEmpty()) null else decodeRow(row, payload)) to hex
            }
        }
        return wanted.map { p -> p to (out[p] ?: readPidRaw(p)) }
    }

    private suspend fun readBatch(chunk: List<Map.Entry<String, MutableList<Pid>>>): Map<Pid, Pair<Float?, String>> {
        val raw = send(pidCmd("01" + chunk.joinToString("") { it.key }), 2000)
        if (isFailure(raw)) return emptyMap()
        val out = HashMap<Pid, Pair<Float?, String>>()
        for (m in parseMessages(raw)) {
            if (!m.startsWith("41")) continue
            var pos = 2
            while (pos + 2 <= m.length) {
                // نمشي على الرد: معرّف PID ثم بايتاته؛ معرّف غير متوقع = نتوقف ولا نخمّن
                val id = m.substring(pos, pos + 2)
                val rows = chunk.firstOrNull { it.key == id }?.value ?: break
                val end = pos + 2 + rows.maxOf { it.pidBytes } * 2
                if (end > m.length) break
                val data = m.substring(pos + 2, end)
                if (!data.all { it in HEX_DIGITS }) break
                for (row in rows) {
                    val v = decodeRow(row, data)
                    // الصفوف الخامية (بلا صيغة قياسية) لا قيمة لها لكن خامها مفيد للعرض
                    if (v == null && row.hasValue) continue
                    out[row] = v to ("41" + id + data)
                }
                pos = end
            }
        }
        return out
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

    /**
     * يقرأ خرائط الدعم (0100, 0120, 0140...) ويرجع معرّفات الحساسات التي تدعمها الوحدة.
     *
     * النطاقات السبعة القياسية (00, 20, 40, 60, 80, A0, C0) تُقرأ بالترتيب، ويتوقف عند
     * الخريطة التي لا تقول إن نطاقها التالي مدعوم (بيت النطاق التالي = 0).
     */
    suspend fun readSupportedPids(): Set<String> {
        val out = mutableSetOf<String>()
        for (base in PidSupport.RANGES) {
            val idHex = String.format(Locale.US, "%02X", base)
            val hex = query("01", idHex, 3000) ?: break
            val b = hexBytes(hex, 4) ?: break
            out += PidSupport.parseMask(base, b)
            if (!PidSupport.hasNextRange(b)) break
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
    data class Monitor(@StringRes val nameRes: Int, val status: Int)

    data class Status(
        val mil: Boolean,
        val dtcCount: Int,
        val monitors: List<Monitor>,
    ) {
        private val supported get() = monitors.filter { it.status != 0 }
        val monitorsComplete get() = supported.isNotEmpty() && supported.all { it.status == 2 }
        val monitorsIncomplete get() = supported.any { it.status == 1 }
    }

    /**
     * هل السيارة تعمل بالديزل؟ يُعرف من بت «احتراق بالضغط» في PID 01 (0101)،
     * ويمكن تأكيده من PID 51 (نوع الوقود). يلزم لحساب استهلاك الوقود وتفسير 0141.
     */
    var isDiesel: Boolean = false
        private set

    /** يحوّل بايتات الجاهزية (A..D) إلى قائمة مراقبات. للـ 0141: «مدعوم» تعني «مفعّل في هذه الدورة». */
    private fun parseMonitors(b: List<Int>, diesel: Boolean): List<Monitor> {
        fun mon(@StringRes name: Int, supported: Boolean, incomplete: Boolean) =
            Monitor(name, if (!supported) 0 else if (incomplete) 1 else 2)

        val monitors = mutableListOf<Monitor>()
        // البايت B: بتات 0..2 مدعوم، بتات 4..6 غير مكتمل (مشتركة بين البنزين والديزل)
        monitors += mon(R.string.mon_oxid, (b[1] and 0x01) != 0, (b[1] and 0x10) != 0)
        monitors += mon(R.string.mon_fuel_system, (b[1] and 0x02) != 0, (b[1] and 0x20) != 0)
        monitors += mon(R.string.mon_combined, (b[1] and 0x04) != 0, (b[1] and 0x40) != 0)

        //monitor names differ between gasoline and diesel
        val names = if (diesel) {
            listOf(
                R.string.mon_nmhc, R.string.mon_nox_scr, 0, R.string.mon_turbo,
                0, R.string.mon_exhaust, R.string.mon_dpf, R.string.mon_egr_vnt,
            )
        } else {
            listOf(
                R.string.mon_catalyst, R.string.mon_catalyst_heated, R.string.mon_evap,
                R.string.mon_secondary_air, R.string.mon_ac, R.string.mon_o2,
                R.string.mon_o2_heated, R.string.mon_egr_vnt,
            )
        }
        for (i in 0 until 8) {
            if (names[i] == 0) continue
            monitors += mon(names[i], (b[2] and (1 shl i)) != 0, (b[3] and (1 shl i)) != 0)
        }
        return monitors
    }

    /** Mode 01 PID 01: لمبة المحرك + عدد الأكواد + جاهزية المراقبات (بايتات A..D). */
    suspend fun readStatus(): Status? {
        val hex = query("01", "01") ?: return null
        val b = hexBytes(hex, 4) ?: return null
        isDiesel = (b[1] and 0x08) != 0
        return Status(
            mil = (b[0] and 0x80) != 0,
            dtcCount = b[0] and 0x7F,
            monitors = parseMonitors(b, isDiesel),
        )
    }

    /** Mode 01 PID 41: جاهزية المراقبات في دورة القيادة الحالية. يُستدعى بعد readStatus. */
    suspend fun readMonitorsThisCycle(): List<Monitor>? {
        val hex = query("01", "41") ?: return null
        val b = hexBytes(hex, 4) ?: return null
        return parseMonitors(b, isDiesel)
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
     * Mode 09 PID 08: عدّادات الأداء أثناء الاستخدام (بنزين وديزل). كل عنصر 2 بايت بعد بايت العدد.
     * يرجع قائمة (معرّف نص، قيمة) أو null إن تعذّرت القراءة.
     */
    suspend fun readPerformanceCounters(): List<Pair<Int, Int>>? {
        val hex = query("09", "08", 4000) ?: return null
        val head = hexBytes(hex, 1) ?: return null
        val names = listOf(
            R.string.cnt_obdcond, R.string.cnt_igncntr,
            R.string.cnt_cat1_comp, R.string.cnt_cat1_cond,
            R.string.cnt_cat2_comp, R.string.cnt_cat2_cond,
            R.string.cnt_o2s1_comp, R.string.cnt_o2s1_cond,
            R.string.cnt_o2s2_comp, R.string.cnt_o2s2_cond,
            R.string.cnt_egr_comp, R.string.cnt_egr_cond,
            R.string.cnt_air_comp, R.string.cnt_air_cond,
            R.string.cnt_evap_comp, R.string.cnt_evap_cond,
            R.string.cnt_so2s1_comp, R.string.cnt_so2s1_cond,
            R.string.cnt_so2s2_comp, R.string.cnt_so2s2_cond,
        )
        val body = hex.substring(2)
        val count = minOf(head[0], names.size, body.length / 4)
        if (count <= 0) return null
        val out = ArrayList<Pair<Int, Int>>()
        for (i in 0 until count) {
            val b = hexBytes(body.substring(i * 4), 2) ?: break
            out += names[i] to ((b[0] shl 8) or b[1])
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** Mode 02 - إطار التجميد: قيمة الحساس لحظة تسجيل أول عطل (الإطار 00). */
    suspend fun readFreezeFrame(pid: Pid): Float? {
        // طلب الوضع 02 يحتاج رقم الإطار بعد المعرّف، والرد يعيده: 42 <PID> 00 <بيانات>
        val hex = query("02", pid.id + "00", 3000) ?: return null
        return decodeRow(pid, hex)
    }

    /**
     * Mode 02 - خريطة دعم الإطار 00: الحساسات التي تحتفظ الوحدة بقيمها في إطار التجميد.
     * null إن لم تردّ الوحدة على أول خريطة (لا دعم للوضع 02).
     */
    suspend fun readFreezeSupported(): Set<String>? {
        val out = mutableSetOf<String>()
        for (base in PidSupport.RANGES) {
            val idHex = String.format(Locale.US, "%02X", base)
            val hex = query("02", idHex + "00", 3000)
            val b = hex?.let { hexBytes(it, 4) }
            if (b == null) return if (base == 0) null else out
            out += PidSupport.parseMask(base, b)
            if (!PidSupport.hasNextRange(b)) break
        }
        return out
    }

    /**
     * Mode 02 - إطار التجميد كاملاً: الكود الذي سجّله (PID 02) وقيم الحساسات لحظتها.
     *
     * - الوحدة ردّت بكود 0000 ⇒ لا إطار مخزّن: يُرجع إطاراً فارغاً بلا قراءة بقية الحساسات.
     * - لا ردّ على الكود ولا على خريطة الدعم ⇒ الوضع 02 غير مدعوم: إطار فارغ.
     * - تُقرأ فقط الحساسات التي تعلن الوحدة دعمها في الإطار (فلا تضيع مهلة على كل حساس غير مدعوم)؛
     *   وإن لم تُقرأ الخريطة وقرئ الكود جُرّبت كلها.
     * كل قيمة تمرّ بنفس التحقق (مطابقة الوضع والمعرّف ورقم الإطار والحدود) فلا قيمة بلا تحقق.
     */
    suspend fun readFreezeFrameData(): FreezeFrame {
        val dtcHex = query("02", "0200", 3000)
            ?.takeIf { it.length >= 4 }
            ?.substring(0, 4)
            ?.uppercase(Locale.US)
            ?.takeIf { h -> h.all { it in HEX_DIGITS } }
        if (dtcHex == "0000") return FreezeFrame()
        val supported = readFreezeSupported()
        if (dtcHex == null && supported == null) return FreezeFrame()
        val values = LinkedHashMap<Pid, Float>()
        for (p in FreezeFrame.PIDS) {
            if (supported != null && p.id !in supported) continue
            readFreezeFrame(p)?.let { values[p] = it }
        }
        return FreezeFrame(dtc = dtcHex?.let { decodeDtc(it) }, values = values)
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
private const val DEFAULT_MAX_CONSECUTIVE_TIMEOUTS = 4

/**
 * مهلة السكون بين آخر بيانات ورد: بها نُنهي رد أجهزة BLE التي لا ترسل محفّز '>'.
 * 200ms تكفي ليجتمع رد الجهاز كاملاً، وقصيرة كي لا يتأخر كل أمر كثيراً.
 */
private const val IDLE_GAP_MS = 200L

/** الوصلة مفتوحة لكن الجهاز لا يرد: [timeouts] مهلة متتالية بلا أي محفّز '>'. */
class DeviceUnresponsiveException(val timeouts: Int) :
    IOException(localized("الجهاز لا يستجيب ($timeouts مهل متتالية)", "The device is not responding ($timeouts consecutive timeouts)"))

/** تحويل كود العطل من صيغة EPA/ISO 15031-6 (كلاوسون). */
fun decodeDtc(hex4: String): String {
    val v = hex4.toInt(16)
    val letter = "PCBU"[v shr 14]
    val d1 = (v shr 12) and 3
    val rest = (v and 0xFFF).toString(16).uppercase(Locale.US).padStart(3, '0')
    return "$letter$d1$rest"
}
