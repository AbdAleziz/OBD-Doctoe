package com.obddoctor

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obddoctor.alerts.AlertEngine
import com.obddoctor.alerts.AlertEvent
import com.obddoctor.obd.Ble
import com.obddoctor.obd.BleDevice
import com.obddoctor.obd.BleScanner
import com.obddoctor.obd.CarInfo
import com.obddoctor.obd.Dimension
import com.obddoctor.obd.FuelCalc
import com.obddoctor.obd.FuelType
import com.obddoctor.obd.Thresholds
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.obd.UnitSet
import com.obddoctor.obd.DashItem
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.DeviceUnresponsiveException
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Ecu
import com.obddoctor.obd.Elm327
import com.obddoctor.obd.Pid
import com.obddoctor.obd.VinDecoder
import com.obddoctor.data.FaultCode
import com.obddoctor.data.FaultLogStore
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.LogCsv
import com.obddoctor.data.LogSample
import com.obddoctor.data.LogSession
import com.obddoctor.data.SessionRecorder
import com.obddoctor.data.SessionStore
import com.obddoctor.data.SnapshotKind
import com.obddoctor.data.VehicleProfile
import com.obddoctor.data.VehicleStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.UUID
import kotlin.math.sin

sealed interface Conn {
    data object Idle : Conn
    data object Connecting : Conn
    data class Connected(val name: String) : Conn
    data class Failed(val message: String) : Conn
}

/** حالة حساس واحد: قراءة صالحة، أو غير مدعوم في هذه الوحدة، أو مدعوم لكن آخر ردود غير صالحة. */
enum class PidState { OK, UNSUPPORTED, INVALID }

data class Paired(val name: String, val address: String)
data class Fault(val code: String, val pending: Boolean)

/** حالة التسجيل الحي: هل التسجيل جارٍ؟ وكم عيّنة سُجّلت؟ وبأي حساسات؟ */
data class RecordingState(
    val active: Boolean = false,
    val samples: Int = 0,
    val startedAt: Long = 0L,
    val pids: List<Pid> = emptyList(),
)

data class FaultUi(
    val loading: Boolean = false,
    val done: Boolean = false,
    /** تعذّرت القراءة: لا نعرض «لا أعطال» لأن الفشل ليس تأكيداً بخلو السيارة من الأعطال. */
    val error: Boolean = false,
    /** الوحدة لم تقبل أمر المسح. */
    val clearFailed: Boolean = false,
    val mil: Boolean = false,
    val items: List<Fault> = emptyList(),
    /** أكواد دائمة (وضع 0A)؛ null = السيارة لا تدعمه (تظهر NA). */
    val permanent: List<String>? = null,
)

data class DiagUi(
    val loading: Boolean = false,
    val done: Boolean = false,
    /** تعذّرت قراءة حالة الوحدة (0101): لا نعرض لمبة/عدد أكواد افتراضية. */
    val error: Boolean = false,
    val mil: Boolean = false,
    val dtcCount: Int = 0,
    val monitorsComplete: Boolean = false,
    val monitorsIncomplete: Boolean = false,
    /** معرّفات نصوص المراقبات (من الموارد) مع حالة كل منها. */
    val readiness: List<Pair<Int, Int>> = emptyList(),
    val freeze: Map<Pid, Float> = emptyMap(),
    val voltage: Float? = null,
    val vin: String? = null,
    /** جاهزية دورة القيادة الحالية (0141)؛ null = غير متاح. */
    val thisCycle: List<Pair<Int, Int>>? = null,
    /** نتائج الوضع 06؛ null = السيارة لا تدعمه. */
    val tests: List<Elm327.MonitorTest>? = null,
    /** عدّادات الأداء (09 08)؛ null = غير متاحة. */
    val counters: List<Pair<Int, Int>>? = null,
    /** بيانات التشغيل من الوضع 01. */
    val opData: Map<Pid, Float> = emptyMap(),
    /** عدد اختبارات الخدمة المدعومة في الوضع 08 (للعرض فقط، لا تُنفَّذ)؛ null = غير متاح. */
    val serviceCount: Int? = null,
)

data class Settings(
    val demo: Boolean = false,
    /** تفضيلات الوحدات لكل بُعد (سرعة، حرارة، ضغط، استهلاك، حجم). */
    val units: UnitPrefs = UnitPrefs(),
    /** حدود التنبيه التي يختارها المستخدم بدل الحدود الثابتة. */
    val thresholds: Thresholds = Thresholds(),
    /** تفعيل التنبيهات (نبرات واهتزاز) عند تجاوز الحدود. */
    val alertsEnabled: Boolean = true,
    val alertSound: Boolean = true,
    val alertVibrate: Boolean = true,
    val wifiHost: String = "192.168.0.10",
    val wifiPort: String = "35000",
)

class ObdViewModel(app: Application) : AndroidViewModel(app) {
    private companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private var elm: Elm327? = null
    private var liveJob: Job? = null
    private var connectJob: Job? = null

    /**
     * مورد فُتح أثناء محاولة اتصال واحدة (مقبس بلوتوث أو واي فاي) مع إجراء إغلاقه.
     *
     * الإلغاء لا يقطع استدعاء connect() المحجوب على خيط IO، فنحفظ إجراء الإغلاق
     * ونستدعيه عند الإلغاء حتى لا يبقى المقبس معلّقاً بلا صاحب.
     *
     * لكل محاولة حاويتها الخاصة: فإلغاء محاولة قديمة لا يُغلق مقبس محاولة لاحقة.
     */
    private class Pending {
        @Volatile
        var close: (() -> Unit)? = null

        /** يسجّل مورداً يجب إغلاقه إن أُلغيت المحاولة. */
        fun track(close: () -> Unit) {
            this.close = close
        }

        /** المورد صار ملك محرك OBD فلم يعد إغلاقه من شأن الإلغاء. */
        fun release() {
            close = null
        }

        /** يغلق المورد المعلّق (إن وُجد) ويصفّره. */
        fun closeNow() {
            val c = close
            close = null
            runCatching { c?.invoke() }
        }
    }

    /** حاوية المحاولة الجارية: نحتفظ بها لنُغلق مقبسها عند الإلغاء من الواجهة. */
    @Volatile
    private var pending: Pending? = null

    /**
     * نص من الموارد بلغة التطبيق المختارة (LocalePrefs) لا بلغة النظام: سياق الـ Application لا يمرّ بـ
     * attachBaseContext في MainActivity، فكانت رسائل الاتصال تخرج بلغة النظام حتى لو اختار المستخدم غيرها.
     */
    private fun str(id: Int): String {
        val app = getApplication<Application>()
        val tag = LocalePrefs.saved(app)
        if (tag.isNullOrBlank()) return app.getString(id)
        val cfg = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return app.createConfigurationContext(cfg).getString(id)
    }

    val conn = MutableStateFlow<Conn>(Conn.Idle)
    val paired = MutableStateFlow<List<Paired>>(emptyList())
    val live = MutableStateFlow<Map<Pid, Float>>(emptyMap())
    val available = MutableStateFlow<Map<Pid, PidState>>(emptyMap())
    val rawHex = MutableStateFlow<Map<Pid, String>>(emptyMap())
    val faults = MutableStateFlow(FaultUi())
    val diag = MutableStateFlow(DiagUi())
    val ecu = MutableStateFlow(Ecu.ENGINE)

