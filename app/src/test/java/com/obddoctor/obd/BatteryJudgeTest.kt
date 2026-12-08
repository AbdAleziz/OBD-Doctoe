package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Test

/** حدود الجهد وحكم كل خطوة من خطوات اختبار البطارية. */
class BatteryJudgeTest {

    @Test fun resting_voltage_thresholds() {
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateResting(12.6f))
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateResting(12.4f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateResting(12.2f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateResting(12.0f))
        assertEquals(BatteryRating.BAD, BatteryJudge.rateResting(11.9f))
        assertEquals(BatteryRating.BAD, BatteryJudge.rateResting(10.0f))
    }

    @Test fun cranking_voltage_thresholds() {
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateCranking(9.6f))
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateCranking(10.5f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateCranking(9.5f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateCranking(7.0f))
        assertEquals(BatteryRating.BAD, BatteryJudge.rateCranking(5.0f))
    }

    @Test fun running_voltage_thresholds() {
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateRunning(13.5f))
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateRunning(14.0f))
        assertEquals(BatteryRating.GOOD, BatteryJudge.rateRunning(14.8f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateRunning(13.3f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.rateRunning(14.9f))
        assertEquals(BatteryRating.BAD, BatteryJudge.rateRunning(13.1f))
        assertEquals(BatteryRating.BAD, BatteryJudge.rateRunning(15.1f))
    }

    @Test fun overall_takes_the_worst_step() {
        assertEquals(BatteryRating.GOOD, BatteryJudge.overall(12.6f, 10.0f, 14.0f))
        assertEquals(BatteryRating.WEAK, BatteryJudge.overall(12.2f, 10.0f, 14.0f))
        assertEquals(BatteryRating.BAD, BatteryJudge.overall(11.5f, 10.0f, 14.0f))
        assertEquals(BatteryRating.BAD, BatteryJudge.overall(12.6f, 10.0f, 15.5f))
        assertEquals(BatteryRating.UNKNOWN, BatteryJudge.overall(null, null, null))
    }

    @Test fun missing_readings_do_not_hide_a_bad_one() {
        // قياس واحد فقط سيّئ يبقى سيئاً
        assertEquals(BatteryRating.BAD, BatteryJudge.overall(null, null, 13.0f))
    }

    @Test fun cause_points_at_the_first_fault() {
        assertEquals(BatteryCause.ALTERNATOR_OVERCHARGING, BatteryJudge.cause(12.6f, 10f, 15.5f))
        assertEquals(BatteryCause.ALTERNATOR_NOT_CHARGING, BatteryJudge.cause(12.6f, 10f, 13.0f))
        assertEquals(BatteryCause.STARTER_VOLTAGE_DROP, BatteryJudge.cause(12.6f, 9.0f, 14.0f))
        assertEquals(BatteryCause.BATTERY_DISCHARGED, BatteryJudge.cause(11.5f, 10f, 14.0f))
        assertEquals(BatteryCause.BATTERY_WEAK, BatteryJudge.cause(12.2f, 10f, 14.0f))
        assertEquals(BatteryCause.OK, BatteryJudge.cause(12.6f, 10f, 14.0f))
        assertEquals(BatteryCause.UNKNOWN, BatteryJudge.cause(null, null, null))
    }
}
