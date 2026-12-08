package com.obddoctor.obd

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * معلومات السيارة المستخلصة من رقم الهيكل (VIN).
 * [make] و[country] و[year] تُستخرج بدون إنترنت؛ [model] و[engine] وغيرها تأتي من الفك الأونلاين (إن توفّر).
 */
data class CarInfo(
    val vin: String,
    val make: String? = null,
    val country: String? = null,
    val year: Int? = null,
    val model: String? = null,
    val engine: String? = null,
    val fuel: String? = null,
    val body: String? = null,
    val online: Boolean = false,
) {
    /** نص مختصر للعرض: «Toyota Camry 2018». */
    val title: String
        get() = listOfNotNull(make, model, year?.toString()).joinToString(" ").ifBlank { vin }
}

object VinDecoder {

    /** جدولا الشركات الموسّعان يُنشران معاً بإسناد واحد كي لا يرى القارئ أحدهما محمّلاً دون الآخر. */
    private class Tables(val extra: Map<String, String>, val extra2: Map<String, String>)

    /** جدول WMI موسّع محمّل من assets/vin/wmi.tsv (code ⇥ make). الجدول المكتوب يدوياً أدناه له الأولوية. */
    @Volatile private var tables = Tables(emptyMap(), emptyMap())
    @Volatile private var loaded = false

    /** يحمّل جدول الشركات الموسّع مرة واحدة (من خيط خلفي). عند الفشل يبقى الجدول المدمج يعمل. */
    fun init(context: Context) = load { path -> context.assets.open(path) }