    /** التنبيهات التي أُطلقت مؤخراً (آخر 20 حدثاً). */
    val alerts = MutableStateFlow<List<AlertEvent>>(emptyList())

    /** أجهزة BLE المكتشفة أثناء البحث. */
    val bleDevices = MutableStateFlow<List<BleDevice>>(emptyList())

    /** هل البحث عن أجهزة BLE جارٍ؟ */
    val bleScanning = MutableStateFlow(false)

    /** السيارة المتصل بها (من VIN)؛ null = لم تُقرأ بعد أو السيارة لا تعطي VIN. */
    val car = MutableStateFlow<CarInfo?>(null)
    /** اسم بروتوكول OBD الذي اكتشفه الجهاز تلقائياً. */
    val protocolName = MutableStateFlow<String?>(null)
    /** عدد الحساسات التي أعلنت السيارة دعمها (كل الأوضاع المعروفة لا الأوضاع التي يعرضها التطبيق فقط). */
    val supportedCount = MutableStateFlow<Int?>(null)

    private val prefs by lazy { getApplication<Application>().getSharedPreferences("dash", 0) }

    /** الإعدادات: تُحفظ في ذاكرة التطبيق فتبقى بين مرات التشغيل. */
    val settings = MutableStateFlow(
        Settings(
            units = UnitPrefs.decode(prefs.getString("units", null)) ?: UnitPrefs(),
            thresholds = Thresholds.decode(prefs.getString("thresholds", null)) ?: Thresholds(),
            alertsEnabled = prefs.getBoolean("alerts_on", true),
            alertSound = prefs.getBoolean("alert_sound", true),
            alertVibrate = prefs.getBoolean("alert_vibrate", true),
            wifiHost = prefs.getString("wifi_host", null) ?: "192.168.0.10",
            wifiPort = prefs.getString("wifi_port", null) ?: "35000",
        )
    )

    // ------------------------------------------- التسجيل وسجل الأعطال وملفات السيارات

    private val sessionStore: SessionStore by lazy { SessionStore(File(getApplication<Application>().filesDir, "sessions")) }
    private val faultLogStore: FaultLogStore by lazy { FaultLogStore(File(getApplication<Application>().filesDir, "faults.json")) }
    private val vehicleStore: VehicleStore by lazy { VehicleStore(File(getApplication<Application>().filesDir, "vehicles.json")) }
    private val recorder: SessionRecorder by lazy { SessionRecorder(sessionStore) }

    /** جلسات التسجيل المحفوظة (الأحدث أولاً). */
    val sessions = MutableStateFlow<List<LogSession>>(emptyList())
    /** لقطات الأعطال المحفوظة (الأحدث أولاً). */
    val faultLog = MutableStateFlow<List<FaultSnapshot>>(emptyList())
    /** ملفات السيارات المعروفة (من رقم الهيكل). */
    val vehicles = MutableStateFlow<List<VehicleProfile>>(emptyList())
    /** حالة التسجيل الحي. */
    val recording = MutableStateFlow(RecordingState())
    /** آخر عيّنات التسجيل لرسم المخطط الحي. */
    val liveChart = MutableStateFlow<List<LogSample>>(emptyList())

    /** عناصر شاشة الحالة بالترتيب الذي اختاره المستخدم (محفوظة بين مرات التشغيل). */
    val dash = MutableStateFlow(
        runCatching { DashLayout.decode(prefs.getString("layout", null)) }.getOrNull() ?: DashLayout.DEFAULT,
    )

    fun setDash(items: List<DashItem>) {
        dash.value = items
        runCatching { prefs.edit().putString("layout", DashLayout.encode(items)).apply() }
        saveVehicleSetting { it.copy(dashLayout = DashLayout.encode(items)) }
    }

    fun resetDash() = setDash(DashLayout.DEFAULT)

