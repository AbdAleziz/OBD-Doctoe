package com.obddoctor.report

import com.obddoctor.R
import com.obddoctor.obd.BatteryRating
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.ReadinessState
import com.obddoctor.obd.Severity

/**
 * كل حدود رسالة الزبون في مكان واحد.
 *
 * الغرض: أن تبقى الحدود قابلة للمراجعة من ملف واحد، فلا تتفرّق في الشيفرة.
 */
object CustomerSummaryConfig {

    /** أقصى طول كلي للرسالة (بالحروف). */
    const val MAX_LENGTH = 500

    /** أقصى طول لعنوان الكود الذي يُعرض للزبون (بالحروف). */
    const val MAX_TITLE_LENGTH = 40
}

/**
 * جلب نص من الموارد.
 *
 * المنطق النقي لا يعرف أندرويد، فيمرّر له الواجهة دالة جلب النص.
 */
fun interface TextResolver {
    fun text(res: Int, vararg args: Any?): String
}

/**
 * وصف كود عطل فعّال كما يُعرض للزبون.
 *
 * [severity] من قاعدة الأكواد؛ null يعني أن الكود غير معروف، فيُعامل
 * كشدّة متوسطة (أصفر) لا كخفيف ولا كسليم.
 */
data class CustomerCode(
    /** حرف النظام: P أو B أو C أو U. */
    val system: Char,
    /** شدّة الكود (null = غير معروف). */
    val severity: Severity?,
    /** عنوان الكود (قد يكون فارغاً أو بالإنجليزية). */
    val title: String = "",
    /** الكود قيد الانتظار. */
    val pending: Boolean = false,
)

/** حالة السيارة كما تُعرض للزبون. */
enum class CustomerStatus {
    /** لا أعطال مسجّلة وكل شيء سليم. */
    GREEN,

    /** يحتاج انتباهاً: عطل غير عاجل أو فحوص غير مكتملة. */
    YELLOW,

    /** يحتاج إصلاحاً: عطل مهم. */
    RED,

    /** لم يكتمل الفحص: لا نجزم. */
    UNKNOWN,
}

/** كل ما يلزم لتوليد رسالة الزبون (الأجزاء الغائبة تُهمَل ولا يُفترض شيء عنها). */
data class CustomerInput(
    /** هل قُرئت الأكواد؟ (بلا قراءة لا نجزم بأن السيارة سليمة) */
    val codesRead: Boolean = false,
    /** الأكواد الفعّالة في السيارة الآن. */
    val codes: List<CustomerCode> = emptyList(),
    /** الأكواد الباقية بعد الإصلاح (كانت قبله وما زالت). */
    val remaining: List<CustomerCode> = emptyList(),
    /** الأكواد الجديدة التي ظهرت بعد الإصلاح. */
    val added: List<CustomerCode> = emptyList(),
    /** حكم الإصلاح (إن وُجدت لقطتان قبل وبعد). */
    val verdict: RepairVerdict? = null,
    /** حكم تعديل الوقود. */
    val trimVerdict: FuelTrimVerdict? = null,
    /** حكم البطارية. */
    val batteryRating: BatteryRating? = null,
    /** جاهزية المراقبات. */
    val readiness: ReadinessState = ReadinessState.UNKNOWN,
    /** اسم الزبون (اختياري). */
    val customerName: String = "",
    /** اسم الورشة (اختياري). */
    val workshopName: String = "",
    /** هاتف الورشة (اختياري). */
    val workshopPhone: String = "",
)

/**
 * ملخص مبسّط للزبون: لون الحالة ورسالة قصيرة بالعربية.
 *
 * المبدأ: كل منطق هنا دوال خالصة بلا أندرويد ولا Compose، فتُختبر وحدها،
 * والواجهة تعرض نتيجتها فقط.
 *
 * قواعد صارمة في المحتوى: لا أكواد أعطال ولا مصطلحات تقنية إنجليزية ولا
 * وعود ولا أسعار ولا تحميل مسؤولية للزبون. اللون يأتي من الحالة المحسوبة
 * فقط، ولا يُرفع إلى أخضر أبداً.
 */
object CustomerSummary {