    /** نفس [init] لكن مصدر الملفات مفتوح (للاختبارات على JVM بدون أندرويد). */
    @Synchronized
    fun load(open: (String) -> InputStream) {
        if (loaded) return
        runCatching {
            val m = HashMap<String, String>(2048)
            open("vin/wmi.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { l ->
                    val c = l.split('\t')
                    if (c.size >= 2 && c[0].length == 3 && c[1].isNotBlank()) m[c[0]] = c[1].trim()
                }
            }
            // احتياط من خانتين: فقط حين تتفق كل الرموز بنفس البادئة على شركة واحدة
            val all = m + WMI3
            val two = HashMap<String, String>()
            all.entries.groupBy { it.key.substring(0, 2) }.forEach { (k, v) ->
                val makes = v.map { it.value.lowercase() }.toSet()
                if (makes.size == 1) two[k] = v.first().value
            }
            tables = Tables(m, two)
        }
        loaded = true
    }

    /** للاختبارات فقط: يعيد الكائن إلى حالته قبل التحميل (الجدول المدمج فقط). */
    @Synchronized
    internal fun resetForTesting() {
        tables = Tables(emptyMap(), emptyMap())
        loaded = false
    }

    /** عدد الرموز المعروفة للشركات. */
    val wmiCount: Int get() = (tables.extra.keys + WMI3.keys).size

    /** يتحقق من الشكل فقط (17 خانة بدون I/O/Q). لا يفرض رقم التحقق لأن غير الأمريكية لا تلتزم به. */
    fun isValid(vin: String): Boolean =
        vin.length == 17 && vin.all { it in "ABCDEFGHJKLMNPRSTUVWXYZ0123456789" }

    /** فك بدون إنترنت: الشركة المصنّعة (من WMI) والدولة وسنة الموديل. */
    fun decodeOffline(vin: String): CarInfo {
        val v = vin.uppercase()
        return CarInfo(
            vin = v,
            make = makeOf(v),
            country = countryOf(v),
            year = yearOf(v),
        )
    }

    /**
     * فك أونلاين عبر NHTSA vPIC (مجاني بدون مفتاح). يعطي الموديل والمحرك بدقة عالية للسيارات
     * الأمريكية/الكورية/اليابانية المصدّرة لأمريكا، ونتيجة أضعف للسيارات الخليجية/الأوروبية.
     * أي فشل (لا إنترنت، رد غير مفهوم) يرجع [base] كما هو.
     */
    suspend fun decodeOnline(base: CarInfo): CarInfo = withContext(Dispatchers.IO) {
        try {
            if (!isValid(base.vin)) return@withContext base
            val url = URL("https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/${base.vin}?format=json")
            val c = url.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false   // الخدمة ترد مباشرة؛ لا نتبع تحويلاً إلى جهة أخرى
                c.connectTimeout = 6000
                c.readTimeout = 8000
                if (c.responseCode != 200) return@withContext base
                // قراءة بسقف: لا نحمّل ردّاً ضخماً في الذاكرة ثم نفحص طوله
                val body = c.inputStream.bufferedReader().use { r ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    while (true) {
                        val n = r.read(buf)
                        if (n < 0) break
                        sb.append(buf, 0, n)
                        if (sb.length > 200_000) return@withContext base
                    }
                    sb.toString()
                }
                val r = JSONObject(body).getJSONArray("Results").getJSONObject(0)
                fun f(k: String): String? = r.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" }
                val make = f("Make")?.toTitle() ?: base.make
                val model = f("Model")
                val year = f("ModelYear")?.toIntOrNull() ?: base.year
                // بدون موديل = الفك فشل فعلياً: لا نعرض بيانات ناقصة على أنها أونلاين
                if (model == null) return@withContext base
                val disp = f("DisplacementL")?.toDoubleOrNull()?.let { String.format(java.util.Locale.US, "%.1fL", it) }
                val cyl = f("EngineCylinders")?.let { "${it}cyl" }
                val engine = listOfNotNull(disp, cyl, f("EngineModel")).joinToString(" ").ifBlank { null }
                base.copy(
                    make = make,
                    model = model,
                    year = year,
                    engine = engine,
                    fuel = f("FuelTypePrimary"),
                    body = f("BodyClass"),
                    country = f("PlantCountry")?.toTitle() ?: base.country,
                    online = true,
                )
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            base
        }
    }

    private fun String.toTitle(): String =
        lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    // ------------------------------------------------------------ سنة الموديل

    /**
     * الخانة 10 ترمز للسنة بدورة 30 سنة. نفك الالتباس بين 1980-2009 و2010-2039 عبر الخانة 7
     * (أمريكا الشمالية: حرف = 2010+، رقم = قبلها). لغير ذلك نفترض 2010+ لأن السيارات
     * المتصلة بـ OBD-II الحديثة غالباً بعد 2001، ونختار الأقرب للحاضر.
     */
    private fun yearOf(v: String): Int? {
        val code = v[9]
        val cycle = "ABCDEFGHJKLMNPRSTVWXY123456789"
        val idx = cycle.indexOf(code)
        if (idx < 0) return null
        val older = 1980 + idx
        val newer = 2010 + idx
        val northAmerica = v[0] in "12345"
        val year = if (northAmerica && v[6] in '0'..'9') older else newer
        // 2001-2009 (أرقام 1..9) مقابل 2031-2039: نرفض ما بعد السنة الحالية + 2
        val current = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        return if (year <= current + 2) year else year - 30
    }

    // ----------------------------------------------------------------- الدولة

    private fun countryOf(v: String): String? {
        val a = v[0]
        val b = v[1]
        return when (a) {
            '1', '4', '5' -> "USA"
            '2' -> "Canada"
            '3' -> if (b in 'A'..'W') "Mexico" else null
            '6' -> "Australia"
            '9' -> "Brazil"
            'J' -> "Japan"
            'K' -> if (b in 'L'..'R') "South Korea" else null
            'L' -> "China"
            'M' -> if (b in 'A'..'E') "India" else if (b in 'M'..'M') "India" else "Southeast Asia"
            'N' -> if (b in 'A'..'E') "Iran" else if (b in 'F'..'G') "Pakistan" else if (b in 'L'..'R') "Turkey" else null
            'A' -> if (b in 'A'..'H') "South Africa" else null
            'S' -> if (b in 'A'..'M') "United Kingdom" else if (b in 'N'..'T') "Germany" else null
            'T' -> if (b in 'A'..'H') "Switzerland" else if (b in 'J'..'P') "Czechia / Slovakia" else "Europe"
            'V' -> if (b in 'F'..'R') "France" else if (b in 'S'..'W') "Spain" else "Europe"
            'W' -> "Germany"
            'Y' -> if (b in 'S'..'W') "Sweden" else null
            'Z' -> if (b in 'A'..'R') "Italy" else null
            else -> null
        }
    }

    // ------------------------------------------------- الشركة المصنّعة (WMI)

    /** أول 3 خانات (WMI) ← الشركة. جدول مختار للماركات الشائعة عندنا؛ الباقي يتكمّل من الفك الأونلاين. */
    private val WMI3 = mapOf(
        "JTD" to "Toyota", "JTE" to "Toyota", "JTM" to "Toyota", "JTH" to "Lexus", "JTJ" to "Lexus",
        "JTN" to "Toyota", "JT2" to "Toyota", "JT3" to "Toyota", "JT4" to "Toyota", "JT6" to "Lexus",
        "4T1" to "Toyota", "4T3" to "Toyota", "5TD" to "Toyota", "5TF" to "Toyota", "2T1" to "Toyota",
        "2T2" to "Lexus", "5TE" to "Toyota", "5TB" to "Toyota", "3TM" to "Toyota", "3TY" to "Toyota",
        "JHM" to "Honda", "1HG" to "Honda", "2HG" to "Honda", "5J6" to "Honda", "5FN" to "Honda",
        "19X" to "Honda", "SHH" to "Honda", "JH4" to "Acura", "19U" to "Acura", "5J8" to "Acura",
        "JN1" to "Nissan", "JN8" to "Nissan", "JNK" to "Infiniti", "JNR" to "Infiniti", "1N4" to "Nissan",
        "1N6" to "Nissan", "3N1" to "Nissan", "5N1" to "Nissan", "JN6" to "Nissan", "JNX" to "Infiniti",
        "KMH" to "Hyundai", "5NP" to "Hyundai", "5NM" to "Hyundai", "KM8" to "Hyundai", "MAL" to "Hyundai",
        "TMA" to "Hyundai", "NLH" to "Hyundai", "KNA" to "Kia", "KND" to "Kia", "KNM" to "Kia",
        "5XY" to "Kia", "5XX" to "Kia", "U5Y" to "Kia", "TRU" to "Audi", "KNH" to "Kia",
        "KMT" to "Genesis", "KMU" to "Genesis", "KPT" to "SsangYong", "KPA" to "SsangYong",
        "JM1" to "Mazda", "JM3" to "Mazda", "JMZ" to "Mazda", "3MZ" to "Mazda", "4F2" to "Mazda",
        "JF1" to "Subaru", "JF2" to "Subaru", "4S3" to "Subaru", "4S4" to "Subaru",
        "JS3" to "Suzuki", "JS2" to "Suzuki", "TSM" to "Suzuki", "MA3" to "Suzuki",
        "JA3" to "Mitsubishi", "JA4" to "Mitsubishi", "4A3" to "Mitsubishi", "4A4" to "Mitsubishi", "JMB" to "Mitsubishi",
        "1G1" to "Chevrolet", "1GC" to "Chevrolet", "1G6" to "Cadillac", "1GY" to "Cadillac", "1GT" to "GMC",
        "1G4" to "Buick", "2G1" to "Chevrolet", "3G1" to "Chevrolet", "KL1" to "Chevrolet", "KL4" to "Buick",
        "1GK" to "GMC", "1GN" to "Chevrolet", "2GN" to "Chevrolet", "3GN" to "Chevrolet", "3GC" to "Chevrolet",
        "1FA" to "Ford", "1FB" to "Ford", "1FC" to "Ford", "1FD" to "Ford", "1FM" to "Ford", "1FT" to "Ford",
        "1ZV" to "Ford", "2FM" to "Ford", "2FT" to "Ford", "3FA" to "Ford", "3FM" to "Ford", "3FT" to "Ford",
        "WF0" to "Ford", "NM0" to "Ford", "1LN" to "Lincoln", "5LM" to "Lincoln", "2LM" to "Lincoln",
        "1C3" to "Chrysler", "1C4" to "Chrysler", "1C6" to "Ram", "1D7" to "Dodge", "2C3" to "Chrysler",
        "2C4" to "Chrysler", "3C4" to "Chrysler", "3C6" to "Ram", "1B3" to "Dodge", "2B3" to "Dodge",
        "1J4" to "Jeep", "1J8" to "Jeep", "ZAR" to "Alfa Romeo", "ZFA" to "Fiat", "ZFF" to "Ferrari",
        "WBA" to "BMW", "WBS" to "BMW M", "WBY" to "BMW", "5UX" to "BMW", "4US" to "BMW", "5YM" to "BMW",
        "WDB" to "Mercedes-Benz", "WDC" to "Mercedes-Benz", "WDD" to "Mercedes-Benz", "WDF" to "Mercedes-Benz",
        "W1K" to "Mercedes-Benz", "W1N" to "Mercedes-Benz", "W1V" to "Mercedes-Benz", "4JG" to "Mercedes-Benz", "55S" to "Mercedes-Benz",
        "WAU" to "Audi", "WUA" to "Audi", "WA1" to "Audi",
        "WVW" to "Volkswagen", "WVG" to "Volkswagen", "WV1" to "Volkswagen", "WV2" to "Volkswagen", "1VW" to "Volkswagen",
        "3VW" to "Volkswagen", "9BW" to "Volkswagen", "WP0" to "Porsche", "WP1" to "Porsche",
        "TMB" to "Skoda", "VSS" to "SEAT", "WOL" to "Opel", "W0L" to "Opel", "W0V" to "Opel",
        "VF1" to "Renault", "VF3" to "Peugeot", "VF7" to "Citroën", "VR1" to "DS",
        "SAL" to "Land Rover", "SAJ" to "Jaguar", "SAR" to "Rover", "SCC" to "Lotus", "SCB" to "Bentley",
        "SCA" to "Rolls-Royce", "SAH" to "Honda", "YV1" to "Volvo", "YV4" to "Volvo", "LVY" to "Volvo",
        "LFV" to "Volkswagen", "LSV" to "Volkswagen", "LHG" to "Honda", "LJD" to "Kia",
        "LGB" to "Dongfeng", "LDC" to "Dongfeng", "LZW" to "Wuling", "LS5" to "Changan", "LS4" to "Changan",
        "LVV" to "Chery", "LNB" to "BAIC", "LGX" to "BYD", "LC0" to "BYD", "LB3" to "Geely", "L6T" to "Geely",
        "LMG" to "GAC", "LGW" to "Great Wall", "LUC" to "Honda", "LSG" to "Chevrolet", "LGJ" to "Dongfeng",
        "LTV" to "Toyota", "LVS" to "Ford", "LE4" to "Beijing Benz", "LJ1" to "JAC", "LKL" to "Higer",
        "MRH" to "Honda", "MR0" to "Toyota", "MMB" to "Mitsubishi", "MHF" to "Toyota", "MNB" to "Ford",
        "5YJ" to "Tesla", "7SA" to "Tesla", "LRW" to "Tesla", "SFZ" to "Tesla",
        "6T1" to "Toyota", "6FP" to "Ford", "6G1" to "Holden", "6H8" to "Holden",
        "9BG" to "Chevrolet", "9BD" to "Fiat", "93H" to "Honda", "93Y" to "Renault",
        "MAT" to "Tata", "MA1" to "Mahindra", "MBH" to "Suzuki", "MB8" to "Suzuki", "NMT" to "Toyota", "NLA" to "Honda",
        "VNK" to "Toyota", "TW1" to "Toyota", "SJN" to "Nissan", "SB1" to "Toyota", "ZHW" to "Lamborghini", "ZAM" to "Maserati",
    )

    /** أول خانتين كاحتياطي حين لا يوجد WMI من 3 خانات في الجدول. */
    private val WMI2 = mapOf(
        "JT" to "Toyota", "JH" to "Honda", "JN" to "Nissan", "JM" to "Mazda", "JF" to "Subaru",
        "JS" to "Suzuki", "KM" to "Hyundai", "KN" to "Kia", "WB" to "BMW", "WD" to "Mercedes-Benz",
        "WA" to "Audi", "WV" to "Volkswagen", "WP" to "Porsche", "VF" to "Renault / Peugeot / Citroën",
        "YV" to "Volvo", "SA" to "Jaguar / Land Rover", "ZF" to "Fiat / Ferrari",
    )

    private fun makeOf(v: String): String? {
        val t = tables
        return WMI3[v.substring(0, 3)] ?: t.extra[v.substring(0, 3)] ?: WMI2[v.substring(0, 2)] ?: t.extra2[v.substring(0, 2)]
    }
}
