package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات تحليل تعديل الوقود: المتوسطات وحساب المجموع لكل بنك، وكل فرع من فروع الحكم.
 *
 * المنطق كله دوال خالصة، فهذه الاختبارات تغطّي التحليل بلا سيارة وبلا أندرويد.
 */
class FuelTrimTest {

    /** عيّنة واحدة جاهزة. */
    private fun sample(
        rpm: Float = 800f,
        stft: Float? = 0f,
        ltft: Float? = 0f,
        coolant: Float? = 90f,
        fuel: Int? = FuelStatus.CLOSED_LOOP,
        stft2: Float? = null,
        ltft2: Float? = null,
        fuel2: Int? = null,
        t: Long = 0L,
    ) = TrimSample(
        elapsedMs = t,
        rpm = rpm,
        coolantC = coolant,
        stft = stft,
        ltft = ltft,
        stftBank2 = stft2,
        ltftBank2 = ltft2,
        fuelStatus = fuel,
        fuelStatusBank2 = fuel2,
    )

    /** قياس كامل بخطوتين. */
    private fun run(
        idleStft: Float = 0f,
        idleLtft: Float = 0f,
        cruiseStft: Float = 0f,
        cruiseLtft: Float = 0f,
        idleRpm: Float = 800f,
        cruiseRpm: Float = 2500f,
        coolant: Float? = 90f,
        fuel: Int? = FuelStatus.CLOSED_LOOP,
        fuel2: Int? = null,
        count: Int = 12,
        bank2: Pair<Float, Float>? = null,
        dtcCount: Int? = null,
        diesel: Boolean = false,
        trimSupported: Boolean = true,
    ) = TrimRun(
        idle = List(count) {
            sample(
                rpm = idleRpm, stft = idleStft, ltft = idleLtft, coolant = coolant, fuel = fuel,
                stft2 = bank2?.first, ltft2 = bank2?.second, fuel2 = fuel2, t = it * 1000L,
            )
        },
        cruise = List(count) {
            sample(
                rpm = cruiseRpm, stft = cruiseStft, ltft = cruiseLtft, coolant = coolant, fuel = fuel,
                stft2 = bank2?.first, ltft2 = bank2?.second, fuel2 = fuel2, t = it * 1000L,
            )
        },
        diesel = diesel,
        trimSupported = trimSupported,
        dtcCount = dtcCount,
        dtcCodes = if (dtcCount == null) emptyList() else List(dtcCount) { "P000" + it },
    )

    // ------------------------------------------------------------ المتوسطات

    @Test fun `the plain average is the mean of the values`() {
        assertEquals(2f, FuelTrimAnalysis.averageOf(listOf(1f, 2f, 3f))!!, 0.0001f)
        assertNull(FuelTrimAnalysis.averageOf(emptyList()))
    }

    @Test fun `the trimmed mean ignores the extreme values`() {
        val values = listOf(10f, 11f, 12f, 13f, 14f, 100f)
        // المتوسط العادي يأخذ القفزة معه
        assertTrue(FuelTrimAnalysis.averageOf(values)!! > 26f)
        // المتوسط المشذّب يحذف الطرفين
        assertEquals(12.5f, FuelTrimAnalysis.trimmedMeanOf(values)!!, 0.0001f)
    }

    @Test fun `the trimmed mean falls back to the plain mean on few samples`() {
        assertEquals(2f, FuelTrimAnalysis.trimmedMeanOf(listOf(1f, 2f, 3f))!!, 0.0001f)
    }

    // ------------------------------------------------- المجموع لكل بنك

    @Test fun `the total of a bank is the short plus the long trim`() {
        val samples = listOf(
            sample(stft = 4f, ltft = 6f),
            sample(stft = 6f, ltft = 4f),
        )
        val stats = FuelTrimAnalysis.bankStats(samples, TrimStep.IDLE, 1)
        assertEquals(10f, stats.total!!, 0.0001f)
        assertEquals(5f, stats.stft!!, 0.0001f)
        assertEquals(5f, stats.ltft!!, 0.0001f)
        assertEquals(2, stats.samples)
        assertEquals(TrimSeverity.ATTENTION, stats.severity)
    }

