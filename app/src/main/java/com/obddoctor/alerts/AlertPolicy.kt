package com.obddoctor.alerts

import com.obddoctor.obd.Level
import com.obddoctor.obd.Pid

/**
 * سياسة إطلاق التنبيهات: منطق خالص بلا اعتماد على أندرويد، فيمكن اختباره وحده
 * والتعامل مع الصوت والاهتزاز يبقى في [AlertEngine].
 *
 * القواعد:
 *  - التنبيه يُطلق عند *ارتفاع* المستوى فقط (عادي ← تحذير، أو تحذير ← خطر)،
 *    فلا يتكرر التنبيه ما دامت القراءة فوق الحد.
 *  - تُعاد تسليح القراءة عند رجوعها إلى الطبيعي، فينبه مرة أخرى إن عادت فوق الحد.
 *  - فترة السماح مؤقتة لكل *مستوى* على حدة: فترة سماح التحذير لا تبتلع تنبيه
 *    الخطر. فلو تحوّل الحساس من تحذير إلى خطر في أثناء فترة السماح، يُطلق
 *    تنبيه الخطر فوراً بدل أن يُبتلع وبلا أن يُعاد.
 */
class AlertPolicy(private val cooldownMs: Long = COOLDOWN_MS) {

    /** آخر مستوى مرصود لكل حساس (للكشف عن الارتفاع). */
    private val lastLevel = HashMap<Pid, Level>()

    /** وقت آخر تنبيه لكل (حساس، مستوى). */
    private val lastFired = HashMap<Key, Long>()

    /** مفتاح فترة السماح: الحساس والمستوى معاً. */
    private data class Key(val pid: Pid, val level: Level)

    /**
     * هل يُطلق تنبيه لهذا الحساس عند هذا المستوى الآن؟
     *
     * [level] مستوى القراءة الحالي (يُحدَّث به آخر مستوى مرصود)، و[now] الوقت
     * بالمللي ثانية. تُستدعى الدالة لكل قراءة في الدورتين.
     */
    fun shouldAlert(pid: Pid, level: Level, now: Long): Boolean {
        val prev = lastLevel[pid]
        lastLevel[pid] = level
        if (level == Level.OK) return false

        // ارتفاع المستوى: من مجهول أو طبيعي ← فوق الحد، أو تحذير ← خطر
        val rising = prev == null || prev == Level.OK || (prev == Level.WARN && level == Level.BAD)
        if (!rising) return false

        // فترة السماح تُقاس لكل مستوى على حدة، ففترة سماح التحذير لا تبتلع الخطر
        val key = Key(pid, level)
        val fired = lastFired[key]
        if (fired != null && now - fired < cooldownMs) return false
        lastFired[key] = now
        return true
    }

    /** نسيان كل حالة (عند قطع الاتصال) حتى لا يرث اتصال جديد تنبيهات قديمة. */
    fun reset() {
        lastLevel.clear()
        lastFired.clear()
    }

    companion object {
        /** فترة سماح بين تنبيهين لنفس الحساس والمستوى. */
        const val COOLDOWN_MS = 20_000L
    }
}
