package com.obddoctor.obd

/**
 * كل أرقام وحدود تحليل تعديل الوقود في مكان واحد.
 *
 * الغرض: أن يبقى الحكم قابلاً للمراجعة والتعديل من ملف واحد، فلا تتفرّق
 * العتبات في الشيفرة. القيم الافتراضية مبنية على الممارسة الشائعة في فحص
 * تعديل الوقود (لاحم بعد التسخين + 2500 دورة ثابتة) وهي قابلة للتعديل.
 *
 * ملاحظة: هذه الحدود تقديرية ولا تُغني عن فحص السيارة بالحساس:
 * الحكم النهائي في [FuelTrimAnalysis] ويوصف دائماً بأنه «محتمل» لا يقين.
 */
object FuelTrimConfig {

    /** أقصى خطأ مقبول في قراءة التعديل (نسبة مئوية) — خارجها نرفض القراءة. */
    const val MAX_TRIM_ABS = 100f

    /** أدنى حرارة ماء تُعدّ «حرارة تشغيل» (°C). */
    const val MIN_COOLANT_C = 80f

    /** الدورات المستهدفة في خطوة اللاحم (تباطؤ بعد التسخين). */
    const val IDLE_RPM = 800f

    /** تسامح الدورات في خطوة اللاحم (يُضاف ويُطرح من الهدف). */
    const val IDLE_RPM_TOLERANCE = 250f

    /** أقل دورات تُقبل في خطوة اللاحم. */
    const val IDLE_RPM_MIN = IDLE_RPM - IDLE_RPM_TOLERANCE

    /** أعلى دورات تُقبل في خطوة اللاحم. */
    const val IDLE_RPM_MAX = IDLE_RPM + IDLE_RPM_TOLERANCE

    /** الدورات المستهدفة في خطوة السرعة الثابتة. */
    const val CRUISE_RPM = 2500f

    /** تسامح الدورات في خطوة السرعة الثابتة. */
    const val CRUISE_RPM_TOLERANCE = 300f

    /** أقل دورات تُقبل في خطوة السرعة الثابتة. */
    const val CRUISE_RPM_MIN = CRUISE_RPM - CRUISE_RPM_TOLERANCE

    /** أعلى دورات تُقبل في خطوة السرعة الثابتة. */
    const val CRUISE_RPM_MAX = CRUISE_RPM + CRUISE_RPM_TOLERANCE

    /** أقل عدد عينات صالحة (فيها قيم تعديل فعلاً) في الخطوة: بأقل منه لا حكم (عيّنات قليلة = قياس غير موثوق). */
    const val MIN_SAMPLES = 10

    /** أقل مدة تسجيل للخطوة (مللي ثانية): بعده تُقبل العينات لو كثرت. */
    const val STEP_MIN_MS = 30_000L

    /** أقصى مدة تسجيل للخطوة (مللي ثانية): بعدها ننتقل للخطوة التالية. */
    const val STEP_MAX_MS = 60_000L

    /** فاصل بين عينتين (مللي ثانية). */
    const val SAMPLE_INTERVAL_MS = 400L

    /** حدّ التعديل الطبيعي (%): المجموع الأقل منه (بالقيمة المطلقة) طبيعي، وعنده أو فوقه «انتبه». */
    const val TRIM_NORMAL_MAX = 10f

    /** أقصى تعديل (%) يُعدّ «انتبه» (شاملاً هذا الحد)؛ وما زاد عليه فهو مشكلة. */
    const val TRIM_ATTENTION_MAX = 20f

    /** فرق التعديل بين الخطوتين الذي يُعدّ تحسّناً (نسبة مئوية). */
    const val IMPROVEMENT_DELTA = 5f

    /**
     * أقل مجموع تعديل موجب (%) يُعدّ «عالياً» لربطه بكود خليط فقير (P0171/P0174).
     * يساوي بداية «انتبه» عمداً: بأقل منه التعديل طبيعي فلا نربطه بالكود.
     */
    const val LEAN_CODE_TRIM_MIN = 10f

    /** نسبة القيم التي تُحذف من الطرفين في المتوسط المشذّب. */
    const val TRIMMED_MEAN_CUT = 0.2f

    /** أقل عدد عينات يُستعمل فيه المتوسط المشذّب (أقل من ذلك فالمتوسط العادي). */
    const val TRIMMED_MEAN_MIN = 5

    /** هل نستخدم المتوسط المشذّب بدل المتوسط العادي؟ */
    const val USE_TRIMMED_MEAN = true

    /** نطاق دورات الخطوة. */
    fun rpmRange(step: TrimStep): ClosedFloatingPointRange<Float> = when (step) {
        TrimStep.IDLE -> IDLE_RPM_MIN..IDLE_RPM_MAX
        TrimStep.CRUISE -> CRUISE_RPM_MIN..CRUISE_RPM_MAX
    }
}
