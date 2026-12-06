package com.obddoctor.obd

import java.io.File
import java.io.InputStream

/** يفتح ملفات assets الحقيقية من المشروع (اختبارات JVM لا تحمّل APK). */
internal object TestAssets {
    private val root: File = listOf("src/main/assets", "app/src/main/assets")
        .map(::File).firstOrNull { it.isDirectory }
        ?: error("assets directory not found from ${File(".").absolutePath}")

    fun open(path: String): InputStream = File(root, path).inputStream()

    fun lines(path: String): List<String> = File(root, path).readLines(Charsets.UTF_8).filter { it.isNotBlank() }
}