    /**
     * حالة السيارة للزبون، بالترتيب (أول تطابق يفوز):
     *  1. [CustomerStatus.UNKNOWN] إن لم تكن هناك أي بيانات صالحة.
     *  2. [CustomerStatus.RED]: كود فعّال شدّته عالية، أو «لم يُصلَح» مع
     *     أكواد باقية، أو بطارية سيئة، أو حكم وقود «مشكلة».
     *  3. [CustomerStatus.YELLOW]: أي كود فعّال آخر (أو كود قيد الانتظار)،
     *     أو كود ظهر بعد الإصلاح، أو وقود «انتبه»، أو بطارية ضعيفة،
     *     أو جاهزية غير مكتملة.
     *  4. [CustomerStatus.GREEN] فقط إن قُرئت الأكواد ولم يبقَ أي كود فعّال،
     *     والحكم «تم الإصلاح» أو «لا أعطال قبل» أو غير متوفر.
     *  5. غير ذلك: [CustomerStatus.UNKNOWN].
     */
    fun evaluate(input: CustomerInput): CustomerStatus {
        // 1) لا بيانات صالحة: لا نجزم
        if (!input.codesRead &&
            input.trimVerdict == null &&
            input.batteryRating == null &&
            input.readiness == ReadinessState.UNKNOWN
        ) {
            return CustomerStatus.UNKNOWN
        }

        // 2) أحمر
        if (input.codes.any { it.severity == Severity.HIGH }) return CustomerStatus.RED
        if (input.verdict == RepairVerdict.NOT_FIXED && input.remaining.isNotEmpty()) {
            return CustomerStatus.RED
        }
        if (input.batteryRating == BatteryRating.BAD) return CustomerStatus.RED
        if (input.trimVerdict == FuelTrimVerdict.PROBLEM) return CustomerStatus.RED

        // 3) أصفر
        if (input.codes.isNotEmpty()) return CustomerStatus.YELLOW
        if (input.added.isNotEmpty()) return CustomerStatus.YELLOW
        if (input.trimVerdict == FuelTrimVerdict.ATTENTION) return CustomerStatus.YELLOW
        if (input.batteryRating == BatteryRating.WEAK) return CustomerStatus.YELLOW
        if (input.readiness == ReadinessState.NOT_READY) return CustomerStatus.YELLOW

        // 4) أخضر: بشرط أن تكون الأكواد مقروءة
        val verdictOk = input.verdict == null ||
            input.verdict == RepairVerdict.FIXED ||
            input.verdict == RepairVerdict.NO_FAULTS_BEFORE
        if (input.codesRead && input.codes.isEmpty() && verdictOk) return CustomerStatus.GREEN

        // 5) لا نجزم
        return CustomerStatus.UNKNOWN
    }

    /**
     * نص الرسالة للزبون.
     *
     * البنية ثابتة: تحية، سطر الحالة، جملتان، ثم الورشة وهاتفها (كل منهما
     * يُحذف إن كان فارغاً، بلا نص بديل).
     */
    fun message(input: CustomerInput, status: CustomerStatus, t: TextResolver): String {
        val lines = ArrayList<String>(6)
        val name = input.customerName.trim()
        if (name.isEmpty()) {
            lines += t.text(R.string.cs_greeting_plain)
        } else {
            lines += t.text(R.string.cs_greeting_named, name)
        }
        lines += statusLine(input, status, t)
        lines += body(input, status, t)
        val workshop = input.workshopName.trim()
        if (workshop.isNotEmpty()) lines += t.text(R.string.cs_workshop, workshop)
        val phone = input.workshopPhone.trim()
        if (phone.isNotEmpty()) lines += t.text(R.string.cs_phone, phone)
        return lines.joinToString("\n")
    }

    /** سطر الحالة: الإيموجي والعنوان، وجملة الجاهزية إن كانت الجاهزية معروفة. */
    private fun statusLine(input: CustomerInput, status: CustomerStatus, t: TextResolver): String {
        val title = when (status) {
            CustomerStatus.GREEN -> t.text(R.string.cs_title_green)
            CustomerStatus.YELLOW -> t.text(R.string.cs_title_yellow)
            CustomerStatus.RED -> t.text(R.string.cs_title_red)
            CustomerStatus.UNKNOWN -> t.text(R.string.cs_title_unknown)
        }
        // جملة الجاهزية لا تظهر إلا إذا كانت الجاهزية «جاهزة» معروفة
        if (input.readiness != ReadinessState.READY) return title
        return title + " — " + t.text(R.string.cs_readiness_ok)
    }