    @Test fun `the second bank is measured on its own pids`() {
        val samples = listOf(
            sample(stft = 1f, ltft = 1f, stft2 = 20f, ltft2 = 5f),
        )
        val b1 = FuelTrimAnalysis.bankStats(samples, TrimStep.IDLE, 1)
        val b2 = FuelTrimAnalysis.bankStats(samples, TrimStep.IDLE, 2)
        assertEquals(2f, b1.total!!, 0.0001f)
        assertEquals(25f, b2.total!!, 0.0001f)
        assertEquals(TrimSeverity.PROBLEM, b2.severity)
    }

    // ------------------------------------------------------------- الأحكام

    @Test fun `normal trims give a normal verdict`() {
        val r = FuelTrimAnalysis.analyze(run(idleStft = 1f, idleLtft = 1f, cruiseStft = 0f, cruiseLtft = 1f))
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
        assertEquals(TrimSeverity.NORMAL, r.severity)
        assertTrue(r.causes.isEmpty())
    }

    @Test fun `a total above ten percent needs attention`() {
        val r = FuelTrimAnalysis.analyze(run(idleStft = 8f, idleLtft = 7f, cruiseStft = 8f, cruiseLtft = 7f))
        assertEquals(FuelTrimVerdict.ATTENTION, r.verdict)
    }

    @Test fun `a total above twenty percent is a problem`() {
        val r = FuelTrimAnalysis.analyze(run(idleStft = 13f, idleLtft = 12f, cruiseStft = 13f, cruiseLtft = 12f))
        assertEquals(FuelTrimVerdict.PROBLEM, r.verdict)
        assertEquals(TrimSeverity.PROBLEM, r.severity)
    }

    @Test fun `a worse idle that improves at 2500 points to a vacuum leak`() {
        // أسوأ عند اللاحم ويتحسن مع السرعة
        val r = FuelTrimAnalysis.analyze(run(idleStft = 10f, idleLtft = 8f, cruiseStft = 4f, cruiseLtft = 2f))
        assertTrue(r.causes.contains(TrimCauseId.VACUUM_LEAK))
        assertTrue(!r.causes.contains(TrimCauseId.WEAK_FUEL))
    }

    @Test fun `positive trims at both steps point to weak fuel delivery`() {
        val r = FuelTrimAnalysis.analyze(run(idleStft = 8f, idleLtft = 7f, cruiseStft = 8f, cruiseLtft = 6f))
        assertTrue(r.causes.contains(TrimCauseId.WEAK_FUEL))
        assertTrue(!r.causes.contains(TrimCauseId.VACUUM_LEAK))
    }

    @Test fun `negative trims at both steps point to a rich mixture`() {
        val r = FuelTrimAnalysis.analyze(run(idleStft = -12f, idleLtft = -12f, cruiseStft = -6f, cruiseLtft = -6f))
        assertTrue(r.causes.contains(TrimCauseId.RICH))
        assertEquals(FuelTrimVerdict.PROBLEM, r.verdict)
    }

    @Test fun `one abnormal bank points to a bank specific cause`() {
        val r = FuelTrimAnalysis.analyze(
            run(
                idleStft = 10f, idleLtft = 8f, cruiseStft = 10f, cruiseLtft = 8f,
                bank2 = 1f to 1f,
            ),
        )
        assertTrue(r.causes.contains(TrimCauseId.BANK_SPECIFIC))
    }

    @Test fun `normal trims with stored codes say so explicitly`() {
        val r = FuelTrimAnalysis.analyze(run(dtcCount = 2))
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
        assertTrue(r.causes.contains(TrimCauseId.STORED_DTC))
        assertEquals(2, r.dtcCount)
    }

    @Test fun `an unreadable fuel system status never gives a confident normal verdict`() {
        // لا قراءة لحالة نظام الوقود: الحكم «لا يمكن الجزم» حتى لو كانت الأرقام طبيعية
        val r = FuelTrimAnalysis.analyze(run(fuel = null))
        assertEquals(LoopState.UNKNOWN, r.loopState)
        assertEquals(FuelTrimVerdict.UNCERTAIN, r.verdict)
        assertNotEquals(FuelTrimVerdict.NORMAL, r.verdict)
        // والأرقام تبقى معروضة
        assertEquals(TrimSeverity.NORMAL, r.severity)
        assertEquals(2, r.banks.size)
    }

