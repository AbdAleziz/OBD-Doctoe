package com.obddoctor.obd

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

enum class Severity(val ar: String) { LOW("منخفضة"), MEDIUM("متوسطة"), HIGH("عالية") }

/**
 * @param translated true للأكواد المكتوبة بالعربية يدوياً، false للأكواد المستوردة (وصفها بالإنجليزية).
 * @param makers الشركات المصنّعة للأكواد الخاصة بالشركة (فارغ للأكواد القياسية).
 */
data class DtcInfo(
    val title: String,
    val severity: Severity,
    val advice: String,
    val translated: Boolean = true,
    val makers: String = "",
)

/**
 * قاعدة الأكواد، على ثلاث طبقات مرتبة حسب الأولوية:
 *  1) أكواد شائعة مكتوبة بالعربية مع نصيحة (curated في الكود، ثم assets/dtc/ar.tsv).
 *  2) أكواد SAE J2012 القياسية: assets/dtc/generic.tsv  (code \t description)
 *  3) أكواد خاصة بالشركات:     assets/dtc/specific.tsv (code \t makers \t description)
 *
 * مصدر الملفين: https://github.com/Wal33D/dtc-database (رخصة MIT).
 */
object DtcDb {
    private val curated: Map<String, DtcInfo> = buildMap {
        put("P0300", DtcInfo("احتراق عشوائي في عدة اسطوانات", Severity.HIGH,
            "خفف السرعة وافحص البواجي والكويلات. الاستمرار قد يتلف الكتلايزر."))
        for (n in 1..8) put("P030$n", DtcInfo("عدم احتراق في الاسطوانة $n", Severity.HIGH,
            "بدّل مكان البوجي والكويل مع اسطوانة ثانية وشوف هل العطل ينتقل."))
        put("P0171", DtcInfo("خليط فقير (بنك 1)", Severity.MEDIUM,
            "افحص تسريب هواء، حساس تدفق الهواء، وضغط الوقود."))
        put("P0172", DtcInfo("خليط غني (بنك 1)", Severity.MEDIUM,
            "افحص الرشاشات وحساس الأوكسجين وفلتر الهواء."))
        put("P0174", DtcInfo("خليط فقير (بنك 2)", Severity.MEDIUM,
            "افحص حساس الأوكسجين في البنك الثاني وتسرب الهواء بعده."))
        put("P0175", DtcInfo("خليط غني (بنك 2)", Severity.MEDIUM,
            "افحص رشاشات البنك الثاني وحساس الأوكسجين."))
        put("P0101", DtcInfo("قراءة حساس تدفق الهواء خارج النطاق", Severity.MEDIUM,
            "نظّف الحساس وافحص فلتر الهواء وأي تسرب بعده."))
        put("P0102", DtcInfo("دائرة حساس تدفق الهواء: جهد منخفض", Severity.MEDIUM,
            "افحص الأسلاك والفيشة وجهد التغذية المرجعي."))
        put("P0113", DtcInfo("حساس حرارة الهواء الداخل: جهد عالي", Severity.LOW,
            "افحص الفيش والسلك. تأثيره على الأداء بسيط."))
        put("P0117", DtcInfo("حساس حرارة التبريد: جهد منخفض", Severity.MEDIUM,
            "افحص الحساس وفيشته. قد يؤثر على مروحة التبريد والخليط."))
        put("P0118", DtcInfo("حساس حرارة التبريد: جهد عالي", Severity.MEDIUM,
            "افحص سلك الحساس ومقبس الوحدة."))
        put("P0128", DtcInfo("حرارة المحرك أقل من المطلوب", Severity.LOW,
            "غالباً الثرموستات عالق مفتوح. بدّله."))
        put("P0125", DtcInfo("حرارة المحرك لم تصل لحرارة التشغيل", Severity.LOW,
            "تحتاج دورات تسخين كافية. إذا استمر افحص حساس الحرارة."))
        put("P0131", DtcInfo("حساس الأوكسجين أمامي: جهد منخفض", Severity.MEDIUM,
            "افحص الحساس وسلك التسخين."))
        put("P0133", DtcInfo("حساس الأوكسجين أمامي: استجابة بطيئة", Severity.MEDIUM,
            "غالباً الحساس متعب. افحصه وافحص تسريب العادم قبله."))
        put("P0135", DtcInfo("حساس الأوكسجين أمامي: دائرة التسخين", Severity.MEDIUM,
            "افحص حساس الأوكسجين وسلك التسخين."))
        put("P0140", DtcInfo("حساس الأوكسجين خلفي (بنك 1): لا يوجد نشاط", Severity.MEDIUM,
            "افحص الحساس الخلفي وسلكه وفيشته، وتأكد من عدم وجود تسريب عادم قبله."))
        put("P0141", DtcInfo("حساس الأوكسجين خلفي (بنك 1): دائرة التسخين", Severity.MEDIUM,
            "افحص حساس الأوكسجين الخلفي وسلك التسخين والفيوز."))
        put("P0335", DtcInfo("حساس عمود الكرنك: عطل بالدائرة", Severity.HIGH,
            "قد ينطفئ المحرك أو لا يشتغل. افحص الحساس والسلك."))
        put("P0340", DtcInfo("حساس عمود الكامات: عطل بالدائرة", Severity.HIGH,
            "افحص الحساس والسلك وتوقيت الكامات."))
        put("P0420", DtcInfo("كفاءة الكتلايزر منخفضة (بنك 1)", Severity.MEDIUM,
            "افحص حساس الأوكسجين الخلفي أولاً ثم الكتلايزر. تقدر تسوق وتعالجه قريباً."))
        put("P0430", DtcInfo("كفاءة الكتلايزر منخفضة (بنك 2)", Severity.MEDIUM,
            "افحص حساس الأوكسجين في البنك الثاني ثم الكتلايزر."))
        put("P0441", DtcInfo("نظام تبخير الوقود: تدفق التطهير (Purge) غير صحيح", Severity.MEDIUM,
            "افحص صمام التحكم بالتدفق وخراطيم التبخير."))
        put("P0442", DtcInfo("تسريب صغير في نظام التبخير", Severity.LOW,
            "تأكد من إحكام غطاء خزان الوقود."))
        put("P0455", DtcInfo("تسريب كبير في نظام التبخير", Severity.LOW,
            "افحص غطاء الخزان وخراطيم التبخير."))
        put("P0456", DtcInfo("تسريب صغير جداً في نظام التبخير", Severity.LOW,
            "عيب بسيط، تأكد من غطاء الخزان والحلقات."))
        put("P0500", DtcInfo("عطل حساس سرعة السيارة", Severity.MEDIUM,
            "افحص الحساس والسلك. قد يتعطل العداد وناقل الحركة."))
        put("P0505", DtcInfo("نظام التحكم بدورات السكون: عطل", Severity.MEDIUM,
            "نظّف جسم الخانق وصمام الهواء الإضافي وافحص تسرب الهواء."))
        put("P0506", DtcInfo("دورات السكون أقل من المطلوب", Severity.LOW,
            "نظّف جسم الخانق وافحص تسرب الهواء بعد حساس التدفق."))
        put("P0562", DtcInfo("جهد النظام منخفض", Severity.MEDIUM,
            "افحص البطارية والدينمو (الشاحن)."))
        put("P0563", DtcInfo("جهد النظام مرتفع", Severity.MEDIUM,
            "افحص الدينمو ومنظم الجهد."))
        put("P0700", DtcInfo("عطل في نظام ناقل الحركة", Severity.HIGH,
            "اقرأ أكواد الجير بجهاز يدعم ناقل الحركة وافحص زيت الجير."))
        put("P0703", DtcInfo("دائرة مفتاح الفرامل", Severity.LOW,
            "افحص مفتاح ضوء الفرامل وضبطه وفيشته."))
        put("P0715", DtcInfo("حساس سرعة دخل ناقل الحركة: عطل بالدائرة", Severity.MEDIUM,
            "افحص حساس سرعة الدخل وسلكه وزيت الجير."))
        put("P0740", DtcInfo("دائرة قابض محوّل العزم (TCC)", Severity.HIGH,
            "افحص زيت ناقل الحركة وقابض الدفع."))
        put("P0401", DtcInfo("تدفق غاز العادم المعاد (EGR) غير كافٍ", Severity.MEDIUM,
            "نظّف صمام EGR ومجاري الكربون وافحص الخراطيم."))
        put("P0411", DtcInfo("تدفق الهواء الثانوي غير صحيح", Severity.MEDIUM,
            "افحص صمام التحكم بتدفق الهواء وأنبوب الشفط."))
        put("P0016", DtcInfo("موضع عمود الكرنك لا يطابق عمود الكامات (بنك 1)", Severity.MEDIUM,
            "افحص توقيت التروس وسلسلة التوقيت."))
        put("P0030", DtcInfo("دائرة تسخين حساس الأوكسجين الأمامي (بنك 1)", Severity.MEDIUM,
            "افحص الحساس وسلك التسخين والفيوز."))
        put("P0093", DtcInfo("تسرب كبير في نظام الوقود", Severity.HIGH,
            "خطر حريق: افحص خطوط الوقود والوصلات والرشاشات بحثاً عن تسرب، ولا تشغّل المحرك إذا شممت رائحة بنزين."))
        put("P0106", DtcInfo("حساس ضغط مانيفولد الهواء خارج النطاق", Severity.MEDIUM,
            "افحص الحساس وخط الشفط وتسرب الهواء."))
        put("P0108", DtcInfo("حساس ضغط مانيفولد الهواء: جهد عالي", Severity.MEDIUM,
            "افحص سلك الحساس وجهد التغذية."))
        put("P0524", DtcInfo("ضغط الزيت منخفض", Severity.HIGH,
            "أوقف السيارة فوراً وافحص مستوى الزيت ومضخة الزيت."))
        put("P2463", DtcInfo("فلتر جسيمات الديزل: انسداد بتراكم السناج (بنك 1)", Severity.LOW,
            "جرّب تجديداً بقيادة طريق سريع مستمرة، وإلا نظّف الفلتر وتأكد من جودة الوقود."))
        put("P0087", DtcInfo("ضغط الوقود منخفض جداً", Severity.MEDIUM,
            "افحص مضخة الوقود ومرشحها."))
        put("P0088", DtcInfo("ضغط الوقود مرتفع جداً", Severity.MEDIUM,
            "افحص مضخة الوقود ومرشحها."))
    }

