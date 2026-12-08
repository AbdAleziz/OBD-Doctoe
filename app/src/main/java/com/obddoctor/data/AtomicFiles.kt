package com.obddoctor.data

import java.io.File

/**
 * كتابة مجموعة ملفات كعملية واحدة: إمّا تُكتب كلّها أو لا شيء.
 *
 * الطريقة: نكتب كل المحتوى في ملفات مؤقتة بجانب الهدف، ثم نبدّلها (إعادة تسمية)
 * واحداً واحداً. إن فشل التبديل نرجّع ما بدّلناه من نسخ احتياطية، فيبقى
 * التطبيق على حاله كما كان. هذا بديل المعاملة (transaction) حين لا توجد
 * قاعدة بيانات، وهو ما يحتاجه الاستيراد: لا بيانات نصف مستوردة.
 */
internal object AtomicFiles {

    /** لاحقة الملف المؤقت. */
    private const val TMP = ".obdtmp"

    /** لاحقة النسخة الاحتياطية أثناء التبديل. */
    private const val BAK = ".obdbak"

    /** خطّة لكل ملف: الهدف والمؤقت وهل كان موجوداً قبل التبديل. */
    private class Plan(val target: File, val tmp: File, val existed: Boolean) {
        var swapped = false
    }

    /**
     * يكتب كل الملفات على مراحل. يرجع true عند نجاح كل التبديلات.
     * عند الفشل يُرجَّع كل ملف بدّلناه إلى حاله السابق.
     */
    fun commit(writes: List<Pair<File, String>>): Boolean {
        val plan = ArrayList<Plan>(writes.size)

        // 1) التحضير: نكتب كل المحتوى في ملفات مؤقتة (لا نلمس الأصل بعد)
        for ((target, content) in writes) {
            val tmp = File(target.parentFile, target.name + TMP)
            val ok = runCatching {
                target.parentFile?.mkdirs()
                tmp.writeText(content, Charsets.UTF_8)
            }.isSuccess
            if (!ok) {
                // الملف المؤقت الذي فشلت كتابته لم يدخل الخطة بعد، فيُحذف هنا كي لا يبقى نصف مكتوب
                runCatching { tmp.delete() }
                rollback(plan)
                cleanup(plan)
                return false
            }
            plan += Plan(target, tmp, target.exists())
        }

        // 2) التبديل: كل ملف ينتقل من المؤقت إلى مكانه
        for (p in plan) {
            if (p.existed) {
                val bak = File(p.target.parentFile, p.target.name + BAK)
                bak.delete()
                runCatching { p.target.copyTo(bak, overwrite = true) }
            }
            if (!p.tmp.renameTo(p.target)) {
                rollback(plan)
                cleanup(plan)
                return false
            }
            p.swapped = true
        }

        cleanup(plan)
        return true
    }

    /** يرجّع الملفات التي بدّلناها إلى حالها السابقة. */
    private fun rollback(plan: List<Plan>) {
        plan.filter { it.swapped }.forEach { p ->
            val bak = File(p.target.parentFile, p.target.name + BAK)
            if (p.existed && bak.exists()) {
                runCatching { bak.copyTo(p.target, overwrite = true) }
            } else {
                runCatching { p.target.delete() }
            }
        }
    }

    /** ينظّف الملفات المؤقتة ونُسخها الاحتياطية. */
    private fun cleanup(plan: List<Plan>) {
        plan.forEach { p ->
            runCatching { p.tmp.delete() }
            runCatching { File(p.target.parentFile, p.target.name + BAK).delete() }
        }
    }
}
