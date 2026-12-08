package com.obddoctor.data

import java.io.File

/**
 * عناوين ملفات بيانات التطبيق داخل ذاكرة التطبيق الخاصة.
 *
 * مركز واحد لكل المسارات حتى لا تتفرق: أي ملف جديد يُضاف هنا يدخل تلقائياً
 * في التصدير والاستيراد (النسخ الاحتياطي). المسارات نسبية لجذر البيانات
 * (filesDir) في كل دالة، فلا اعتماد على سياق ولا على مسار مطلق.
 */
object StoreFiles {

    /** ملفات السيارات وبيانات الزبائن وأوامر العمل. */
    fun vehicles(root: File): File = File(root, "vehicles.json")

    /** سجل لقطات الأعطال (قبل/بعد التصغير). */
    fun faults(root: File): File = File(root, "faults.json")

    /** بيانات الورشة (الاسم والهاتف والعنوان واسم الفني). */
    fun workshop(root: File): File = File(root, "workshop.json")

    /** نتائج قوائم الفحص (لكل سيارة ولكل قالب). */
    fun checklistRuns(root: File): File = File(root, "checklists.json")

    /** قوائم الفحص القابلة للتعديل من قبل الورشة. */
    fun checklistTemplates(root: File): File = File(root, "checklist_templates.json")

    /** نتائج اختبار البطارية والمولد. */
    fun battery(root: File): File = File(root, "batteries.json")

    /** نتائج تحليل تعديل الوقود (لكل سيارة). */
    fun fuelTrims(root: File): File = File(root, "fuel_trims.json")

    /** مجلد جلسات التسجيل (بيانات وصفية JSON + قراءات CSV). */
    fun sessions(root: File): File = File(root, "sessions")

    /** عروض الأسعار والفواتير. */
    fun documents(root: File): File = File(root, "documents.json")

    /** التذكيرات وقراءات العدّاد. */
    fun reminders(root: File): File = File(root, "reminders.json")

    /** سجل انتقالات مراحل الشغل (مصدر إحصائيات الورشة). */
    fun jobEvents(root: File): File = File(root, "job_events.json")

    /** شعار الورشة. */
    fun logo(root: File): File = File(root, "workshop/logo.png")

    /** تقارير PDF المولّدة. */
    fun reports(root: File): File = File(root, "reports")

    /** النسخ الاحتياطية المحفوظة داخل التطبيق. */
    fun backups(root: File): File = File(root, "backups")
}
