package com.obddoctor.data

import java.util.UUID

/**
 * توليد معرّفات جديدة بصيغة المشروع: `<بادئة>_<ميلي ثانية>_<6 أحرف>`.
 *
 * المعرّف يجمع الوقت (كي تُرتَّب الملفات زمنياً) مع جزء عشوائي (كي لا يتكرر
 * معرّفان في اللحظة نفسها).
 */
object Ids {

    /** يبني معرّفاً من بادئة ولحظة زمنية بالميلي ثانية. */
    fun newId(prefix: String, millis: Long): String =
        prefix + "_" + millis + "_" + UUID.randomUUID().toString().take(6)
}
