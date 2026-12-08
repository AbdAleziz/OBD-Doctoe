package com.obddoctor.report

import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.diffSnapshots

/**
 * حكم الإصلاح: هل اختفت الأعطال التي كانت قبل الإصلاح؟
 *
 * لا يُعطى حكم «تم الإصلاح» إلا إذا كانت هناك أعطال قبل، وأختفيت كلها،
 * ولم تظهر أعطال جديدة. أي بقاء أو كود جديد = «لا تزال هناك أعطال».
 */
enum class RepairVerdict {
    /** اختفت كل أعطال ما قبل الإصلاح ولم تظهر أعطال جديدة. */
    FIXED,

    /** بقي عطل أو ظهر عطل جديد. */
    NOT_FIXED,

    /** لم تكن هناك أعطال مسجّلة أصلاً، فلا حكم على الإصلاح. */
    NO_FAULTS_BEFORE,
}

/** نتيجة المقارنة بين لقطة قبل الإصلاح ولقطة بعده. */
data class RepairComparison(
    val before: FaultSnapshot,
    val after: FaultSnapshot,
    /** الأكواد التي اختفت (عولجت). */
    val cleared: List<String>,
    /** الأكواد التي بقيت بعد الإصلاح. */
    val remaining: List<String>,
    /** أكواد جديدة ظهرت بعد الإصلاح. */
    val added: List<String>,
    val verdict: RepairVerdict,
) {
    val hasRemaining: Boolean get() = remaining.isNotEmpty()
    val hasAdded: Boolean get() = added.isNotEmpty()
}

/**
 * يقارن لقطتين ويقرر: هل أُصلح العطل فعلاً؟
 * يستعمل المقارنة القائمة في [diffSnapshots] فلا تتكرّر القواعد في مكانين.
 *
 * منطق خالص بلا أندرويد، فيخضع لاختبارات وحدة.
 */
fun compareRepair(before: FaultSnapshot, after: FaultSnapshot): RepairComparison {
    val diff = diffSnapshots(before, after)
    val cleared = diff.removed
    val remaining = diff.kept
    val added = diff.added
    val verdict = when {
        before.codes.isEmpty() && after.codes.isEmpty() -> RepairVerdict.NO_FAULTS_BEFORE
        // بلا أعطال قبل الإصلاح فلا معنى لحكم «تم الإصلاح»، وأي كود ظهر فهو عطل جديد
        before.codes.isEmpty() -> RepairVerdict.NOT_FIXED
        remaining.isEmpty() && added.isEmpty() -> RepairVerdict.FIXED
        else -> RepairVerdict.NOT_FIXED
    }
    return RepairComparison(before, after, cleared, remaining, added, verdict)
}
