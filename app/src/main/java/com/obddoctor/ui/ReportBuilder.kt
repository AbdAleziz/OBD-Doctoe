package com.obddoctor.ui

import android.content.Context
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Severity
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.report.ReportCode
import com.obddoctor.report.ReportData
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
    val inspection = when {
        !ready -> t(R.string.report_na)
        !diag.mil && diag.dtcCount == 0 && diag.monitorsComplete -> t(R.string.diag_insp_ready)
        else -> t(R.string.diag_insp_not_ready)
    }

    val freeze = diag.freeze.map { (p, v) ->
        context.getString(p.labelRes) to String.format(
            Locale.US, "%.1f %s",
            displayValue(p, v, prefs) ?: v, displayUnit(p, prefs),
        ).trim()
    }

    return ReportData(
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
        counters = if (ready) diag.counters.orEmpty() else emptyList(),
    )
}