    /** جملتا الجسم: ما المشكلة، وما العمل المطلوب. */
    private fun body(input: CustomerInput, status: CustomerStatus, t: TextResolver): List<String> = when (status) {
        CustomerStatus.GREEN -> listOf(
            if (input.verdict == RepairVerdict.FIXED) {
                t.text(R.string.cs_body_green_fixed)
            } else {
                t.text(R.string.cs_body_green_scan)
            },
            t.text(R.string.cs_body_green_next),
        )
        CustomerStatus.YELLOW -> yellowBody(input, t)
        CustomerStatus.RED -> listOf(
            t.text(R.string.cs_body_red, faultSubject(input, t)),
            t.text(R.string.cs_body_red_next),
        )
        CustomerStatus.UNKNOWN -> listOf(
            t.text(R.string.cs_body_unknown),
            t.text(R.string.cs_body_unknown_next),
        )
    }

    /** جملتا الحالة الصفراء: حسب سبب الانتباه الأهم. */
    private fun yellowBody(input: CustomerInput, t: TextResolver): List<String> = when {
        input.codes.isNotEmpty() || input.remaining.isNotEmpty() || input.added.isNotEmpty() -> listOf(
            t.text(R.string.cs_body_codes, faultSubject(input, t)),
            t.text(R.string.cs_body_codes_next),
        )
        input.readiness == ReadinessState.NOT_READY -> listOf(
            t.text(R.string.cs_body_ready),
            t.text(R.string.cs_body_ready_next),
        )
        else -> listOf(
            t.text(R.string.cs_body_meas, measurementPhrase(input, t)),
            t.text(R.string.cs_body_meas_next),
        )
    }

    /**
     * موضوع العطل في الرسالة: النظام (من الأكواد) أو القياس الذي خرج عن المعتاد.
     *
     * فلا يبقى النص ناقصاً حين يكون سبب الحالة measurement لا كوداً.
     */
    private fun faultSubject(input: CustomerInput, t: TextResolver): String {
        val codes = activeCodes(input)
        if (codes.isNotEmpty()) return systemPhrase(codes, t)
        return measurementPhrase(input, t)
    }

    /** الأكواد المعروضة: الفعّالة، أو الباقية، أو الجديدة. */
    private fun activeCodes(input: CustomerInput): List<CustomerCode> = when {
        input.codes.isNotEmpty() -> input.codes
        input.remaining.isNotEmpty() -> input.remaining
        else -> input.added
    }

    /**
     * عبارة النظام: من أخطر كود فعّال (الأعلى شدّة) فقط، ولا تسرد الأنظمة كلها.
     *
     * ويجوز استعمال عنوان الكود بدل عبارة النظام، لكن فقط إذا كان بالعربية
     * وطوله معقول: عنوان الكود الإنجليزي المستورد لا يظهر للزبون.
     */
    fun systemPhrase(codes: List<CustomerCode>, t: TextResolver): String {
        val worst = codes.minByOrNull { severityRank(it.severity) } ?: return ""
        val title = worst.title.trim()
        if (title.isNotEmpty() &&
            title.length <= CustomerSummaryConfig.MAX_TITLE_LENGTH &&
            isArabic(title)
        ) {
            return title
        }
        return when (worst.system.uppercaseChar()) {
            'P' -> t.text(R.string.cs_sys_p)
            'B' -> t.text(R.string.cs_sys_b)
            'C' -> t.text(R.string.cs_sys_c)
            'U' -> t.text(R.string.cs_sys_u)
            else -> t.text(R.string.cs_sys_p)
        }
    }

    /** عبارة القياس الذي خرج عن المعتاد: البطارية أبعد أثراً من تعديل وقود عابر. */
    private fun measurementPhrase(input: CustomerInput, t: TextResolver): String {
        if (input.batteryRating == BatteryRating.WEAK) return t.text(R.string.cs_meas_battery)
        if (input.trimVerdict == FuelTrimVerdict.ATTENTION) return t.text(R.string.cs_meas_fuel)
        if (input.batteryRating == BatteryRating.BAD) return t.text(R.string.cs_meas_battery)
        if (input.trimVerdict == FuelTrimVerdict.PROBLEM) return t.text(R.string.cs_meas_fuel)
        return t.text(R.string.cs_meas_fuel)
    }

    /** ترتيب الشدّة: الأخطر أولاً (0 = عالية). الكود غير المعروف = متوسطة. */
    private fun severityRank(s: Severity?): Int = when (s) {
        Severity.HIGH -> 0
        Severity.MEDIUM, null -> 1
        Severity.LOW -> 2
    }

    /** هل النص كله بالحروف العربية؟ (بلا حروف لاتينية) */
    fun isArabic(text: String): Boolean {
        var hasLetter = false
        for (c in text) {
            if (!c.isLetter()) continue
            hasLetter = true
            if (c.code !in 0x0600..0x06FF) return false
        }
        return hasLetter
    }
}
