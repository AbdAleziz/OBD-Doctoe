package com.obddoctor.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * حالة التذكير أمام الفني: متأخر، مستحق اليوم، قريب، أو سليم.
 */
enum class ReminderUrgency {
    OVERDUE,
    DUE,
    SOON,
    OK,
}

/** سبب يوضّح حالة تذكير (يُترجَم في الواجهة). */
enum class ReminderReason {
    /** لا سبب: التذكير في وقته. */
    NONE,

    /** تجاوز تاريخ الاستحقاق. */
    PAST_DATE,

    /** بلغت المسافة kilometer الاستحقاق. */
    PAST_KM,

    /** استحق اليوم. */
    DUE_TODAY,

    /** قارب على الاستحقاق. */
    SOON,

    /** لا توجد قراءة عداد جديدة بعد اعتماد التذكير. */
    NO_NEW_READING,
}

/**
 * نتيجة تقييم تذكير: حالته وتاريخ استحقاقه ومسارته وآخر قراءة عداد.
 */
data class ReminderEvaluation(
    val urgency: ReminderUrgency,
    /** تاريخ الاستحقاق (epochDay) إن وُجد. */
    val dueEpochDay: Long?,
    /** كيلومتر الاستحقاق إن وُجد. */
    val dueKm: Long?,
    /** آخر قراءة عداد مسجّلة (الأحدث زمنياً). */
    val latestReading: OdometerReading?,
    /** هل القراءة المسجّلة قديمة (أقدم من [ReminderEngine.STALE_READING_DAYS])؟ */
    val readingStale: Boolean,
    /** لا توجد قراءة أحدث من مسافة اعتماد التذكير. */
    val noNewReading: Boolean,
    /** سبب الحالة. */
    val reason: ReminderReason,
    /** هل كُفّئ التذكير (تأجيل) بعد تاريخ الاستحقاق؟ */
    val snoozed: Boolean,
)

/**
 * سياسة قراءات العدّاد.
 *
 * القراءة الأقل من آخر قراءة لا تُحفظ بلا موافقة صريحة من الفني
 * («تصحيح»)، والقراءة نفسها لا تُحسب سليمة بلا موافقة.
 */
object OdometerPolicy {

    /** هل تُضاف القراءة تلقائياً عند حفظ الشغل؟ */
    fun autoAdd(last: OdometerReading?, newKm: Long): Boolean {
        if (newKm <= 0L) return false
        if (last == null) return true
        if (last.km == newKm) return false
        return newKm > last.km
    }

    /** هل تحتاج القراءة موافقة صريحة (لأنها أقل من آخر قراءة)؟ */
    fun needsApproval(last: OdometerReading?, newKm: Long): Boolean {
        if (newKm <= 0L) return false
        if (last == null) return false
        return newKm < last.km
    }
}

/**
 * حساب حالة التذكيرات.
 *
 * كل الحساب على **آخر قراءة مسجّلة** فقط: لا تقدير بالمسافة ولا استقراء
 * بالمعدل اليومي. وكل منطق زمني يستقبل [today] كوسيط (أيام منذ 1970)
 * فيُختبر على JVM بلا ساعة نظام.
 */
object ReminderEngine {

    /** حد «قريب» بالأيام. */
    const val SOON_DAYS = 14

    /** حد «قريب» بالكيلومترات. */
    const val SOON_KM = 500L

    /** عمر القراءة الذي تُعدّ قديمة به (بالأيام). */
    const val STALE_READING_DAYS = 90

    /**
     * تاريخ استحقاق التذكير (epochDay).
     *
     * المتابعة: التاريخ المكتوب. الصيانة: يوم الاعتماد + عدد الأشهر
     * (بحساب التقويم: 31 يناير + شهر = 28 أو 29 فبراير).
     */
    fun dueDate(reminder: Reminder): Long? = when {
        reminder.kind == ReminderKind.FOLLOW_UP -> reminder.dueEpochDay
        reminder.intervalMonths != null ->
            LocalDate.ofEpochDay(reminder.baseEpochDay)
                .plusMonths(reminder.intervalMonths.toLong())
                .toEpochDay()
        else -> null
    }

    /** كيلومتر استحقاق التذكير (إن وُجد). */
    fun dueKm(reminder: Reminder): Long? {
        val base = reminder.baseKm ?: return null
        val step = reminder.intervalKm ?: return null
        return runCatching { Math.addExact(base, step.toLong()) }.getOrNull()
    }