    /**
     * كل ما يُحمَّل من الملفات في كائن واحد غير قابل للتعديل يُنشر بإسناد واحد: القارئ (الخيط الرئيسي)
     * يرى إما الحالة الأولية (الأكواد العربية اليدوية فقط) أو القاعدة الكاملة، ولا يرى حالة نصف محمّلة.
     */
    private class Snapshot(
        val arExtra: Map<String, DtcInfo>,
        val imported: Map<String, List<DtcInfo>>,
        val sorted: List<String>,
    )

    @Volatile private var snap = Snapshot(emptyMap(), emptyMap(), curated.keys.sorted())

    private val _loaded = MutableStateFlow(false)

    /** true بعد انتهاء التحميل من الملفات (ولو جزئياً)؛ تراقبه الشاشات لتُحدّث العدّاد والبحث. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /**
     * يحمّل الملفات من assets مرة واحدة. يُستدعى من خيط خلفي (القراءة نحو 800KB)؛ آمن للاستدعاء من أي خيط.
     * عند الفشل تبقى الأكواد العربية المكتوبة يدوياً تعمل.
     */
    fun init(context: Context) = load { path -> context.assets.open(path) }

    /** نفس [init] لكن مصدر الملفات مفتوح (للاختبارات على JVM بدون أندرويد). */
    @Synchronized
    fun load(open: (String) -> InputStream) {
        if (_loaded.value) return
        var importedMap: Map<String, List<DtcInfo>> = emptyMap()
        var arMap: Map<String, DtcInfo> = emptyMap()
        runCatching {
            val map = HashMap<String, MutableList<DtcInfo>>(16384)
            readTsv(open, "dtc/generic.tsv") { cols ->
                if (cols.size >= 2) add(map, cols[0], "", cols[1])
            }
            readTsv(open, "dtc/specific.tsv") { cols ->
                if (cols.size >= 3) add(map, cols[0], cols[1], cols[2])
            }
            importedMap = map
        }
        runCatching {
            val ar = HashMap<String, DtcInfo>(512)
            readTsv(open, "dtc/ar.tsv") { c ->
                if (c.size >= 4) {
                    val sev = when (c[1]) { "H" -> Severity.HIGH; "L" -> Severity.LOW; else -> Severity.MEDIUM }
                    ar[c[0]] = DtcInfo(c[2], sev, c[3])
                }
            }
            arMap = ar
        }
        val all = (importedMap.keys + curated.keys + arMap.keys).toSortedSet().toList()
        snap = Snapshot(arMap, importedMap, all)
        _loaded.value = true
    }

