package com.obddoctor.data

import com.obddoctor.obd.Pid
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.UUID

/**
 * يسجّل القراءات الحية أثناء القيادة ويكتبها في ملف CSV لحظة بلحظة.
 *
 * الكتابة أثناء التسجيل (وليس عند الإيقاف فقط) تعني أن انقطاعاً مفاجئاً لا يُفقد كل القراءات،
 * والمخطط الحي يقرأ من مخزن داخلي محدود الحجم بدل الملف.
 */
class SessionRecorder(private val store: SessionStore) {

    companion object {
        /** عدد العيّنات المحفوظة في الذاكرة لرسم المخطط الحي (الباقي في الملف). */
        const val MAX_CHART_SAMPLES = 900
    }

    private var writer: BufferedWriter? = null
    private var activePids: List<Pid> = emptyList()
    private var session: LogSession? = null
    private var startedAt = 0L
    private var lastWriteAt = 0L
    private var count = 0
    private val chart = ArrayDeque<LogSample>()

    /** الفاصل الزمني بين عيّنتين (مللي ثانية). */
    var intervalMs: Long = 1000L

    val isActive: Boolean get() = writer != null
    val sampleCount: Int get() = count
    val activeSession: LogSession? get() = session
    val pids: List<Pid> get() = activePids

    /** آخر عيّنات (للرسم الحي). */
    fun chartSamples(): List<LogSample> = chart.toList()

    /** يبدأ جلسة جديدة. يرجع null إن كانت هناك جلسة جارية أو تعذّر إنشاء الملف. */
    fun start(vin: String, title: String, pids: List<Pid>): LogSession? {
        if (isActive) return null
        val id = "log_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().take(6)
        val file = store.csvFile(id)
        return try {
            val w = BufferedWriter(OutputStreamWriter(file.outputStream(), Charsets.UTF_8), 8192)
            w.write(LogCsv.header(pids))
            w.newLine()
            w.flush()
            writer = w
            activePids = pids
            startedAt = System.currentTimeMillis()
            lastWriteAt = 0L
            count = 0
            chart.clear()
            val s = LogSession(id, vin, title, startedAt, startedAt, pids.map { it.name }, 0)
            session = s
            s
        } catch (e: Exception) {
            writer = null
            activePids = emptyList()
            session = null
            null
        }
    }

    /**
     * يسجّل عيّنة إن حان دورها. القيم تأتي من آخر قراءة لكل حساس مسجَّل.
     * تعيد true إن كُتبت العيّنة فعلاً.
     */
    fun record(values: Map<Pid, Float>, now: Long = System.currentTimeMillis()): Boolean {
        val w = writer ?: return false
        if (lastWriteAt != 0L && now - lastWriteAt < intervalMs) return false
        lastWriteAt = now
        val elapsed = now - startedAt
        return try {
            w.write(LogCsv.row(elapsed, values, activePids, LogCsv.clockOf(now)))
            w.newLine()
            w.flush()
            count++
            val sample = LogSample(
                elapsed,
                activePids.mapNotNull { p -> values[p]?.let { p.name to it } }.toMap(),
            )
            chart.addLast(sample)
            while (chart.size > MAX_CHART_SAMPLES) chart.removeFirst()
            true
        } catch (e: Exception) {
            false
        }
    }

    /** ينهي الجلسة ويحفظ بياناتها الوصفية. يرجع الجلسة المحفوظة أو null إن لم تكن هناك جلسة. */
    fun stop(now: Long = System.currentTimeMillis()): LogSession? {
        val w = writer ?: return null
        val s = session ?: return null
        runCatching { w.flush(); w.close() }
        writer = null
        val done = s.copy(endedAt = now, sampleCount = count)
        store.save(done)
        session = done
        return done
    }

    /** يلغي الجلسة ويحذف ملفها (بدون حفظ). */
    fun cancel() {
        val w = writer
        writer = null
        val s = session
        session = null
        runCatching { w?.flush(); w?.close() }
        if (s != null) store.delete(s.id)
        chart.clear()
        count = 0
    }
}
