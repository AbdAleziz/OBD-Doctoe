package com.obddoctor.report

import com.obddoctor.data.FaultCode
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.SnapshotKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حكم الإصلاح: لا يُعطى «تم إصلاح العطل» إلا إذا اختفت كل الأعطال
 * ولم تظهر أعطال جديدة.
 */
class RepairVerdictTest {

    private fun snap(codes: List<String>, id: String = "s" + codes.joinToString(",")) = FaultSnapshot(
        id = id,
        vin = "4T1BF1FK5JU000000",
        carTitle = "Toyota Camry",
        timestamp = 1000L,
        kind = SnapshotKind.SCAN,
        mil = codes.isNotEmpty(),
        codes = codes.map { FaultCode(it) },
    )

    @Test fun every_fault_cleared_means_fixed() {
        val c = compareRepair(snap(listOf("P0420", "P0171")), snap(emptyList(), "after"))
        assertEquals(RepairVerdict.FIXED, c.verdict)
        assertEquals(listOf("P0171", "P0420"), c.cleared)
        assertTrue(c.remaining.isEmpty())
        assertTrue(c.added.isEmpty())
    }

    @Test fun one_remaining_code_means_not_fixed() {
        val c = compareRepair(snap(listOf("P0420", "P0171")), snap(listOf("P0420"), "after"))
        assertEquals(RepairVerdict.NOT_FIXED, c.verdict)
        assertEquals(listOf("P0420"), c.remaining)
        assertEquals(listOf("P0171"), c.cleared)
    }

    @Test fun a_new_code_means_not_fixed() {
        val c = compareRepair(snap(listOf("P0420")), snap(listOf("P0300"), "after"))
        assertEquals(RepairVerdict.NOT_FIXED, c.verdict)
        assertEquals(listOf("P0300"), c.added)
        assertTrue(c.remaining.isEmpty())
    }

    @Test fun no_faults_before_is_neutral_not_green() {
        val c = compareRepair(snap(emptyList()), snap(emptyList(), "after"))
        assertEquals(RepairVerdict.NO_FAULTS_BEFORE, c.verdict)
    }

    @Test fun faults_appearing_out_of_nowhere_are_not_fixed() {
        val c = compareRepair(snap(emptyList()), snap(listOf("P0300"), "after"))
        assertEquals(RepairVerdict.NOT_FIXED, c.verdict)
        assertEquals(listOf("P0300"), c.added)
    }

    @Test fun comparison_reuses_the_existing_snapshot_diff() {
        val before = snap(listOf("P0420", "P0171"))
        val after = snap(listOf("P0420", "P0300"), "after")
        val c = compareRepair(before, after)
        val diff = com.obddoctor.data.diffSnapshots(before, after)
        assertEquals(diff.kept, c.remaining)
        assertEquals(diff.removed, c.cleared)
        assertEquals(diff.added, c.added)
    }

    @Test fun a_snapshot_without_live_values_is_not_faked() {
        val before = snap(listOf("P0420"))
        val after = snap(emptyList(), "after")
        assertTrue(before.live.isEmpty())
        assertTrue(after.live.isEmpty())
        assertFalse(compareRepair(before, after).hasRemaining)
    }
}
