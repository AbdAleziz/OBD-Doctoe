package com.obddoctor.ui

import android.content.Context
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.ChecklistTemplate
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.JobStatus
import com.obddoctor.data.VehicleStore
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Readiness
import com.obddoctor.obd.ReadinessState
import com.obddoctor.obd.Severity
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.report.BeforeAfter
import com.obddoctor.report.RepairReportData
import com.obddoctor.report.ReportCode
import com.obddoctor.report.ReportData
import com.obddoctor.report.ReportJob
import com.obddoctor.report.ReportWorkshop
import com.obddoctor.report.compareRepair
import java.util.Locale

private fun sev(severity: Severity?): String = when (severity) {
    Severity.HIGH -> "H"
    Severity.LOW -> "L"
    else -> "M"
}

/** يجمع نتائج الفحص الحالية في بيانات جاهزة للطباعة أو المشاركة. */
fun buildReportData(context: Context, vm: ObdViewModel): ReportData {
    val car = vm.car.value
    val faults = vm.faults.value
    val diag = vm.diag.value
    val prefs = vm.settings.value.units

    fun t(res: Int): String = context.getString(res)

    val details = ArrayList<Pair<String, String>>()
    car?.let {
        it.make?.let { m -> details += t(R.string.rep_make) to m }
        it.model?.let { m -> details += t(R.string.rep_model) to m }
        it.year?.let { y -> details += t(R.string.rep_year) to y.toString() }
        it.engine?.let { e -> details += t(R.string.rep_engine) to e }
        it.country?.let { c -> details += t(R.string.rep_country) to c }
        it.fuel?.let { f -> details += t(R.string.rep_fuel) to f }
    }
    vm.protocolName.value?.let { details += t(R.string.rep_protocol) to it }
    details += t(R.string.rep_ecu) to vm.ecu.value.address

    val codes = ArrayList<ReportCode>()
    faults.items.forEach { f ->
        val info = DtcDb.find(f.code)
        codes += ReportCode(
            code = f.code,
            title = info?.title ?: "",
            severity = sev(info?.severity),
            advice = info?.advice ?: "",
        )
    }
    faults.permanent?.forEach { code ->
        val info = DtcDb.find(code)
        codes += ReportCode(
            code = code,
            title = (info?.title ?: "") + " " + t(R.string.rep_permanent),
            severity = sev(info?.severity),
            advice = info?.advice ?: "",
        )
    }

    val ready = diag.done && !diag.error
    // قراءة الأعطال لم تتم أو فشلت: FaultUi() الافتراضي فيه mil=false وقائمة فارغة، فلا نعرضهما كحقيقة
    val codesRead = faults.done && !faults.error
    // قاعدة «جاهز للفحص» في مكان واحد: [Readiness.evaluate] (نفس الدالة التي
    // تستخدمها شاشة الجاهزية)، فتبقى الدلالة واحدة في كل مكان.
    val readiness = Readiness.evaluate(
        known = ready,
        readiness = if (ready) diag.readiness else emptyList(),
        mil = diag.mil,
        dtcCount = diag.dtcCount,
    )
    val inspection = when {
        !ready -> t(R.string.report_na)
        readiness.state == ReadinessState.READY -> t(R.string.diag_insp_ready)
        else -> t(R.string.diag_insp_not_ready)
    }

    val freeze = diag.freeze.map { (p, v) ->
        context.getString(p.labelRes) to String.format(
            Locale.US, "%.1f %s",
            displayValue(p, v, prefs) ?: v, displayUnit(p, prefs),
        ).trim()
    }

    // الورشة: ترويسة التقرير. الزبون وأمر العمل: من ملف السيارة المتصلة (إن كان مسجّلاً بزبون)
    val ws = vm.workshop.value
    val workshop = ReportWorkshop(
        name = ws.name,
        phone = ws.phone,
        address = ws.address,
        logoPath = vm.workshopLogoFile()?.absolutePath,
    ).takeIf { it.isPresent }
    val vin = car?.vin ?: diag.vin ?: ""
    val profile = vm.vehicles.value.firstOrNull {
        vin.isNotBlank() && VehicleStore.normalize(it.vin) == VehicleStore.normalize(vin)
    }
    val job = profile?.takeIf { it.hasJob }?.let {
        ReportJob(
            customerName = it.customerName,
            customerPhone = it.customerPhone,
            status = if (it.jobStatus == JobStatus.NONE) "" else context.getString(it.jobStatus.labelRes()),
            techNotes = it.techNotes,
            workDone = it.workDone,
        )
    }

    return ReportData(
        workshop = workshop,
        job = job,
        carTitle = car?.title ?: "",
        vin = car?.vin ?: diag.vin ?: "",
        details = details,
        inspection = inspection,
        // لمبة المحرك: من قراءة الأعطال إن تمت، وإلا من حالة الفحص (0101) إن توفرت
        mil = if (codesRead) faults.mil else diag.mil,
        milKnown = codesRead || ready,
        codesRead = codesRead,
        dtcCount = if (diag.done && !diag.error) diag.dtcCount else null,
        codes = codes,
        readiness = if (ready) diag.readiness else emptyList(),
        freeze = freeze,
        freezeCode = diag.freezeDtc.orEmpty(),
        counters = if (ready) diag.counters.orEmpty() else emptyList(),
        // أحدث تحليل تعديل الوقود محفوظ لهذه السيارة (إن وُجد)
        fuelTrim = vin.takeIf { it.isNotBlank() }?.let { vm.latestFuelTrim(it) },
    )
}