    /** للاختبارات فقط: يعيد الكائن إلى حالته قبل التحميل (الأكواد العربية اليدوية فقط). */
    @Synchronized
    internal fun resetForTesting() {
        snap = Snapshot(emptyMap(), emptyMap(), curated.keys.sorted())
        _loaded.value = false
    }

    private fun readTsv(open: (String) -> InputStream, path: String, onRow: (List<String>) -> Unit) {
        open(path).use { s ->
            BufferedReader(InputStreamReader(s, Charsets.UTF_8)).forEachLine { line ->
                if (line.isNotBlank()) onRow(line.split('\t'))
            }
        }
    }

    private fun add(map: MutableMap<String, MutableList<DtcInfo>>, code: String, makers: String, title: String) {
        map.getOrPut(code) { ArrayList(1) }.add(
            DtcInfo(title, guessSeverity(title), adviceFor(code), translated = false, makers = makers),
        )
    }

    /** تقدير تقريبي للخطورة من نص الوصف الإنجليزي. الأكواد العربية اليدوية لها تقييمها الخاص. */
    private fun guessSeverity(t: String): Severity {
        val s = t.lowercase()
        return when {
            HIGH_WORDS.any { it in s } -> Severity.HIGH
            LOW_WORDS.any { it in s } -> Severity.LOW
            else -> Severity.MEDIUM
        }
    }

