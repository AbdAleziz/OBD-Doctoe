package com.obddoctor.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.obddoctor.MainActivity
import com.obddoctor.R
import com.obddoctor.data.BackupReminder
import com.obddoctor.data.BackupReminderState
import com.obddoctor.data.ReminderEngine
import com.obddoctor.data.ReminderStatus
import com.obddoctor.data.ReminderStore
import com.obddoctor.data.ReminderUrgency
import com.obddoctor.data.StoreFiles
import com.obddoctor.data.VehicleStore
import com.obddoctor.data.WorkDocumentStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * عامل دوري: يفحص التذكيرات مرة كل 24 ساعة ويعرض إشعاراً واحداً مجمّعاً.
 *
 * يقرأ المخازن **قراءة فقط** (لا يكتب ملفات) والحالة في SharedPreferences،
 * فلا يتعارض مع كتابة التطبيق. الإشعار بلا أي بيانات شخصية: عدّاد فقط.
 */
class ReminderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = ReminderPrefs(context)
        if (!prefs.notificationsEnabled) return Result.success()

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone).toEpochDay()

        // قراءة فقط: لا كتابة في أي ملف من ملفات التطبيق
        val store = ReminderStore(StoreFiles.reminders(context.filesDir))
        val open = store.reminders().filter { it.status == ReminderStatus.OPEN }
        var count = 0
        open.forEach { r ->
            val latest = store.latestReading(r.vin)
            val evaluation = ReminderEngine.evaluate(r, latest, today, zone)
            if (evaluation.urgency == ReminderUrgency.OVERDUE || evaluation.urgency == ReminderUrgency.DUE) {
                count++
            }
        }

        // تذكير النسخة الاحتياطية يُدمج في العدّاد نفسه (سطر إضافي)
        val backupState = BackupReminder.status(
            today = today,
            lastBackupAt = prefs.lastBackupAt?.let {
                Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay()
            },
            enabledAt = prefs.backupEnabledAt,
            intervalDays = prefs.backupIntervalDays,
            hasData = hasAnyData(context),
            enabled = prefs.backupReminderEnabled,
        )
        if (backupState.state == BackupReminderState.OVERDUE) count++

        // إشعار واحد في اليوم: لا إشعار إن لم يوجد مستحق
        if (!ReminderEngine.shouldNotify(today, prefs.lastNotifiedDay, count)) return Result.success()

        notify(context, count)
        prefs.lastNotifiedDay = today
        return Result.success()
    }

    /** هل في التطبيق بيانات أصلاً؟ (بلا تذكير بلا بيانات). */
    private fun hasAnyData(context: Context): Boolean {
        val root = context.filesDir
        if (VehicleStore(StoreFiles.vehicles(root)).list().isNotEmpty()) return true
        if (WorkDocumentStore(StoreFiles.documents(root)).list().isNotEmpty()) return true
        return ReminderStore(StoreFiles.reminders(root)).reminders().isNotEmpty()
    }

    /** إشعار مجمّع واحد: عنوان عام وعدّاد فقط (بلا اسم ولا هاتف ولا لوحة ولا VIN). */
    private fun notify(context: Context, count: Int) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // القناة: تُنشأ مرة واحدة (idempotent)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.rem_notify_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)

        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(R.string.rem_notify_text, count.toString())
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(context.getString(R.string.rem_notify_channel))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        /** معرّف قناة الإشعارات. */
        const val CHANNEL_ID = "workshop_reminders"

        /** معرّف الإشعار. */
        const val NOTIFICATION_ID = 4201

        /** اسم العمل الدوري. */
        const val WORK_NAME = "workshop_reminders_daily"

        /** فترة التنفيذ (24 ساعة). */
        const val INTERVAL_HOURS = 24L

        /** يسجّل العمل الدوري (يُستدعى عند تفعيل التذكير فقط). */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReminderWorker>(INTERVAL_HOURS, TimeUnit.HOURS).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** يلغي العمل الدوري (عند إيقاف التذكير). */
        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }
    }
}