    @Test fun `an invalid fuel system code counts as unknown, not as open loop`() {
        val r = FuelTrimAnalysis.analyze(run(fuel = 3))
        assertEquals(LoopState.UNKNOWN, r.loopState)
        assertEquals(FuelTrimVerdict.UNCERTAIN, r.verdict)
    }

    @Test fun `an open loop engine blocks the verdict and asks for a warm engine`() {
        val r = FuelTrimAnalysis.analyze(run(fuel = FuelStatus.OPEN_COLD))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(LoopState.NOT_CLOSED, r.loopState)
        assertEquals(TrimBlockReason.LOOP_OPEN_COLD, r.blockReason)
        assertTrue(r.causes.isEmpty())
    }

    @Test fun `a faulty closed loop blocks the verdict`() {
        val r = FuelTrimAnalysis.analyze(run(fuel = FuelStatus.CLOSED_LOOP_FAULT))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.LOOP_FAULT, r.blockReason)
    }

    @Test fun `a stopped engine blocks the verdict`() {
        val r = FuelTrimAnalysis.analyze(run(fuel = FuelStatus.OFF))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.ENGINE_OFF, r.blockReason)
    }

    @Test fun `too few samples give no verdict at all`() {
        val r = FuelTrimAnalysis.analyze(run(count = FuelTrimConfig.MIN_SAMPLES - 1))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.INSUFFICIENT_SAMPLES, r.blockReason)
    }

    @Test fun `a missing step gives no verdict`() {
        val r = FuelTrimAnalysis.analyze(TrimRun(idle = emptyList(), cruise = emptyList()))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.STEP_MISSING, r.blockReason)
    }

    @Test fun `a cold engine gives no verdict`() {
        val r = FuelTrimAnalysis.analyze(run(coolant = 40f))
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.COOLANT_COLD, r.blockReason)
    }

    @Test fun `a diesel engine is not analysed at all`() {
        val r = FuelTrimAnalysis.analyze(run(diesel = true))
        assertEquals(FuelTrimVerdict.NOT_APPLICABLE, r.verdict)
        assertEquals(TrimBlockReason.DIESEL, r.blockReason)
    }

    @Test fun `a car without fuel trim support is not analysed`() {
        val r = FuelTrimAnalysis.analyze(run(trimSupported = false))
        assertEquals(FuelTrimVerdict.NOT_APPLICABLE, r.verdict)
        assertEquals(TrimBlockReason.UNSUPPORTED, r.blockReason)
    }

    @Test fun `the causes are ranked with the most common first`() {
        val r = FuelTrimAnalysis.analyze(
            run(
                idleStft = 10f, idleLtft = 8f, cruiseStft = 10f, cruiseLtft = 8f,
                bank2 = 1f to 1f, dtcCount = 1,
            ),
        )
        val ranks = r.causes.map { it.rank }
        assertEquals(ranks.sorted(), ranks)
        assertTrue(r.causes.first() == TrimCauseId.WEAK_FUEL || r.causes.first() == TrimCauseId.VACUUM_LEAK)
    }

    // ------------------------------------------------ حالة الحلقة في البنك الثاني

    @Test fun `an open loop second bank blocks the verdict even when its trims sit near zero`() {
        // البنك الثاني في حلقة مفتوحة: تعديله متجمد قرب الصفر ولا يعني «طبيعي»
        val r = FuelTrimAnalysis.analyze(
            run(bank2 = 0f to 0f, fuel = FuelStatus.CLOSED_LOOP, fuel2 = FuelStatus.OPEN_LOAD),
        )
        assertEquals(LoopState.NOT_CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.LOOP_NOT_CLOSED, r.blockReason)
    }

    @Test fun `a cold second bank reports the cold loop reason`() {
        val r = FuelTrimAnalysis.analyze(
            run(bank2 = 0f to 0f, fuel2 = FuelStatus.OPEN_COLD),
        )
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.LOOP_OPEN_COLD, r.blockReason)
    }

    @Test fun `a second bank with a feedback fault blocks the verdict`() {
        val r = FuelTrimAnalysis.analyze(
            run(bank2 = 1f to 1f, fuel2 = FuelStatus.CLOSED_LOOP_FAULT),
        )
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        assertEquals(TrimBlockReason.LOOP_FAULT, r.blockReason)
    }

    @Test fun `a closed second bank keeps the loop closed`() {
        val r = FuelTrimAnalysis.analyze(
            run(bank2 = 1f to 1f, fuel2 = FuelStatus.CLOSED_LOOP),
        )
        assertEquals(LoopState.CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
    }

    @Test fun `a zero second status byte from a single bank car is ignored`() {
        // السيارة أحادية البنك ترجع 0 في البايت الثاني: لا يجوز أن يحجب الحكم
        val r = FuelTrimAnalysis.analyze(run(fuel2 = FuelStatus.OFF))
        assertEquals(LoopState.CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
        assertNull(r.blockReason)
    }

    @Test fun `a zero second status byte is ignored even when bank two trims exist`() {
        val r = FuelTrimAnalysis.analyze(run(bank2 = 2f to 1f, fuel2 = FuelStatus.OFF))
        assertEquals(LoopState.CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
    }

    @Test fun `an invalid second status code is ignored`() {
        val r = FuelTrimAnalysis.analyze(run(bank2 = 1f to 1f, fuel2 = 3))
        assertEquals(LoopState.CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
    }

    @Test fun `a second status without bank two trims in the same sample is ignored`() {
        // لا تعديلات للبنك الثاني في العينة: حالته لا تُعتمد ولو كانت «مفتوحة»
        val r = FuelTrimAnalysis.analyze(run(bank2 = null, fuel2 = FuelStatus.OPEN_LOAD))
        assertEquals(LoopState.CLOSED, r.loopState)
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
    }

    @Test fun `a second status counts when only one bank two trim is present`() {
        val s = sample(stft2 = 0f, ltft2 = null, fuel2 = FuelStatus.OPEN_LOAD)
        val (state, reason) = FuelTrimAnalysis.loopStateOf(listOf(s))
        assertEquals(LoopState.NOT_CLOSED, state)
        assertEquals(TrimBlockReason.LOOP_NOT_CLOSED, reason)
    }

    @Test fun `the second bank status is checked per sample`() {
        // عيّنة واحدة فقط تحمل حالة البنك الثاني مع تعديلاته: تكفي لمنع الحكم
        val ok = sample(stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.CLOSED_LOOP)
        val open = sample(stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.OPEN_LOAD)
        val noTrim = sample(fuel2 = FuelStatus.OPEN_COLD)
        val (state, _) = FuelTrimAnalysis.loopStateOf(listOf(ok, noTrim, open))
        assertEquals(LoopState.NOT_CLOSED, state)
        val (state2, _) = FuelTrimAnalysis.loopStateOf(listOf(ok, noTrim))
        assertEquals(LoopState.CLOSED, state2)
    }

    @Test fun `the first bank still decides when the second bank is unreadable`() {
        val a = FuelTrimAnalysis.loopStateOf(listOf(sample(stft2 = 0f, ltft2 = 0f, fuel2 = null)))
        assertEquals(LoopState.CLOSED, a.first)
        val b = FuelTrimAnalysis.loopStateOf(
            listOf(sample(fuel = FuelStatus.OPEN_COLD, stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.CLOSED_LOOP)),
        )
        assertEquals(LoopState.NOT_CLOSED, b.first)
        assertEquals(TrimBlockReason.LOOP_OPEN_COLD, b.second)
    }

    @Test fun `an open second bank blocks the verdict even when bank one has no status`() {
        // البنك الأول بلا رمز: الحالة تُبنى على الرموز المتاحة فقط، وحلقة البنك الثاني المفتوحة تكفي
        val s = sample(fuel = null, stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.OPEN_LOAD)
        assertEquals(LoopState.NOT_CLOSED, FuelTrimAnalysis.loopStateOf(listOf(s)).first)
    }

    @Test fun `a closed second bank alone does not close the loop when bank one has no status`() {
        val s = sample(fuel = null, stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.CLOSED_LOOP)
        assertEquals(LoopState.UNKNOWN, FuelTrimAnalysis.loopStateOf(listOf(s)).first)
        val r = FuelTrimAnalysis.analyze(run(fuel = null, bank2 = 0f to 0f, fuel2 = FuelStatus.CLOSED_LOOP))
        assertEquals(FuelTrimVerdict.UNCERTAIN, r.verdict)
    }

    @Test fun `a closed second bank with an invalid bank one status stays unknown`() {
        val s = sample(fuel = 3, stft2 = 0f, ltft2 = 0f, fuel2 = FuelStatus.CLOSED_LOOP)
        assertEquals(LoopState.UNKNOWN, FuelTrimAnalysis.loopStateOf(listOf(s)).first)
    }

    @Test fun `a preflight sample with bank two trims and an open second status is not closed`() {
        // نفس شكل عيّنة الفحص التمهيدي: رمزان وتعديل قصير للبنك الثاني فقط
        val s = TrimSample(
            0L, 0f, 90f,
            stftBank2 = 0f,
            fuelStatus = FuelStatus.CLOSED_LOOP,
            fuelStatusBank2 = FuelStatus.OPEN_LOAD,
        )
        assertEquals(LoopState.NOT_CLOSED, FuelTrimAnalysis.loopStateOf(listOf(s)).first)
    }

    // ------------------------------------------- الحد الأدنى يعدّ عيّنات التعديل فقط

    private fun withTrim(n: Int, rpm: Float = 800f) = List(n) { sample(rpm = rpm, stft = 0f, ltft = 0f, t = it * 1000L) }
    private fun noTrim(n: Int, rpm: Float = 800f) = List(n) { sample(rpm = rpm, stft = null, ltft = null, t = it * 1000L) }

    @Test fun samples_without_trim_values_do_not_count_toward_the_minimum() {
        // 12 عيّنة في اللاحم لكن 5 فقط فيها تعديل
        val r = FuelTrimAnalysis.analyze(
            TrimRun(idle = withTrim(5) + noTrim(7), cruise = withTrim(12, 2500f)),
        )
        assertEquals(TrimBlockReason.INSUFFICIENT_SAMPLES, r.blockReason)
        assertEquals(FuelTrimVerdict.BLOCKED, r.verdict)
        // العدّاد المعروض يبقى عدد كل العيّنات
        assertEquals(12, r.idleSamples)
    }

    @Test fun enough_trim_samples_pass_even_with_extra_samples_without_trim() {
        val r = FuelTrimAnalysis.analyze(
            TrimRun(
                idle = withTrim(FuelTrimConfig.MIN_SAMPLES) + noTrim(5),
                cruise = withTrim(FuelTrimConfig.MIN_SAMPLES, 2500f),
            ),
        )
        assertEquals(FuelTrimVerdict.NORMAL, r.verdict)
    }

    @Test fun one_trim_sample_short_of_the_minimum_blocks() {
        val r = FuelTrimAnalysis.analyze(
            TrimRun(
                idle = withTrim(FuelTrimConfig.MIN_SAMPLES - 1) + noTrim(5),
                cruise = withTrim(FuelTrimConfig.MIN_SAMPLES, 2500f),
            ),
        )
        assertEquals(TrimBlockReason.INSUFFICIENT_SAMPLES, r.blockReason)
    }

    @Test fun a_step_with_no_trim_at_all_is_insufficient_when_the_other_step_has_some() {
        val r = FuelTrimAnalysis.analyze(
            TrimRun(idle = noTrim(12), cruise = withTrim(12, 2500f)),
        )
        assertEquals(TrimBlockReason.INSUFFICIENT_SAMPLES, r.blockReason)
    }

    @Test fun a_sample_with_only_a_bank_two_value_counts() {
        val s = sample(stft = null, ltft = null, stft2 = 1f, ltft2 = null)
        assertTrue(FuelTrimAnalysis.hasTrim(s))
        assertEquals(1, FuelTrimAnalysis.trimSampleCount(listOf(s, sample(stft = null, ltft = null))))
    }

    @Test fun no_trim_values_anywhere_still_reports_no_trim_data() {
        val r = FuelTrimAnalysis.analyze(TrimRun(idle = noTrim(12), cruise = noTrim(12, 2500f)))
        assertEquals(FuelTrimVerdict.NOT_APPLICABLE, r.verdict)
        assertEquals(TrimBlockReason.NO_TRIM_DATA, r.blockReason)
    }
}