    /**
     * حالة التذكير.
     *
     * قواعد التأجيل: يبقى تاريخ الاستحقاق الأصلي كما هو في [ReminderEvaluation.dueEpochDay]،
     * لكن الاستحقاق الفعلي يُرجَّأ إلى نهاية التأجيل، فلا يظهر التذكير مستحقاً
     * ولا «قريباً» قبل انقضائها، ويظهر مستحقاً في يوم انقضائها. حالة
     * «تجاوز الكيلومتر» لا يوقفها التأجيل: بلغ العدّاد حدّه فعلاً.
     *
     * @param reminder التذكير.
     * @param latestOdometer آخر قراءة عداد **مسجّلة** (الأحدث زمنياً) أو null.
     * @param today اليوم الحالي (epochDay).
     * @param zone المنطقة الزمنية لتحويل وقت القراءة إلى يوم محلي.
     */
    fun evaluate(
        reminder: Reminder,
        latestOdometer: OdometerReading?,
        today: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ReminderEvaluation {
        val dueDay = dueDate(reminder)
        val dueKm = dueKm(reminder)

        // آخر قراءة: الأحدث زمنياً (comes from the store) — هنا نتحقق من صلاحيتها فقط
        val usable = latestOdometer?.takeIf { it.km >= 0L }
        val readingDay = usable?.let {
            Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().toEpochDay()
        }
        val stale = readingDay != null && (today - readingDay) > STALE_READING_DAYS

        // تذكير بالكيلومترات بلا قراءة أحدث من مسافة الاعتماد: لا يُحتسب بالكيلومترات
        val kmBased = dueKm != null
        val noNewReading = kmBased && (usable == null || usable.km < (reminder.baseKm ?: 0L))
        val kmReached = !noNewReading && dueKm != null && usable != null && usable.km >= dueKm
        val kmRemaining = if (!noNewReading && dueKm != null && usable != null) dueKm - usable.km else null

        val snoozed = reminder.snoozedUntilEpochDay != null && today < reminder.snoozedUntilEpochDay
        // التأجيل يرجّع الاستحقاق إلى نهاية التأجيل، والتاريخ الأصلي يبقى معروضاً للفني
        val effectiveDueDay = if (
            reminder.snoozedUntilEpochDay != null &&
            (dueDay == null || reminder.snoozedUntilEpochDay > dueDay)
        ) {
            reminder.snoozedUntilEpochDay
        } else {
            dueDay
        }
        val dateDue = effectiveDueDay != null && today >= effectiveDueDay
        val pastDue = dateDue && effectiveDueDay != null && today > effectiveDueDay
        // أثناء التأجيل لا يُحسب «قريب» بالتاريخ: التذكير مؤجَّل لا مستحق
        val dateRemaining = if (effectiveDueDay != null && !snoozed) effectiveDueDay - today else null

        val urgency: ReminderUrgency
        val reason: ReminderReason
        when {
            kmReached -> {
                urgency = ReminderUrgency.OVERDUE
                reason = ReminderReason.PAST_KM
            }
            pastDue -> {
                urgency = ReminderUrgency.OVERDUE
                reason = ReminderReason.PAST_DATE
            }
            dateDue -> {
                urgency = ReminderUrgency.DUE
                reason = ReminderReason.DUE_TODAY
            }
            dateRemaining != null && dateRemaining <= SOON_DAYS -> {
                urgency = ReminderUrgency.SOON
                reason = ReminderReason.SOON
            }
            kmRemaining != null && kmRemaining <= SOON_KM -> {
                urgency = ReminderUrgency.SOON
                reason = ReminderReason.SOON
            }
            else -> {
                urgency = ReminderUrgency.OK
                reason = if (noNewReading) ReminderReason.NO_NEW_READING else ReminderReason.NONE
            }
        }

        return ReminderEvaluation(
            urgency = urgency,
            dueEpochDay = dueDay,
            dueKm = dueKm,
            latestReading = usable,
            readingStale = stale,
            noNewReading = noNewReading,
            reason = reason,
            snoozed = snoozed,
        )
    }

    /**
     * هل يُرسل إشعار اليوم؟ (إشعار واحد مجمّع في اليوم).
     *
     * لا إشعار إن لم يوجد مستحق، ولا إشعار ثانٍ في اليوم نفسه.
     */
    fun shouldNotify(today: Long, lastNotifiedDay: Long?, dueCount: Int): Boolean {
        if (dueCount <= 0) return false
        return lastNotifiedDay == null || lastNotifiedDay != today
    }

    /**
     * «تم وجدّد»: يقفل التذكير وينشئ دورة جديدة.
     *
     * قاعدة الدورة الجديدة: baseKm = آخر قراءة (أو المُدخلة الآن)،
     * وbaseEpochDay = اليوم. التذكير القديم يبقى في السجل.
     */
    fun renew(
        reminder: Reminder,
        newBaseKm: Long?,
        today: Long,
        now: Long,
        newId: String,
    ): Pair<Reminder, Reminder> {
        val closed = reminder.copy(status = ReminderStatus.DONE, doneAt = now)
        val km = newBaseKm ?: reminder.baseKm
        val next = reminder.copy(
            id = newId,
            status = ReminderStatus.OPEN,
            createdAt = now,
            doneAt = null,
            baseKm = km,
            baseEpochDay = today,
            snoozedUntilEpochDay = null,
        )
        return closed to next
    }
}