    /** الحساسات التي اختارها المستخدم لشاشة الحساسات (محفوظة بين مرات التشغيل). */
    val sensorSel = MutableStateFlow(
        runCatching {
            prefs.getString("sensors", null)?.split(',')
                ?.mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }
                ?.distinct()
        }.getOrNull() ?: listOf(
            Pid.RPM, Pid.SPEED, Pid.COOLANT, Pid.LOAD, Pid.THROTTLE, Pid.INTAKE_TEMP, Pid.MAF, Pid.VOLTS,
        ),
    )

    fun toggleSensor(p: Pid) {
        val cur = sensorSel.value
        val next = if (p in cur) cur - p else cur + p
        sensorSel.value = next
        runCatching { prefs.edit().putString("sensors", next.joinToString(",") { it.name }).apply() }
        saveVehicleSetting { it.copy(sensors = next.joinToString(",") { it.name }) }
    }

    // ------------------------------------------------------------------ بلوتوث

    @SuppressLint("MissingPermission")
    fun loadPaired() {
        val bm = getApplication<Application>().getSystemService(BluetoothManager::class.java)
        paired.value = try {
            bm?.adapter?.bondedDevices?.map { Paired(it.name ?: it.address, it.address) }.orEmpty()
                .sortedBy { it.name }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connectBluetooth(p: Paired) = connect(p.name, "bt_" + p.address) { proto, pend ->
        val adapter = getApplication<Application>().getSystemService(BluetoothManager::class.java).adapter
        // التطبيق لا يبدأ بحثاً عن أجهزة أصلاً، وcancelDiscovery() تتطلب صلاحية BLUETOOTH_SCAN على
        // أندرويد 12+ (غير مطلوبة هنا)، فنتجاهل الاستثناء بدل أن يفشل الاتصال كله.
        runCatching { adapter.cancelDiscovery() }
        val device = adapter.getRemoteDevice(p.address)
        var socket = device.createRfcommSocketToServiceRecord(SPP)
        // نتابع المقبس أثناء فتحه: الإلغاء لا يقطع connect() المحجوب على خيط IO
        pend.track { runCatching { socket.close() } }
        try {
            socket.connect()
        } catch (e: IOException) {
            runCatching { socket.close() }   // لا نترك المقبس مفتوحاً عند الفشل
            // إن أُلغيت المحاولة فلا نفتح قناة ثانية: نُنهي الأمر فوراً
            currentCoroutineContext().ensureActive()
            // كثير من أجهزة ELM327 الرخيصة ترفض القناة الآمنة: نجرّب غير الآمنة قبل الاستسلام
            socket = device.createInsecureRfcommSocketToServiceRecord(SPP)
            pend.track { runCatching { socket.close() } }
            try {
                socket.connect()
            } catch (e2: IOException) {
                runCatching { socket.close() }
                throw e2
            }
        }
        val s = socket
        // إن أُلغيت المحاولة أثناء الفتح: نغلق المقبس ولا نكمل التهيئة
        try {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            runCatching { s.close() }
            throw e
        }
        Elm327(s.inputStream, s.outputStream, { runCatching { s.close() } }, proto)
    }

    /**
     * يفتح وصلة BLE مع جهاز مكتشف. أجهزة BLE لا ترسل محفّز '>' بعد كل رد،
     * فنهي الرد عند سكون البيانات (expectPrompt = false) وإلا انتظرنا المهلة كلها كل مرة.
     */
    fun connectBle(d: BleDevice) = connect(d.name, "ble_" + d.address) { proto, pend ->
        val app = getApplication<Application>()
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        val device = adapter.getRemoteDevice(d.address)
        val t = Ble.connect(app, device)
        // الوصلة تُغلق إن أُلغيت المحاولة قبل أن يصير المحرك مالكاً لها
        pend.track { runCatching { t.close() } }
        Elm327(t.input, t.output, { runCatching { t.close() } }, proto, expectPrompt = false)
    }

    /** البحث عن أجهزة BLE قريبة (بطلب صريح من المستخدم). */
    private val bleScanner: BleScanner by lazy { BleScanner(getApplication()) }

    /** مهمة إيقاف البحث التلقائي بعد المهلة. */
    private var bleScanTimeout: Job? = null

    /** يبدأ البحث عن أجهزة BLE. */
    fun startBleScan() {
        // إيقاف البحث السابق أولاً حتى لا يوقفه مؤقّت البحث القديم بعد قليل
        bleScanTimeout?.cancel()
        stopBleScan()
        // رفض إذن البلوتوث خطأ لا انهيار: نوقف البحث ونُبلغ الواجهة
        runCatching { bleScanner.start() }.onFailure { bleScanning.value = false }
        // مصدر الحقيقة هو حالة الماسح نفسه: يبقى false إن تعذّر بدء البحث
        bleScanning.value = bleScanner.scanning.value
        // البحث يتوقف تلقائياً بعد 25 ثانية حتى لا يستهلك البطارية بلا داع
        bleScanTimeout = viewModelScope.launch {
            delay(25_000)
            stopBleScan()
        }
    }

    fun stopBleScan() {
        bleScanning.value = false
        bleScanner.stop()
    }

    @Suppress("DEPRECATION")
    fun connectWifi() = connect(str(R.string.conn_wifi), "wifi_" + settings.value.wifiHost.trim()) { proto, pend ->
        val s = settings.value
        val host = s.wifiHost.trim()
        val port = s.wifiPort.toIntOrNull()
        // أجهزة ELM327 تعمل على شبكة محلية فقط: نرفض أي عنوان خارجها أو اسم نطاق
        if (!isPrivateIpv4(host)) throw IOException(str(R.string.conn_bad_host))
        if (port == null || port !in 1..65535) throw IOException(str(R.string.conn_bad_port))
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val socket = wifi?.socketFactory?.createSocket() ?: Socket()
        // نتابع المقبس أثناء فتحه: الإلغاء لا يقطع connect() المحجوب على خيط IO
        pend.track { runCatching { socket.close() } }
        socket.connect(InetSocketAddress(host, port), 6000)
        // بدون هذا تجمّع خوارزمية Nagle الأوامر الصغيرة وتؤخرها (~40-200ms لكل طلب)
        runCatching { socket.tcpNoDelay = true }
        // إن أُلغيت المحاولة أثناء الفتح: نغلق المقبس ولا نكمل التهيئة
        try {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            runCatching { socket.close() }
            throw e
        }
        Elm327(socket.getInputStream(), socket.getOutputStream(), { runCatching { socket.close() } }, proto)
    }

    /** عنوان IPv4 حرفي ضمن النطاقات الخاصة (10.x و172.16-31.x و192.168.x و169.254.x). */
    private fun isPrivateIpv4(h: String): Boolean {
        val parts = h.split('.')
        if (parts.size != 4) return false
        val n = parts.map { p ->
            if (p.length in 1..3 && p.all { it in '0'..'9' }) p.toInt() else return false
        }
        if (n.any { it > 255 }) return false
        return n[0] == 10 ||
            (n[0] == 172 && n[1] in 16..31) ||
            (n[0] == 192 && n[1] == 168) ||
            (n[0] == 169 && n[1] == 254)
    }

    private fun connect(name: String, key: String, open: suspend (String?, Pending) -> Elm327) {
        if (conn.value is Conn.Connecting) return
        disconnect()
        conn.value = Conn.Connecting
        // حاوية خاصة بهذه المحاولة: حتى لا يُغلق إلغاؤها مقبس محاولة لاحقة
        val pend = Pending()
        pending = pend
        connectJob = viewModelScope.launch {
            var opened: Elm327? = null
            try {
                val saved = runCatching { prefs.getString("proto_$key", null) }.getOrNull()
                val e = withContext(Dispatchers.IO) { open(saved, pend).also { opened = it } }
                // الوصلة صارت ملك محرك OBD: من الآن يُغلقها close() لا الإلغاء
                pend.release()
                val ok = e.init()
                if (!ok) throw IOException(str(R.string.conn_no_answer))
                // نحفظ البروتوكول الذي نجح ليكون الاتصال القادم فورياً
                e.protocolCode?.let { c -> runCatching { prefs.edit().putString("proto_$key", c).apply() } }
                e.setEcu(ecu.value.address)
                // نقرأ حالة الوحدة مبكراً: منها نعرف نوع الوقود (بنزين/ديزل) وحالة اللمبة
                try {
                    e.readStatus()
                } catch (ex: CancellationException) {
                    // الإلغاء ليس فشل قراءة: لازم أن يصل إلى catch الخاص بالإلغاء
                    throw ex
                } catch (ex: Exception) {
                    // تعذّرت قراءة الحالة لا تمنع الاتصال: نتابع
                }
                supported = e.readSupportedPids().takeIf { it.isNotEmpty() }
                supportedCount.value = supported?.size
                protocolName.value = e.protocolName
                // إن أُلغيت المحاولة (مثلاً بتشغيل وضع المحاكاة) فلا نعلن اتصالاً بعدها:
                // الحالة ضبطها cancelConnect/disconnect فلا نطغى عليها.
                currentCoroutineContext().ensureActive()
                elm = e
                conn.value = Conn.Connected(name)
                startLive()
                loadCar(e)
            } catch (ex: CancellationException) {
                // المستخدم ألغى المحاولة أو قطع الاتصال: نغلق ما فتحناه ولا نغيّر
                // الحالة (cancelConnect وdisconnect ضبطاها)
                runCatching { opened?.close() }
                pend.closeNow()
                throw ex
            } catch (ex: Exception) {
                runCatching { opened?.close() }
                pend.closeNow()
                // إن أُلغيت المحاولة فالسبب ليس فشل اتصال: نحترم الحالة التي ضبطها الإلغاء
                if (conn.value !is Conn.Connecting) return@launch
                conn.value = Conn.Failed(
                    when (ex) {
                        is SecurityException -> str(R.string.conn_no_permission)
                        // الجهاز متصل لكنه صامت: نفس رسالة «ما رد على السيارة» بدل نص تقني
                        is DeviceUnresponsiveException -> str(R.string.conn_no_answer)
                        else -> ex.message ?: str(R.string.conn_failed)
                    },
                )
            }
        }
    }

    /**
     * يقرأ VIN من السيارة ويعرّفها: أولاً بدون إنترنت (الشركة والبلد والسنة) فتظهر فوراً،
     * ثم أونلاين (الموديل والمحرك) إن وُجد إنترنت. فشل أي خطوة لا يؤثر على القراءات الحية.
     */
    private fun loadCar(e: Elm327) {
        viewModelScope.launch {
            try {
                val vin = e.readVin()?.takeIf { VinDecoder.isValid(it) } ?: return@launch
                if (elm !== e) return@launch
                val base = VinDecoder.decodeOffline(vin)
                car.value = base
                registerVehicle(base)
                val full = VinDecoder.decodeOnline(base)
                if (elm === e && full.online) {
                    car.value = full
                    registerVehicle(full)
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // الاتصال الحي هو الذي يكشف الانقطاع؛ هنا نتجاهل ببساطة
            }
        }
    }

    /**
     * دالة إلغاء محاولة الاتصال الجارية: توقفها فوراً وتعيد الحالة إلى «غير متصل».
     *
     * بدونها يبقى المستخدم عالقاً أمام «جارٍ الاتصال» حتى تنتهي مهلات المحاولة
     * (قد تصل نحو عشر ثوانٍ مع جهاز لا يرد).
     */
    fun cancelConnect() {
        if (conn.value !is Conn.Connecting) return
        // نعيد الحالة أولاً: أي استثناء لاحق بسبب الإلغاء لا يغيّرها
        conn.value = Conn.Idle
        connectJob?.cancel()
        connectJob = null
        // المقبس المفتوح على خيط IO لا ينقطع بالإلغاء: نغلقه صراحةً
        pending?.closeNow()
        pending = null
    }

    fun disconnect() {
        // أي تسجيل جارٍ يُحفظ قبل قطع الاتصال حتى لا تضيع القراءات
        if (recorder.isActive) stopRecording()
        connectJob?.cancel()
        connectJob = null
        // إن كانت هناك محاولة اتصال جارية فنغلق ما فتحته منها
        pending?.closeNow()
        pending = null
        liveJob?.cancel()
        liveJob = null
        elm?.close()
        elm = null
        supported = null
        fuelUsedLiters = 0f
        lastFuelAt = 0L
        // نُعيد ضبط حالة التنبيهات فقط إن كان المحرك قد أُنشئ أصلاً
        if (alertEngineLazy.isInitialized()) alertEngine.reset()
        car.value = null
        protocolName.value = null
        supportedCount.value = null
        misses.clear()
        smoothed.clear()
        live.value = emptyMap()
        available.value = emptyMap()
        rawHex.value = emptyMap()
        faults.value = FaultUi()
        diag.value = DiagUi()
        // وضع المحاكاة يعرض بيانات وهمية فوق أي اتصال، فيُطفأ مع القطع وقبل أي اتصال فعلي
        if (settings.value.demo) settings.update { it.copy(demo = false) }
        conn.value = Conn.Idle
    }

    private fun lost() {
        disconnect()
        conn.value = Conn.Failed(str(R.string.conn_lost))
    }

    // ------------------------------------------------------------- الإعدادات

    fun setDemo(on: Boolean) {
        if (on) {
            // المحاكاة والاتصال الفعلي لا يجتمعان (كي لا تختلط بيانات وهمية بقراءات حقيقية):
            // نقطع الاتصال الحقيقي أولاً — وفي جملته أي محاولة اتصال جارية: تركها تستمر
            // تُلغي حالة المحاكاة وتُظهر اتصالاً حقيقياً بدلها.
            // disconnect() يطفئ المحاكاة فنفعّلها بعده.
            if (elm != null || conn.value is Conn.Connecting) disconnect()
            settings.update { it.copy(demo = true) }
            car.value = CarInfo(
                vin = "4T1BF1FK5JU000000", make = "Toyota", model = "Camry", year = 2018,
                country = "USA", engine = "2.5L 4cyl", online = true,
            )
            protocolName.value = "ISO 15765-4 CAN (11 bit, 500k)"
            conn.value = Conn.Connected(str(R.string.status_demo_badge))
            startLive()
        } else {
            settings.update { it.copy(demo = false) }
            // كان وضع المحاكاة هو «الاتصال» الحالي (لا يوجد اتصال حقيقي)
            if (conn.value is Conn.Connected && elm == null) disconnect()
        }
    }

    /** يغيّر وحدة بُعد واحد (سرعة، حرارة، ضغط، استهلاك، حجم) ويحفظها. */
    fun setUnit(d: Dimension, s: UnitSet) {
        val units = settings.value.units.with(d, s)
        settings.update { it.copy(units = units) }
        runCatching { prefs.edit().putString("units", units.encode()).apply() }
        saveVehicleSetting { it.copy(units = units.encode()) }
    }

    /** يطبّق اختياراً واحداً على كل الأبعاد (متري / إمبراطوري). */
    fun setAllUnits(s: UnitSet) {
        val units = settings.value.units.all(s)
        settings.update { it.copy(units = units) }
        runCatching { prefs.edit().putString("units", units.encode()).apply() }
        saveVehicleSetting { it.copy(units = units.encode()) }
    }

    /** يحفظ حدود التنبيه الجديدة (بوحدات السيارة الأصلية). */
    fun setThresholds(t: Thresholds) {
        settings.update { it.copy(thresholds = t) }
        runCatching { prefs.edit().putString("thresholds", Thresholds.encode(t)).apply() }
        saveVehicleSetting { it.copy(thresholds = Thresholds.encode(t)) }
    }

    fun setAlertsEnabled(on: Boolean) {
        settings.update { it.copy(alertsEnabled = on) }
        runCatching { prefs.edit().putBoolean("alerts_on", on).apply() }
    }

    fun setAlertSound(on: Boolean) {
        settings.update { it.copy(alertSound = on) }
        runCatching { prefs.edit().putBoolean("alert_sound", on).apply() }
    }

    fun setAlertVibrate(on: Boolean) {
        settings.update { it.copy(alertVibrate = on) }
        runCatching { prefs.edit().putBoolean("alert_vibrate", on).apply() }
    }

    /** عنوان جهاز الواي فاي: يُحفظ في prefs لأن البدء يقرأه منها. */
    fun setWifiHost(v: String) {
        val clean = v.filter { ch -> ch in '0'..'9' || ch == '.' }.take(15)
        settings.update { it.copy(wifiHost = clean) }
        runCatching { prefs.edit().putString("wifi_host", clean).apply() }
    }

    /** منفذ جهاز الواي فاي: يُحفظ في prefs لأن البدء يقرأه منها. */
    fun setWifiPort(v: String) {
        val clean = v.filter { ch -> ch in '0'..'9' }.take(5)
        settings.update { it.copy(wifiPort = clean) }
        runCatching { prefs.edit().putString("wifi_port", clean).apply() }
    }

    fun setEcu(e: Ecu) {
        ecu.value = e
        viewModelScope.launch {
            val c = elm
            try {
                if (c != null) {
                    c.setEcu(e.address)
                    supported = c.readSupportedPids().takeIf { it.isNotEmpty() }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (elm === c) lost()
                return@launch
            }
            if (elm !== c) return@launch
            misses.clear()
            smoothed.clear()
            live.value = emptyMap()
            available.value = emptyMap()
            rawHex.value = emptyMap()
            // أعطال وفحص الوحدة السابقة لا تخص الوحدة الجديدة
            faults.value = FaultUi()
            diag.value = DiagUi()
        }
    }

    // ------------------------------------------------------------ القراءات الحية

    private val misses = mutableMapOf<Pid, Int>()
    private val smoothed = mutableMapOf<Pid, Float>()

    /** معرّفات الحساسات التي أعلنت الوحدة دعمها، أو null إن تعذرت قراءة الخريطة. */
    private var supported: Set<String>? = null

    fun startLive() {
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch {
            var t = 0f
            var cycle = 0
            try {
                while (isActive) {
                    if (settings.value.demo) {
                        t += 0.25f
                        publishDemo(t)
                        tickRecorder()
                    } else {
                        val e = elm ?: break
                        val sup = supported
                        cycle++
                        // نسأل فقط عن الحساسات المعروضة فعلاً (الحالة + الحساسات المختارة)، فلا يضيع
                        // وقت الجهاز على بيانات لا يراها المستخدم.
                        val wanted = HashSet<Pid>().apply {
                            dash.value.forEach { add(it.pid) }
                            addAll(sensorSel.value)
                            add(Pid.DIST_CLEAR); add(Pid.RUNTIME_CLEAR)
                            // نوع الوقود (51): نحتاجه لمعرفة الديزل وحساب الاستهلاك
                            add(Pid.FUEL_TYPE)
                            // حساسات التسجيل الجاري تُقرأ دائماً، وإلا خرجت أعمدتها فارغة في الـ CSV
                            // لو اختارها المستخدم وهي ليست على شاشة الحالة ولا في الحساسات المختارة
                            addAll(recording.value.pids)
                        }
                        val newAvail = HashMap<Pid, PidState>()
                        val newRaw = HashMap<Pid, String>()
                        val due = ArrayList<Pid>()
                        for (p in Pid.entries) {
                            // القياسات المحسوبة تُحسب داخل التطبيق ولا تُطلب من السيارة
                            if (p.derived) continue
                            // لا نسأل عن حساس لم تعلن الوحدة دعمه
                            if (sup != null && p.id !in sup) {
                                if (available.value[p] != PidState.UNSUPPORTED) newAvail[p] = PidState.UNSUPPORTED
                                continue
                            }
                            if (p !in wanted) continue
                            // الحساسات السريعة (دورات/سرعة/خانق) كل دورة، والبطيئة (حرارة/وقود) أقل تكراراً.
                            // الدورة الأولى تقرأ الكل كي تظهر كل القيم فوراً.
                            val period = pollPeriod(p)
                            val neverRead = available.value[p] == null
                            if (cycle > 1 && !neverRead && cycle % period != 0) continue
                            // حساس فشل 3 مرات: نعيد تجربته كل 10 دورات فقط بدل إبطاء الباقي
                            if ((misses[p] ?: 0) >= 3 && cycle % 10 != 0) continue
                            due += p
                        }
                        val asked = due.size
                        for ((p, res) in e.readPids(due)) {
                            val (v, raw) = res
                            // الخام يُعرض حتى لو رُفضت القيمة: هو الدليل على سبب الرفض
                            if (raw.isNotEmpty()) newRaw[p] = raw
                            if (v == null) {
                                val n = (misses[p] ?: 0) + 1
                                misses[p] = n
                                newAvail[p] = PidState.INVALID
                                // بعد 3 فشلات متتالية لا نُبقي آخر قيمة على الشاشة: القيمة القديمة المجمّدة
                                // أسوأ من «--» لأنها تبدو حيّة وهي ليست كذلك.
                                if (n >= 3) {
                                    smoothed.remove(p)
                                    live.update { it - p }
                                }
                            } else {
                                misses[p] = 0
                                newAvail[p] = PidState.OK
                                publish(p, v)   // القيمة تظهر فور وصولها دون انتظار بقية الدورة
                            }
                        }
                        // القياسات المحسوبة (استهلاك الوقود) والتنبيهات المخصّصة
                        updateDerived()
                        checkAlerts()
                        // الحالة الثانوية تُنشر مرة واحدة لكل دورة بدل تحديث خريطة جديدة لكل حساس
                        if (newAvail.isNotEmpty()) available.update { it + newAvail }
                        if (newRaw.isNotEmpty()) rawHex.update { it + newRaw }
                        // التسجيل الحي: عيّنة واحدة لكل فاصل زمني مهما كانت سرعة الجهاز
                        tickRecorder()
                        // لا انتظار ثابت: الجهاز نفسه هو عنق الزجاجة. نرتاح فقط إن لم نسأل شيئاً.
                        if (asked == 0) delay(100)
                        continue
                    }
                    delay(120)
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // إذا الاتصال ما زال هو نفسه فهذا انقطاع حقيقي، وإلا فهو قطع يدوي
                if (!settings.value.demo && isActive) lost()
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
    }

    /** عدّادات تراكمية تُعرض كما وردت بدون تنعيم (التنعيم يجعلها متأخرة عن قيمتها الحقيقية). */
    private val exactValues = setOf(Pid.RUNTIME, Pid.DIST_MIL, Pid.DIST_CLEAR, Pid.RUNTIME_CLEAR)

    /** كل كم دورة يُقرأ الحساس: 1 = كل دورة (سريع التغيّر)، 4 = متوسط، 20 = بطيء التغيّر/تراكمي. */
    private fun pollPeriod(p: Pid): Int = when (p) {
        Pid.RPM, Pid.SPEED, Pid.THROTTLE, Pid.CMD_THROTTLE, Pid.LOAD, Pid.MAF, Pid.MAP, Pid.TIMING -> 1
        Pid.COOLANT, Pid.INTAKE_TEMP, Pid.VOLTS, Pid.SHORT_TRIM, Pid.LONG_TRIM,
        Pid.FUEL_PRESSURE, Pid.ECONOMY -> 4
        else -> 20
    }

    /** الحساسات التي تتغير بسرعة: تنعيمها أخف كي لا تتأخر القيمة المعروضة عن الحقيقية. */
    private val snappy = setOf(Pid.RPM, Pid.SPEED, Pid.THROTTLE, Pid.CMD_THROTTLE, Pid.LOAD, Pid.MAF, Pid.MAP)

    private fun publish(p: Pid, raw: Float) {
        val prev = smoothed[p]
        val alpha = if (p in snappy) 0.75f else 0.45f
        val shown = if (prev == null || p in exactValues) raw else prev + (raw - prev) * alpha
        smoothed[p] = shown
        live.update { it + (p to shown) }
    }

    private fun publishDemo(t: Float) {
        val rpm = 780f + 1350f * (0.5f + 0.5f * sin(t * 0.55f)) + 120f * sin(t * 2.1f)
        val speed = (rpm / 46f).coerceAtLeast(0f)
        val coolant = 78f + 14f * sin(t * 0.18f)
        val values = mapOf(
            Pid.RPM to rpm,
            Pid.SPEED to speed,
            Pid.COOLANT to coolant,
            Pid.LOAD to (28f + 22f * sin(t * 0.5f)).coerceIn(0f, 100f),
            Pid.THROTTLE to (12f + 10f * sin(t * 0.62f)).coerceIn(0f, 100f),
            Pid.CMD_THROTTLE to (14f + 11f * sin(t * 0.62f)).coerceIn(0f, 100f),
            Pid.INTAKE_TEMP to (34f + 5f * sin(t * 0.21f)),
            Pid.MAF to (3.2f + 2.4f * sin(t * 0.55f)).coerceAtLeast(0.4f),
            Pid.MAP to (34f + 18f * sin(t * 0.5f)).coerceAtLeast(12f),
            Pid.TIMING to 12f + 9f * sin(t * 0.55f),
            Pid.VOLTS to 14.1f + 0.25f * sin(t * 0.9f),
            Pid.AMBIENT to 31f,
            Pid.FUEL_LEVEL to 63f,
            Pid.SHORT_TRIM to 2.4f * sin(t * 0.7f),
            Pid.LONG_TRIM to 4.1f,
            Pid.FUEL_PRESSURE to 380f + 30f * sin(t * 0.5f),
            Pid.OIL_TEMP to 92f + 4f * sin(t * 0.1f),
            Pid.ECONOMY to 1.4f + 0.6f * sin(t * 0.4f),
            Pid.FUEL_PER_100KM to 7.4f + 0.9f * sin(t * 0.3f),
            Pid.FUEL_USED to 2.1f + t * 0.01f,
            Pid.RUNTIME to 8123f + t * 8f,
            Pid.DIST_MIL to 0f,
            Pid.DIST_CLEAR to 14320f,
            Pid.RUNTIME_CLEAR to 5230f,
        )
        values.forEach { (p, v) ->
            available.update { it + (p to PidState.OK) }
            publish(p, v)
        }
    }

    // ------------------------------------------- القياسات المحسوبة والتنبيهات

    /** حجم الوقود المستهلك خلال الجلسة (بتر). */
    private var fuelUsedLiters = 0f

    /** وقت آخر حساب لاستهلاك الوقود (لحساب الحجم المستهلك بين دورتين). */
    private var lastFuelAt = 0L

    /**
     * محرّك التنبيهات: صوت واهتزاز عند تجاوز الحدود التي يختارها المستخدم.
     *
     * نحتفظ بمرجع الـ lazy ([alertEngineLazy]) لنعرف هل أُنشئ المحرك فعلاً:
     * تفريغ موارده (ToneGenerator) يجب ألّا ينشئ محرّكاً جديداً بلا داع، ولا أن
     * يُنشئ ToneGenerator جديداً في آخر عمر التطبيق فنُبقيه معلّقاً بلا صاحب.
     */
    private val alertEngineLazy = lazy { AlertEngine(getApplication()) }
    private val alertEngine: AlertEngine by alertEngineLazy

    /**
     * هل السيارة ديزل؟ من بت PID 01 أو من PID 51 (نوع الوقود).
     *
     * القيم المعتمدة في جدول J1979: 4 ديزل، 19 هجين ديزل، 23 وقود مزدوج بالديزل.
     * أما 17 (هجين بنزين) و13 (وقود مزدوج CNG) فليست ديزل.
     */
    private fun isDiesel(): Boolean {
        if (elm?.isDiesel == true) return true
        val code = live.value[Pid.FUEL_TYPE]?.toInt() ?: return false
        return FuelType.isDiesel(code)
    }

    /**
     * يحسب القياسات المشتقة: الاستهلاك لكل 100 كم والحجم المستهلك خلال الجلسة.
     *
     * المصدر الأساسي MAF (تدفق الهواء) مع نسبة الهواء إلى الوقود وكثافة الوقود،
     * ومصدر بديل PID 5E (معدل الضخ باللتر/ساعة) وهو متاح في سيارات كثيرة
     * منها بعض سيارات الديزل التي لا تقرأ MAF.
     */
    private fun updateDerived() {
        val l = live.value
        val speed = l[Pid.SPEED]
        val maf = l[Pid.MAF]
        val rate = l[Pid.ECONOMY]
        val diesel = isDiesel()
        val lph = if (maf != null) FuelCalc.litersPerHour(maf, diesel) else rate
        val per100 = if (speed != null) {
            when {
                maf != null -> FuelCalc.litersPer100km(maf, speed, diesel)
                lph != null -> FuelCalc.litersPer100kmFromRate(lph, speed)
                else -> null
            }
        } else {
            null
        }
        // الحجم المستهلك: تكامل (integral) معدل الضخ بين الدورتين
        val now = System.currentTimeMillis()
        if (lph != null && lastFuelAt > 0) {
            val dt = (now - lastFuelAt) / 1000f
            if (dt in 0f..120f) fuelUsedLiters += lph * dt / 3600f
        }
        if (lph != null) lastFuelAt = now

        val newAvail = HashMap<Pid, PidState>()
        if (per100 != null) {
            publish(Pid.FUEL_PER_100KM, per100)
            newAvail[Pid.FUEL_PER_100KM] = PidState.OK
        } else {
            smoothed.remove(Pid.FUEL_PER_100KM)
            live.update { it - Pid.FUEL_PER_100KM }
            available.update { it - Pid.FUEL_PER_100KM }
        }
        live.update { it + (Pid.FUEL_USED to fuelUsedLiters) }
        newAvail[Pid.FUEL_USED] = PidState.OK
        available.update { it + newAvail }
    }

    /** يفحص القراءات الحالية ويطلق تنبيهاً إن تجاوزت حدّاً يختاره المستخدم. */
    private fun checkAlerts() {
        val s = settings.value
        if (!s.alertsEnabled) return
        alertEngine.update(
            live.value,
            s.thresholds,
            sound = s.alertSound,
            vibrate = s.alertVibrate,
        ) { event ->
            alerts.update { (it + event).takeLast(20) }
        }
    }

    // ------------------------------------------------------------------ الأعطال

    fun readFaults() {
        val e = elm
        if (e == null) {
            // بدون اتصال حقيقي: وضع المحاكاة يعرض أكواداً تجريبية، وغير ذلك لا نعرض أي نتيجة
            faults.value = if (settings.value.demo) {
                FaultUi(done = true, mil = true, items = listOf(Fault("P0420", false), Fault("P0171", true)), permanent = emptyList())
            } else {
                FaultUi()
            }
            return
        }
        viewModelScope.launch { loadFaults(e) }
    }

    private suspend fun loadFaults(
        e: Elm327,
        clearFailed: Boolean = false,
        kind: SnapshotKind = SnapshotKind.SCAN,
    ) {
        faults.value = FaultUi(loading = true)
        val ecuAtStart = ecu.value
        try {
            val status = e.readStatus()
            val stored = e.readDtcs("03")
            val pending = e.readDtcs("07")
            val permanent = e.readDtcs("0A")
            // انقطع الاتصال أو تغيّرت الوحدة أثناء القراءة: النتيجة لا تخص الحالة الحالية
            if (elm !== e || ecu.value != ecuAtStart) {
                // بقاء loading=true هنا يعلّق الشاشة (المؤشر والزر والقراءة التلقائية) للأبد
                if (elm === e) faults.value = FaultUi()
                return
            }
            // رد «03» غير مؤكد (null) نقبله كـ «لا أعطال» فقط إذا أكدت حالة الوحدة (0101) أن العدد صفر
            val confirmed: List<String>? =
                stored ?: (if (status != null && status.dtcCount == 0) emptyList() else null)
            faults.value = if (confirmed == null) {
                FaultUi(done = true, error = true, clearFailed = clearFailed)
            } else {
                FaultUi(
                    done = true,
                    mil = status?.mil ?: false,
                    items = (confirmed.map { Fault(it, false) } + pending.orEmpty().map { Fault(it, true) })
                        .distinctBy { it.code },
                    clearFailed = clearFailed,
                    permanent = permanent,
                )
            }
            // السجل يحتفظ تلقائياً بالأكواد المقروءة مع التاريخ والسيارة
            if (confirmed != null) saveFaultSnapshot(kind, faults.value)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            // lost() يصفّر الحالة، فيعود المستخدم لشاشة «لا يوجد اتصال» بدل نتيجة مزيفة
            if (elm === e) lost() else faults.value = FaultUi()
        }
    }

    fun clearFaults() {
        val e = elm ?: return
        viewModelScope.launch {
            try {
                // قبل المسح: نحفظ الأكواد الحالية في السجل تلقائياً، فالمستخدم لا يفقدها
                saveFaultSnapshot(SnapshotKind.BEFORE_CLEAR, faults.value)
                val cleared = e.clearDtcs()
                diag.value = diag.value.copy(done = false)
                loadFaults(e, clearFailed = !cleared, kind = SnapshotKind.AFTER_CLEAR)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (elm === e) lost()
            }
        }
    }

    // -------------------------------------------------------------------- الفحص

    fun runDiagnostics() {
        val e = elm
        if (e == null) {
            diag.value = if (settings.value.demo) demoDiag() else DiagUi()
            return
        }
        viewModelScope.launch {
            diag.value = DiagUi(loading = true)
            val ecuAtStart = ecu.value
            try {
                val status = e.readStatus()
                val freeze = mutableMapOf<Pid, Float>()
                listOf(Pid.RPM, Pid.SPEED, Pid.COOLANT, Pid.THROTTLE, Pid.LOAD, Pid.VOLTS).forEach { p ->
                    e.readFreezeFrame(p)?.let { freeze[p] = it }
                }
                val vin = e.readVin()
                val cycle = e.readMonitorsThisCycle()
                val tests = e.readMode06()
                val mode09 = e.readSupportedIds("09")
                val counters = if (mode09?.contains(0x08) == true) e.readPerformanceCounters() else null
                val opData = mutableMapOf<Pid, Float>()
                listOf(Pid.RUNTIME, Pid.DIST_MIL, Pid.MIL_TIME, Pid.WARMUPS, Pid.DIST_CLEAR, Pid.RUNTIME_CLEAR).forEach { p ->
                    e.readPidRaw(p).first?.let { opData[p] = it }
                }
                val serviceCount = e.readSupportedIds("08")?.size
                if (elm !== e || ecu.value != ecuAtStart) {
                    if (elm === e) diag.value = DiagUi()   // وإلا يبقى loading=true للأبد
                    return@launch
                }
                diag.value = if (status == null) {
                    DiagUi(done = true, error = true, freeze = freeze, voltage = e.moduleVoltage, vin = vin)
                } else {
                    DiagUi(
                        done = true,
                        mil = status.mil,
                        dtcCount = status.dtcCount,
                        monitorsComplete = status.monitorsComplete,
                        monitorsIncomplete = status.monitorsIncomplete,
                        readiness = status.monitors.map { it.nameRes to it.status },
                        freeze = freeze,
                        voltage = e.moduleVoltage,
                        vin = vin,
                        thisCycle = cycle?.map { it.nameRes to it.status },
                        tests = tests,
                        counters = counters,
                        opData = opData,
                        serviceCount = serviceCount,
                    )
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (elm === e) lost() else diag.value = DiagUi()
            }
        }
    }

    private fun demoDiag() = DiagUi(
        done = true,
        mil = true,
        dtcCount = 2,
        monitorsComplete = false,
        monitorsIncomplete = true,
        readiness = listOf(
            R.string.mon_oxid to 2,
            R.string.mon_fuel_system to 2,
            R.string.mon_combined to 2,
            R.string.mon_catalyst to 1,
            R.string.mon_evap to 1,
            R.string.mon_o2 to 2,
            R.string.mon_o2_heated to 2,
        ),
        freeze = mapOf(Pid.RPM to 2150f, Pid.SPEED to 62f, Pid.COOLANT to 91f, Pid.LOAD to 47.5f, Pid.VOLTS to 14.1f),
        voltage = 14.1f,
        thisCycle = listOf(
            R.string.mon_oxid to 2, R.string.mon_fuel_system to 2,
            R.string.mon_catalyst to 1, R.string.mon_o2 to 1,
        ),
        tests = listOf(
            Elm327.MonitorTest(0x21, 0x01, 120, 0, 500),
            Elm327.MonitorTest(0x01, 0x07, 900, 0, 800),
            Elm327.MonitorTest(0xA1, 0x0B, 0, 0, 20),
        ),
        counters = listOf(
            R.string.cnt_igncntr to 312, R.string.cnt_cat1_comp to 148, R.string.cnt_cat1_cond to 160,
        ),
        opData = mapOf(Pid.RUNTIME to 1840f, Pid.DIST_MIL to 126f, Pid.WARMUPS to 18f, Pid.DIST_CLEAR to 210f, Pid.RUNTIME_CLEAR to 95f),
        serviceCount = 4,
    )

    // ------------------------------------------------ التسجيل وسجل الأعطال وملفات السيارات

    /** الحساسات التي يسجّلها التطبيق افتراضياً: ما يهم الميكانيكي أثناء الطريق. */
    val defaultLogPids: List<Pid> = listOf(
        Pid.RPM, Pid.SPEED, Pid.COOLANT, Pid.LOAD, Pid.THROTTLE, Pid.VOLTS,
    )

    /** يبدأ تسجيلاً جديداً. لا يفعل شيئاً إن كان هناك تسجيل جارٍ. */
    fun startRecording(pids: List<Pid> = defaultLogPids, intervalMs: Long = 1000L) {
        if (recorder.isActive) return
        recorder.intervalMs = intervalMs.coerceIn(200L, 5000L)
        val c = car.value
        val s = recorder.start(c?.vin ?: "", c?.title ?: "", pids)
        if (s == null) return
        recording.value = RecordingState(active = true, samples = 0, startedAt = s.startedAt, pids = pids)
        liveChart.value = emptyList()
    }

    /** يوقف التسجيل ويحفظ الجلسة على القرص. */
    fun stopRecording() {
        val s = recorder.stop()
        if (s != null) sessions.value = sessionStore.list()
        recording.value = RecordingState(
            active = false,
            samples = recorder.sampleCount,
            startedAt = 0L,
            pids = recorder.pids,
        )
    }

    /** يلغي التسجيل ويحذف ملفه. */
    fun cancelRecording() {
        recorder.cancel()
        recording.value = RecordingState()
        liveChart.value = emptyList()
        sessions.value = sessionStore.list()
    }

    /** يسجّل عيّنة إن حان دورها (تُستدعى من حلقة القراءة الحية). */
    private fun tickRecorder() {
        if (!recorder.isActive) return
        val values = live.value
        if (values.isEmpty()) return
        if (recorder.record(values)) {
            recording.value = recording.value.copy(samples = recorder.sampleCount)
            liveChart.value = recorder.chartSamples()
        }
    }

    fun deleteSession(id: String) {
        sessionStore.delete(id)
        sessions.value = sessionStore.list()
    }

    /** مسار ملف CSV لجلسة محفوظة (يُشارك مباشرةً). */
    fun sessionCsvFile(id: String): File? {
        val f = sessionStore.csvFile(id)
        return if (f.exists()) f else null
    }

    /** عيّنات جلسة محفوظة، لإعادة رسم المخطط من ملفها. */
    fun sessionSamples(id: String): List<LogSample> {
        val meta = sessionStore.load(id) ?: return emptyList()
        val f = sessionStore.csvFile(id)
        if (!f.exists()) return emptyList()
        val pids = meta.pids.mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }
        return runCatching { LogCsv.parse(f.readText(Charsets.UTF_8), pids) }.getOrElse { emptyList() }
    }

    // -------------------------------------------------------------- سجل الأعطال

    /**
     * يحفظ لقطة الأكواد في السجل: التاريخ والسيارة واللمبة والأكواد.
     * الفاشلة أو غير المقروءة لا تُحفظ (وخلاصة فارغة أسوأ من لا شيء).
     */
    private fun saveFaultSnapshot(kind: SnapshotKind, ui: FaultUi) {
        if (!ui.done || ui.error) return
        val c = car.value
        val codes = ArrayList<FaultCode>()
        ui.items.forEach { codes += FaultCode(it.code, it.pending, false) }
        ui.permanent?.forEach { codes += FaultCode(it, false, true) }
        val snap = FaultSnapshot(
            id = "flt_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().take(6),
            vin = c?.vin ?: "",
            carTitle = c?.title ?: "",
            timestamp = System.currentTimeMillis(),
            kind = kind,
            mil = ui.mil,
            codes = codes.distinctBy { it.code },
            distanceSinceClear = live.value[Pid.DIST_CLEAR],
            runtimeSinceClear = live.value[Pid.RUNTIME_CLEAR],
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { faultLogStore.append(snap) }
            faultLog.value = faultLogStore.list()
        }
    }

    fun deleteSnapshot(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { faultLogStore.delete(id) }
            faultLog.value = faultLogStore.list()
        }
    }

    // ---------------------------------------------------------- ملفات السيارات

    /** ينشئ ملف السيارة أو يحدّثه من رقم الهيكل. */
    private fun registerVehicle(info: CarInfo) {
        if (!VehicleStore.isTrackable(info.vin)) return
        val now = System.currentTimeMillis()
        val old = vehicleStore.find(info.vin)
        val profile = VehicleProfile(
            vin = info.vin,
            title = info.title,
            nickname = old?.nickname ?: "",
            firstSeen = old?.firstSeen ?: now,
            lastSeen = now,
            dashLayout = old?.dashLayout ?: "",
            sensors = old?.sensors ?: "",
            units = old?.units?.takeIf { it.isNotBlank() } ?: settings.value.units.encode(),
            thresholds = old?.thresholds?.takeIf { it.isNotBlank() }
                ?: Thresholds.encode(settings.value.thresholds),
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { vehicleStore.upsert(profile) }
            vehicles.value = vehicleStore.list()
        }
        applyVehicleSettings(info.vin)
    }

    /** يطبّق إعدادات ملف السيارة (ترتيب الشاشة والحساسات والوحدات) على الواجهة الحالية. */
    private fun applyVehicleSettings(vin: String) {
        val p = vehicleStore.find(vin) ?: return
        if (p.dashLayout.isNotBlank()) {
            runCatching { DashLayout.decode(p.dashLayout) }.getOrNull()?.let { dash.value = it }
        }
        if (p.sensors.isNotBlank()) {
            val list = p.sensors.split(',')
                .mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }
                .distinct()
            if (list.isNotEmpty()) sensorSel.value = list
        }
        UnitPrefs.decode(p.units)?.let { u -> settings.update { it.copy(units = u) } }
        Thresholds.decode(p.thresholds)?.let { t -> settings.update { it.copy(thresholds = t) } }
    }

    /** يحفظ إعداداً واحداً في ملف السيارة المتصلة حالياً. */
    private fun saveVehicleSetting(transform: (VehicleProfile) -> VehicleProfile) {
        val vin = car.value?.vin ?: return
        if (!VehicleStore.isTrackable(vin)) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = vehicleStore.find(vin) ?: return@launch
            runCatching { vehicleStore.upsert(transform(current)) }
            vehicles.value = vehicleStore.list()
        }
    }

    /** يغيّر الاسم المخصص للسيارة (يظهر مكان اسم الموديل). */
    fun renameVehicle(vin: String, nickname: String) {
        viewModelScope.launch(Dispatchers.IO) {
            // upsert يحتفظ بالاسم القديم إن كان الجديد فارغاً، فلا يصلح لمسح الاسم المخصص
            runCatching { vehicleStore.rename(vin, nickname.trim().take(40)) }
            vehicles.value = vehicleStore.list()
        }
    }

    /** يحذف ملف السيارة (سجلاتها تبقى محفوظة). */
    fun deleteVehicle(vin: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { vehicleStore.delete(vin) }
            vehicles.value = vehicleStore.list()
        }
    }

    /** يختار سيارة: يطبّق إعداداتها على الشاشة الحالية. */
    fun selectVehicle(vin: String) = applyVehicleSettings(vin)

    // يجب أن يأتي هذا الـ init بعد كل الخصائص أعلاه: كوروتين IO قد يبدأ فوراً على خيط آخر، فلو كان في أول
    // الصنف لقرأ sessions وfaultLog وvehicles والمخازن قبل تهيئتها (null) وفشل التحميل بصمت داخل runCatching.
    init {
        // قاعدتا الأعطال وجدول الشركات (~800KB) تُقرآن في الخلفية: لا شيء منهما يلزم لرسم أول شاشة،
        // والشاشات التي تعرضهما تراقب DtcDb.loaded وتتحدّث عند الانتهاء. فشل أحدهما لا يوقف الآخر.
        val appContext = getApplication<Application>().applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { DtcDb.init(appContext) }
            runCatching { VinDecoder.init(appContext) }
            // السجلات والجلسات وملفات السيارات تُقرأ من القرص في الخلفية
            runCatching { sessions.value = sessionStore.list() }
            runCatching { faultLog.value = faultLogStore.list() }
            runCatching { vehicles.value = vehicleStore.list() }
        }
        // نتائج البحث عن أجهزة BLE تُنشر في الواجهة
        viewModelScope.launch {
            bleScanner.devices.collect { list -> bleDevices.value = list }
        }
    }

    override fun onCleared() {
        disconnect()
        // ToneGenerator مورد أصلي (native): تفريغه هنا ضروري، وإلا بقي محجوزاً
        // حتى يموت التطبيق فنُبقيه معلّقاً بلا صاحب (تسريب موارد).
        if (alertEngineLazy.isInitialized()) alertEngine.release()
    }
}
