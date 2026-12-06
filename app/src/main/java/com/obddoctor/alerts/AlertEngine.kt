package com.obddoctor.alerts

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.obddoctor.obd.Level
import com.obddoctor.obd.Pid
import com.obddoctor.obd.Thresholds
import com.obddoctor.obd.levelOf

/** حدث تنبيه واحد: أي حساس تجاوز الحد، وما قيمته، ومتى حدث. */
data class AlertEvent(val pid: Pid, val level: Level, val value: Float, val at: Long)

/**
 * محرّك التنبيهات: يراقب القراءات الحية ويطلق صوتاً واهتزازاً عند تجاوز الحدود
 * التي يختارها المستخدم.
 *
 * قرار الإطلاق نفسه في [AlertPolicy] (منطق خالص قابل للاختبار)، وهنا فقط
 * تشغيل الصوت والاهتزاز.
 */
class AlertEngine(context: Context) {

    private val appContext = context.applicationContext
    private val policy = AlertPolicy()
    private var tone: ToneGenerator? = null
    private var vibrator: Vibrator? = null

    /** الحساسات المرصودة: ما له حدّ معنى. */
    private val watched = listOf(
        Pid.COOLANT, Pid.OIL_TEMP, Pid.INTAKE_TEMP, Pid.RPM, Pid.VOLTS,
        Pid.SHORT_TRIM, Pid.LONG_TRIM,
    )

    /**
     * يفحص القراءات الحالية ويطلق التنبيهات المناسبة.
     * [onAlert] يُستدعى لكل تنبيه (لتسجيله وعرضه في الواجهة).
     */
    fun update(
        live: Map<Pid, Float>,
        thresholds: Thresholds,
        sound: Boolean,
        vibrate: Boolean,
        now: Long = System.currentTimeMillis(),
        onAlert: (AlertEvent) -> Unit,
    ) {
        for (pid in watched) {
            val v = live[pid] ?: continue
            val level = levelOf(pid, v, thresholds)
            if (!policy.shouldAlert(pid, level, now)) continue
            if (sound) beep(level)
            if (vibrate) buzz(level)
            onAlert(AlertEvent(pid, level, v, now))
        }
    }

    /** نسيان كل حالة (عند قطع الاتصال) حتى لا يرث اتصال جديد تنبيهات قديمة. */
    fun reset() {
        policy.reset()
    }

    private fun beep(level: Level) {
        try {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85).also { tone = it }
            val toneId = if (level == Level.BAD) {
                ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
            } else {
                ToneGenerator.TONE_PROP_BEEP
            }
            val ms = if (level == Level.BAD) 700 else 350
            t.startTone(toneId, ms)
        } catch (e: RuntimeException) {
            // بعض الأجهزة لا تسمح بالنغمات: نتجاهل ولا نُسقط التطبيق
        }
    }

    private fun buzz(level: Level) {
        try {
            val v = vibrator ?: obtainVibrator().also { vibrator = it }
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 26) {
                val pattern = if (level == Level.BAD) {
                    longArrayOf(0, 450, 180, 450)
                } else {
                    longArrayOf(0, 300)
                }
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(if (level == Level.BAD) 900L else 300L)
            }
        } catch (e: Exception) {
            // الاهتزاز غير متاح: نتجاهل
        }
    }

    @Suppress("DEPRECATION")
    private fun obtainVibrator(): Vibrator {
        if (Build.VERSION.SDK_INT >= 31) {
            val vm = appContext.getSystemService(VibratorManager::class.java)
            if (vm != null) return vm.defaultVibrator
        }
        return appContext.getSystemService(Vibrator::class.java)
            ?: throw IllegalStateException("no vibrator")
    }

    /**
     * تحرّر موارد الصوت والاهتزاز.
     *
     * [ToneGenerator] مورد أصلي (native): إبقاؤه مفتوحاً حتى نهاية عمر التطبيق
     * تسريب موارد، فنستدعي هذه الدالة عند زوال المالك (onCleared في الـ ViewModel).
     * بعد استدعائها يبقى المحرك صالحاً للاستعمال: يُنشأ ToneGenerator جديد عند أول نغمة.
     */
    fun release() {
        runCatching { tone?.stopTone() }
        runCatching { tone?.release() }
        tone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }
}