/**
 * يجمع بيانات تقرير «قبل / بعد الإصلاح» من الحالة الحالية للتطبيق:
 * السيارة والزبون والورشة، وأحدث قائمة فحص، وأحدث اختبار بطارية.
 */
fun buildRepairReportData(
    context: Context,
    vm: ObdViewModel,
    before: FaultSnapshot,
    after: FaultSnapshot,
): RepairReportData {
    val car = vm.car.value
    val vin = before.vin.ifBlank { after.vin }
    val profile = vm.vehicles.value.firstOrNull { it.vin.equals(vin, ignoreCase = true) }

    val details = ArrayList<Pair<String, String>>()
    car?.make?.let { details += context.getString(R.string.rep_make) to it }
    car?.model?.let { details += context.getString(R.string.rep_model) to it }
    car?.year?.let { details += context.getString(R.string.rep_year) to it.toString() }
    if (vin.isNotBlank()) details += context.getString(R.string.rep_vin) to vin
    profile?.plate?.takeIf { it.isNotBlank() }?.let { details += context.getString(R.string.job_plate) to it }
    profile?.mileageKm?.takeIf { it > 0L }?.let {
        details += context.getString(R.string.job_mileage) to it.toString()
    }
    if (before.carTitle.isNotBlank() && before.carTitle != car?.title) {
        details += context.getString(R.string.rep2_car_title) to before.carTitle
    }

    val ws = vm.workshop.value
    val workshop = ReportWorkshop(
        name = ws.name,
        phone = ws.phone,
        address = ws.address,
        logoPath = vm.workshopLogoFile()?.absolutePath,
    ).takeIf { it.isPresent }

    val job = profile?.takeIf { it.hasJob }?.let {
        ReportJob(
            customerName = it.customerName,
            customerPhone = it.customerPhone,
            status = if (it.jobStatus == JobStatus.NONE) "" else context.getString(it.jobStatus.labelRes()),
            techNotes = it.techNotes,
            workDone = it.workDone,
        )
    }

    val run = vm.latestChecklist(vin, ChecklistTemplate.POST_REPAIR)
        ?: vm.latestChecklist(vin, ChecklistTemplate.PRE_SALE)
    val items = run?.let { vm.checklistItems(it.template) } ?: emptyList()
    val battery = vm.batteryFor(vin).firstOrNull()
    // مقارنة القياسات الموسومة (قبل / بعد): بلا قياسين موسومين لا مقارنة
    val trimCompare = BeforeAfter.trimCompareFor(vm.fuelTrimFor(vin), before, after)
    val batteryCompare = BeforeAfter.batteryCompareFor(vm.batteryFor(vin), before, after)

    return RepairReportData(
        before = before,
        after = after,
        comparison = compareRepair(before, after),
        vehicle = details,
        workshop = workshop,
        job = job,
        checklist = run,
        checklistItems = items,
        battery = battery,
        fuelTrim = vin.takeIf { it.isNotBlank() }?.let { vm.latestFuelTrim(it) },
        trimCompare = trimCompare,
        batteryCompare = batteryCompare,
        techName = ws.techName,
    )
}
