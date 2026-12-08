package com.obddoctor.obd

import com.obddoctor.R
import com.obddoctor.data.JobStatus

/**
 * كل عتبات جاهزية المراقبات في مكان واحد.
 *
 * الغرض: أن تبقى القاعدة قابلة للمراجعة من ملف واحد، فلا تتفرّق في الشيفرة.
 */
object ReadinessConfig {

    /**
     * أقصى عدد مراقبات غير مكتملة يُسمح به قبل أن تُعدّ السيارة غير جاهزة.
     *
     * القيمة صفر (صارمة). قواعد الفحص تختلف بين الدول والسنوات ونوع
     * المحرك، وبعضها يتسامح مع مراقب غير مكتمل.
     *
     * لا تُضف هنا منطق دولة ولا واجهة لتغيير هذه القيمة، ولا تُدّعِ معرفة
     * قانون أي بلد: هذا التطبيق يعرض حالة السيارة كما قرأها، والقرار يبقى
     * للجهة المختصة.
     */
    const val MAX_INCOMPLETE = 0
}

/** حالة جاهزية مراقبات السيارة. */
enum class ReadinessState {
    /** كل المراقبات المدعومة مكتملة. */
    READY,

    /** مراقب واحد على الأقل غير مكتمل، أو لمبة المحرك مضاءة، أو فيها أكواد. */
    NOT_READY,

    /** لم تُقرأ الجاهزية: لا نجزم. */
    UNKNOWN,
}

/** نتيجة فحص الجاهزية: الحالة وقوائم المراقبات (معرّفات نصوص من الموارد). */
data class ReadinessResult(
    val state: ReadinessState,
    /** المراقبات المكتملة (حالة 2). */
    val ready: List<Int>,
    /** المراقبات غير المكتملة (حالة 1). */
    val notReady: List<Int>,
    /** المراقبات غير المدعومة (حالة 0). */
    val unsupported: List<Int>,
)

/**
 * جاهزية المراقبات: الحكم على حالة السيارة وشرح سبب عدم الاكتمال.
 *
 * المبدأ: كل منطق هنا دوال خالصة بلا أندرويد ولا Compose، فتُختبر وحدها.
 *
 * قاعدة الأم: غياب القراءة = «غير معروف» ولا يُعرض أبداً كـ«جاهز».
 */
object Readiness {

    /**
     * حالة الجاهزية من قراءة الفحص.
     *
     * [known] = هل نجحت قراءة الفحص (diag.done && !diag.error).
     * [readiness] = قائمة (معرّف نص المراقب، حالته): 0 غير مدعوم، 1 غير
     * جاهز، 2 جاهز.
     *
     * - [ReadinessState.UNKNOWN] إذا لم تنجح القراءة، أو القائمة فارغة، أو
     *   لا يوجد أي مراقب مدعوم. «غير معروف» ليس «جاهز» أبداً.
     * - [ReadinessState.NOT_READY] إذا زاد عدد المراقبات غير المكتملة عن
     *   [ReadinessConfig.MAX_INCOMPLETE]، أو كانت لمبة المحرك مضاءة، أو
     *   فيها أكواد.
     * - [ReadinessState.READY] فقط إذا لم شيء مما سبق.
     */
    fun evaluate(
        known: Boolean,
        readiness: List<Pair<Int, Int>>,
        mil: Boolean,
        dtcCount: Int,
    ): ReadinessResult {
        val ready = readiness.filter { it.second == 2 }.map { it.first }
        val notReady = readiness.filter { it.second == 1 }.map { it.first }
        val unsupported = readiness.filter { it.second == 0 }.map { it.first }
        val supported = readiness.count { it.second != 0 }
        val state = when {
            !known -> ReadinessState.UNKNOWN
            readiness.isEmpty() -> ReadinessState.UNKNOWN
            supported == 0 -> ReadinessState.UNKNOWN
            notReady.size > ReadinessConfig.MAX_INCOMPLETE -> ReadinessState.NOT_READY
            mil || dtcCount > 0 -> ReadinessState.NOT_READY
            else -> ReadinessState.READY
        }
        return ReadinessResult(state, ready, notReady, unsupported)
    }

    /**
     * هل نُحذّر الفني قبل إنهاء أمر العمل؟
     *
     * التحذير يمنع التسليم لا يمنع إنهاء الأمر: فالورشة قد تسلّم سيارة لا
     * تحتاج فحصاً. لا يُحفظ التجاوز في أي مكان.
     */
    fun shouldWarnBeforeRepaired(
        next: JobStatus,
        state: ReadinessState,
        sameVehicle: Boolean,
    ): Boolean = next == JobStatus.REPAIRED &&
        state == ReadinessState.NOT_READY &&
        sameVehicle

    /**
     * شرح قصير للمراقب: ما هو ولماذا لم يكتمل (مورد نص، أو null إن لم نعرفه).
     */
    fun readinessHint(nameRes: Int): Int? = when (nameRes) {
        R.string.mon_catalyst -> R.string.rdy_why_catalyst
        R.string.mon_catalyst_heated -> R.string.rdy_why_catalyst_heated
        R.string.mon_evap -> R.string.rdy_why_evap
        R.string.mon_secondary_air -> R.string.rdy_why_secondary_air
        R.string.mon_ac -> R.string.rdy_why_ac
        R.string.mon_o2 -> R.string.rdy_why_o2
        R.string.mon_o2_heated -> R.string.rdy_why_o2_heated
        R.string.mon_egr_vnt -> R.string.rdy_why_egr_vnt
        R.string.mon_nmhc -> R.string.rdy_why_nmhc
        R.string.mon_nox_scr -> R.string.rdy_why_nox_scr
        R.string.mon_turbo -> R.string.rdy_why_turbo
        R.string.mon_exhaust -> R.string.rdy_why_exhaust
        R.string.mon_dpf -> R.string.rdy_why_dpf
        R.string.mon_oxid -> R.string.rdy_why_oxid
        R.string.mon_fuel_system -> R.string.rdy_why_fuel_system
        R.string.mon_combined -> R.string.rdy_why_combined
        else -> null
    }
}
