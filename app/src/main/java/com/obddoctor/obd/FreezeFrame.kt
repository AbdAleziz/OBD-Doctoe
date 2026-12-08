package com.obddoctor.obd

/**
 * إطار التجميد (Mode 02، الإطار 00): ظروف السيارة لحظة تسجيل أول عطل.
 *
 * يخبر الفني متى ظهر العطل: هل المحرك بارد أم ساخن، تحت حمل أم على اللاحم، بأي سرعة،
 * وبأي تعديل وقود. وهذا يفرّق مثلاً بين تسريب هواء (يظهر على اللاحم) وضعف وقود (يظهر تحت الحمل).
 */
data class FreezeFrame(
    /** الكود الذي سجّل هذا الإطار (مثل P0171)؛ null إن لم يُقرأ. */
    val dtc: String? = null,
    /** قيم الحساسات لحظة تسجيل الكود، بترتيب أهميتها للتشخيص ([PIDS]). */
    val values: Map<Pid, Float> = emptyMap(),
) {
    /** لا إطار مخزّن (أو الوحدة لا تدعم الوضع 02). */
    val isEmpty: Boolean get() = dtc == null && values.isEmpty()

    companion object {
        /**
         * الحساسات التي تُطلب من الإطار، مرتبة بحسب فائدتها: الحرارة والحمل والسرعة أولاً،
         * ثم تعديلات الوقود وحساسات الهواء. لا يُطلب إلا ما تعلن الوحدة دعمه في الوضع 02.
         */
        val PIDS: List<Pid> = listOf(
            Pid.COOLANT,
            Pid.LOAD,
            Pid.SPEED,
            Pid.RPM,
            Pid.THROTTLE,
            Pid.SHORT_TRIM,
            Pid.LONG_TRIM,
            Pid.SHORT_TRIM_B2,
            Pid.LONG_TRIM_B2,
            Pid.MAP,
            Pid.INTAKE_TEMP,
            Pid.MAF,
            Pid.VOLTS,
        )
    }
}
