package com.obddoctor.obd

import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * محاكي جهاز ELM327 للاختبارات: يعطي [Elm327] نفس الدفقين (قراءة/كتابة) اللذين يعطيهما المقبس الحقيقي،
 * ويرد على الأوامر بنص بصيغة الجهاز الحقيقي (أسطر تنتهي بـ CR ثم محفّز '>').
 *
 * يغطي ما يهم دقة القراءة: echo، سطر SEARCHING...، الأحرف الصغيرة والمسافات، الردود متعددة الإطارات،
 * وحدة لا تدمج الردود الدفعية، جهاز مقلّد يرفض عدّاد الردود، وصمت تام (جهاز عالق بلا استثناء).
 *
 * الردود الافتراضية تُبنى من [pidData] و[dtcs] و[vin]؛ أي أمر موجود في [overrides] يتفوق عليها حرفياً.
 */
class FakeElm(
    /** رقم البروتوكول الذي «اكتشفه» الجهاز (1..9, A..C). 6 = CAN 11 بت / 500k. */
    var protocol: Char = '6',
) {
    /** كل أمر وصل للجهاز بالترتيب (بدون CR). */
    val log = CopyOnWriteArrayList<String>()

    /** ردّ حرفي لأمر معيّن؛ الأسطر تُفصل بـ \r. يتفوق على المنطق الافتراضي. */
    val overrides = ConcurrentHashMap<String, String>()

    /** بيانات الحساسات (الوضع 01): معرّف ← بايتات القيمة بالسداسي، مثل "0C" ← "1AF8". */
    val pidData = ConcurrentHashMap<String, String>()

    /** معرّفات مدعومة إضافية (تظهر في خرائط الدعم) دون بيانات. */
    val alsoSupported = CopyOnWriteArrayList<Int>()

    /** أكواد الأعطال لكل وضع ("03" "07" "0A") كمقاطع من 4 خانات سداسية؛ غياب الوضع = NO DATA. */
    val dtcs = ConcurrentHashMap<String, List<String>>()

    /** رقم الهيكل (17 حرفاً) للوضع 09 PID 02؛ null = NO DATA. */
    @Volatile var vin: String? = null

    @Volatile var echo = false

    /** تأخير الرد بالمللي ثانية (يُرسل من خيط آخر): يجعل تداخل الأوامر على الوصلة ممكناً للاختبار. */
    @Volatile var latencyMs = 0L

    /** لا يرد إطلاقاً (جهاز عالق): الأمر يصل لكن لا يخرج أي بايت. */
    @Volatile var silent = false

    /** الرد بلا محفّز '>' (رد مبتور). */
    @Volatile var noPrompt = false

    /** الوحدة تدمج ردود الطلب الدفعي (010C0D05) في رسالة واحدة. false = ترد على أول حساس فقط. */
    @Volatile var mergeBatch = true

    /** جهاز مقلّد لا يفهم عدّاد الردود (010C1) فيرد بـ "?". */
    @Volatile var rejectCountSuffix = false

    /** إن لم يكن null: الأمر 0100 ينجح فقط إذا كان آخر ATSP يساوي هذه القيمة (لاختبار الرجوع للبحث التلقائي). */
    @Volatile var connectsOnlyOnSp: String? = null

    /** يطبع SEARCHING... قبل رد أول 0100 كما يفعل الجهاز أثناء البحث التلقائي. */
    @Volatile var printSearching = false

    /**
     * أقصى عدد أوامر كان ردّها قيد الانتظار في آن واحد (لم يُقرأ محفّزه '>' بعد). المحرك السليم يسلسل
     * الأوامر بقفل فيبقى 1 دائماً؛ أكثر من ذلك يعني أن أمرين اختلطا على نفس الوصلة.
     */
    @Volatile var maxInFlight = 0; private set
    private var inFlight = 0

    @Volatile private var selectedSp = "0"
    @Volatile private var searched = false

    // ---------------------------------------------------------- الدفقان

    private val inBuf = java.util.ArrayDeque<Byte>()
    private val cmdBuf = StringBuilder()

    val input: InputStream = object : InputStream() {
        override fun available(): Int = synchronized(inBuf) { inBuf.size }
        private fun took(v: Byte) { if (v == '>'.code.toByte()) inFlight-- }
        override fun read(): Int = synchronized(inBuf) {
            if (inBuf.isEmpty()) return -1
            val v = inBuf.poll()
            took(v)
            v.toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(inBuf) {
            if (inBuf.isEmpty()) return -1
            var n = 0
            while (n < len && inBuf.isNotEmpty()) {
                val v = inBuf.poll()
                took(v)
                b[off + n++] = v
            }
            n
        }
    }

    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            val ch = (b and 0xFF).toChar()
            if (ch == '\r') {
                val cmd = cmdBuf.toString()
                cmdBuf.setLength(0)
                onCommand(cmd)
            } else {
                cmdBuf.append(ch)
            }
        }
    }

    private fun emit(text: String, prompt: Boolean = true) {
        val bytes = (text + (if (prompt) "\r\r>" else "")).toByteArray(Charsets.ISO_8859_1)
        synchronized(inBuf) { bytes.forEach { inBuf.add(it) } }
    }

    // ---------------------------------------------------------- المنطق

    private fun onCommand(cmd: String) {
        log += cmd
        if (silent) return
        val body = overrides[cmd] ?: respond(cmd)
        val shown = if (echo) "$cmd\r$body" else body
        if (!noPrompt) synchronized(inBuf) { inFlight++; if (inFlight > maxInFlight) maxInFlight = inFlight }
        val delay = latencyMs
        if (delay > 0) {
            Thread {
                Thread.sleep(delay)
                emit(shown, prompt = !noPrompt)
            }.apply { isDaemon = true }.start()
        } else {
            emit(shown, prompt = !noPrompt)
        }
    }

    private val isCan get() = protocol in '6'..'9'

    private fun respond(cmd: String): String {
        val u = cmd.uppercase()
        if (u.startsWith("AT")) return at(u)
        return when {
            u.startsWith("01") -> mode01(u)
            u == "03" -> dtcResponse("03", "43")
            u == "07" -> dtcResponse("07", "47")
            u == "0A" -> dtcResponse("0A", "4A")
            u == "04" -> "44"
            u == "0902" -> vinResponse()
            else -> "NO DATA"
        }
    }

    private fun at(u: String): String = when {
        u == "ATZ" -> "\r\rELM327 v1.5"
        u == "ATRV" -> "12.6V"
        u == "ATDPN" -> if (selectedSp == "0") "A$protocol" else selectedSp
        u.startsWith("ATSP") -> { selectedSp = u.removePrefix("ATSP"); "OK" }
        else -> "OK"   // ATE0 ATL0 ATS0 ATH0 ATSH.. ATCRA.. ATAR
    }

    private fun supportedInts(): List<Int> =
        (pidData.keys.mapNotNull { it.toIntOrNull(16) } + alsoSupported).distinct().sorted()

    /** خريطة دعم لنطاق يبدأ عند [base]: بت لكل حساس، وآخر بت = «النطاق التالي مدعوم». */
    private fun maskFor(base: Int): String {
        val sup = supportedInts()
        var mask = 0L
        for (p in sup) if (p in (base + 1) until (base + 0x20)) mask = mask or (1L shl (32 - (p - base)))
        if (sup.any { it > base + 0x20 }) mask = mask or 1L
        return String.format("%08X", mask)
    }

    private fun mode01(u: String): String {
        var ids = u.substring(2)
        if (ids.length % 2 == 1) {
            if (rejectCountSuffix) return "?"
            ids = ids.dropLast(1)            // رقم عدّاد الردود: لا يغيّر شيئاً هنا
        }
        val answers = ArrayList<String>()
        for (id in ids.chunked(2)) {
            val data = dataFor(id) ?: continue
            answers += id + data
            if (!mergeBatch) break
        }
        if (answers.isEmpty()) return if (ids == "00") "UNABLE TO CONNECT" else "NO DATA"
        val first0100 = ids == "00" && printSearching && !searched
        if (ids == "00") searched = true
        return (if (first0100) "SEARCHING...\r" else "") + "41" + answers.joinToString("")
    }

    private fun dataFor(id: String): String? {
        val n = id.toIntOrNull(16) ?: return null
        if (id == "00" && connectsOnlyOnSp != null && selectedSp != connectsOnlyOnSp) return null
        if (n % 0x20 == 0) {
            if (supportedInts().isEmpty() || n > (supportedInts().maxOrNull() ?: 0)) return null
            return maskFor(n)
        }
        return pidData[id]
    }

    private fun dtcResponse(mode: String, tag: String): String {
        val list = dtcs[mode] ?: return "NO DATA"
        if (isCan) return tag + String.format("%02X", list.size) + list.joinToString("")
        // غير CAN: بلا بايت عدد، 3 أكواد لكل سطر ومملوء بـ 0000
        if (list.isEmpty()) return "$tag 00 00 00 00 00 00"
        return list.chunked(3).joinToString("\r") { line ->
            tag + (line + List(3 - line.size) { "0000" }).joinToString("")
        }
    }

    private fun vinResponse(): String {
        val v = vin ?: return "NO DATA"
        val hex = v.map { String.format("%02X", it.code) }
        if (isCan) {
            // رسالة ISO-TP مدمجة: 49 02 01 + 17 حرفاً = 20 بايت، تُقسم 6 ثم 7 ثم 7 (بعد حذف PCI)
            val all = listOf("49", "02", "01") + hex
            val frames = listOf(all.subList(0, 6)) + all.drop(6).chunked(7)
            return String.format("%03X", all.size) + "\r" +
                frames.mapIndexed { i, f -> "$i: " + f.joinToString(" ") }.joinToString("\r")
        }
        // غير CAN: 3 بايتات صفر ثم الحروف، 4 بايت لكل سطر مع رقم تسلسلي
        val all = listOf("00", "00", "00") + hex
        return all.chunked(4).mapIndexed { i, f ->
            "49 02 " + String.format("%02X", i + 1) + " " + f.joinToString(" ")
        }.joinToString("\r")
    }
}