    private val HIGH_WORDS = listOf(
        "misfire", "oil pressure", "overtemp", "overheat", "airbag", "air bag", "deployment", "squib",
        "restraint", "brake", "steering", "fuel leak", "fire", "stalling",
    )
    private val LOW_WORDS = listOf(
        "evap", "purge", "fuel cap", "gas cap", "lamp", "bulb", "radio", "antenna", "cigar", "seat heater",
        "mirror", "sunroof", "wiper", "clock", "horn",
    )

    private fun adviceFor(code: String): String = when (code.firstOrNull()) {
        'P' -> "افحص الأسلاك والفيش والجزء المذكور أولاً. إذا استمر الكود بعد المسح راجع دليل الصيانة لسيارتك."
        'B' -> "عطل في أنظمة الهيكل (الوسائد، المقاعد، الإضاءة...). افحص الدائرة والفيش، وراجع فني إذا كان الكود يخص الوسائد الهوائية."
        'C' -> "عطل في أنظمة الشاسيه (الفرامل، ABS، التوجيه). افحص الحساسات والأسلاك، ولا تهمل الكود لأنه يمس السلامة."
        'U' -> "عطل اتصال بين وحدات التحكم. افحص البطارية والأرضي والفيوزات وأسلاك الشبكة (CAN)."
        else -> "راجع دليل الصيانة لسيارتك."
    }

    /**
     * الوصف الأساسي للكود.
     *
     * بالعربية: الوصف العربي اليدوي إن وُجد، وإلا أول وصف مستورد.
     * بالإنجليزية: الوصف المستورد (وهو بالإنجليزية) إن وُجد، وإلا العربي اليدوي.
     */
    fun find(code: String): DtcInfo? {
        val s = snap
        val imported = s.imported[code]?.firstOrNull()
        if (englishMode) {
            if (imported != null) {
                return DtcInfo(
                    imported.title, imported.severity, adviceForEn(code),
                    translated = false, makers = imported.makers,
                )
            }
            return curated[code] ?: s.arExtra[code]
        }
        return curated[code] ?: s.arExtra[code] ?: imported
    }

