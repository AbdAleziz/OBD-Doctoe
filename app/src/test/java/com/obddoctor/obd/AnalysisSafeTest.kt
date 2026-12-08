package com.obddoctor.obd

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * حراسة: التحليل لا يستعمل أي حساس غير موثّق.
 *
 * القاعدة: أي PID بـ [Pid.analysisSafe] = false (صيغته غير مؤكدة) لا يدخل
 * في أي تحليل ولا حكم. الاختبار يفحص القوائم بفحص الشيفرة نفسها، فلن ينجو
 * استعماله لو أُضيف لاحقاً.
 */
class AnalysisSafeTest {

    /** جذر شيفرة التطبيق: يُبحث عنه من مجلد الوحدة. */
    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/obddoctor"),
            File("app/src/main/java/com/obddoctor"),
            File("../app/src/main/java/com/obddoctor"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("لم يُعثر على شيفرة التطبيق: " + candidates.joinToString { it.path })
    }

    /** ملفات التحليل: كل ما يخص تحليل تعديل الوقود + الطبقة التي تقرأ المحرك. */
    private fun analysisFiles(root: File): List<File> {
        val all = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val named = all.filter { it.name.startsWith("FuelTrim") }
        val vm = all.filter { it.name == "ObdViewModel.kt" }
        return (named + vm).distinct()
    }

    @Test fun `every pid used by the fuel trim analysis is analysis safe`() {
        assertTrue("the analysis must read something", FuelTrimAnalysis.PIDS.isNotEmpty())
        FuelTrimAnalysis.PIDS.forEach { p ->
            assertTrue("$p must be analysis safe", p.analysisSafe)
        }
    }

    @Test fun `no analysis file refers to an unverified pid`() {
        val root = sourceRoot()
        val unsafe = Pid.entries.filter { !it.analysisSafe }.map { it.name }.toSet()
        // لولا وجود حساس تجريبي واحد لما كان للحراسة معنى
        assertTrue("there must be at least one unverified pid to guard", unsafe.isNotEmpty())
        val files = analysisFiles(root)
        assertTrue("no analysis source found under " + root.path, files.isNotEmpty())
        files.forEach { f ->
            val text = f.readText()
            unsafe.forEach { name ->
                assertFalse("$name must not be used in " + f.name, text.contains("Pid." + name))
            }
        }
    }

    @Test fun `the boost pressure pid stays experimental`() {
        assertFalse(Pid.BOOST_PRESSURE.verified)
        assertFalse(Pid.BOOST_PRESSURE.analysisSafe)
    }
}
