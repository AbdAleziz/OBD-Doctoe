package com.obddoctor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * كل مفتاح جديد (qt_ / rem_ / st_ / bkr_) موجود في الملفين وبنفس الاسم،
 * ولا قيمته فارغة.
 */
class StringKeysTest {

    private val prefixes = listOf("qt_", "rem_", "st_", "bkr_")

    @Test fun every_new_key_exists_in_both_languages() {
        val ar = TestStrings.load("values")
        val en = TestStrings.load("values-en")
        assertTrue("strings.xml not found", ar.isNotEmpty())
        assertTrue("values-en/strings.xml not found", en.isNotEmpty())

        fun keys(map: Map<String, String>) =
            map.keys.filter { k -> prefixes.any { k.startsWith(it) } }.sorted()

        val arKeys = keys(ar)
        val enKeys = keys(en)
        assertTrue("no new keys found", arKeys.isNotEmpty())
        assertEquals("key sets differ between languages", arKeys, enKeys)

        arKeys.forEach { k ->
            assertTrue("empty arabic value: $k", ar[k]?.isNotBlank() == true)
            assertTrue("empty english value: $k", en[k]?.isNotBlank() == true)
        }
    }
}