    /**
     * هل تُعرض الأكواد بالإنجليزية؟ يفعّلها التطبيق عند اختيار المستخدم اللغة الإنجليزية.
     * الافتراضي عربي، فتظل قاعدة البيانات والسلوك متوقّعين في الاختبارات.
     */
    @Volatile var englishMode: Boolean = false

    /** إرشاد عام بالإنجليزية لكل نظام أكواد. */
    private fun adviceForEn(code: String): String = when (code.firstOrNull()) {
        'P' -> "Check the wiring, the connectors and the component named first. If the code " +
            "returns after clearing, check your vehicle service manual."
        'B' -> "Body system fault (airbags, seats, lighting). Check the wiring and connectors, " +
            "and see a technician if the code concerns the airbags."
        'C' -> "Chassis system fault (brakes, ABS, steering). Check sensors and wiring; " +
            "never ignore this code because it affects safety."
        'U' -> "Communication fault between control units. Check the battery, ground, fuses " +
            "and the CAN wiring."
        else -> "Consult your vehicle service manual."
    }

    /**
     * كل الأوصاف المتاحة للكود: الوصف العربي أولاً ثم الأكواد الخاصة بالشركات
     * (قد يختلف معناها بين الشركة والأخرى، فتُعرض كلها).
     */
    fun findAll(code: String): List<DtcInfo> {
        val s = snap
        val base = curated[code] ?: s.arExtra[code]
        val imported = s.imported[code].orEmpty()
        return if (base != null) listOf(base) + imported else imported
    }

    /** عدد الأكواد الفريدة. */
    val size: Int get() = snap.sorted.size

    /** عدد الأكواد حسب النظام: P محرك/ناقل، B هيكل، C شاسيه، U شبكة. */
    fun countBySystem(system: Char): Int = snap.sorted.count { it[0] == system }

    /**
     * كل الأكواد مرتبة، مع بحث اختياري بالكود أو الوصف (عربي أو إنجليزي) أو الشركة،
     * وفلتر اختياري بالنظام (P/B/C/U) وبالشركة المصنّعة.
     *
     * البحث العربي يمرّ على [normalizeAr] فلا يتأثر شكل الحروف ولا التشكيل.
     */
    fun search(q: String, system: Char? = null, maker: String? = null): List<Pair<String, DtcInfo>> {
        val t = normalizeAr(q.trim()).uppercase()
        val m = maker?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val out = ArrayList<Pair<String, DtcInfo>>()
        for (code in snap.sorted) {
            if (system != null && code[0] != system) continue
            val infos = findAll(code)
            val primary = infos.firstOrNull() ?: continue
            // فلتر الشركة: الكود يجب أن يكون من أكواد تلك الشركة تحديداً
            val makerInfos = if (m == null) null else infos.filter { it.makers.uppercase().contains(m) }
            if (m != null && makerInfos.isNullOrEmpty()) continue
            val hit = t.isEmpty() || code.contains(t) ||
                infos.any { normalizeAr(it.title).uppercase().contains(t) || it.makers.uppercase().contains(t) }
            if (!hit) continue
            out.add(code to (makerInfos?.firstOrNull() ?: primary))
        }
        return out
    }

    /** أسماء الشركات المتوفرة في الأكواد الخاصة، مع عدد أكوادها (الأكثر أولاً). */
    fun makerCounts(): List<Pair<String, Int>> {
        val map = HashMap<String, Int>()
        for (list in snap.imported.values) {
            for (info in list) {
                for (raw in info.makers.split(',')) {
                    val k = raw.trim()
                    if (k.isEmpty()) continue
                    map[k] = (map[k] ?: 0) + 1
                }
            }
        }
        val sorted = map.entries.sortedWith(
            Comparator { a, b ->
                val byCount = b.value.compareTo(a.value)
                if (byCount != 0) byCount else a.key.compareTo(b.key)
            },
        )
        return sorted.map { it.key to it.value }
    }

    /** عدد الأكواد التي لها شرح عربي كامل (يدوي أو من ملف ar.tsv). */
    val arabicCount: Int
        get() {
            val s = snap
            val extra = s.arExtra.keys
            val common = curated.keys.filter { it !in extra }
            return (extra + common).size
        }
}
