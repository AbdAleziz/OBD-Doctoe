package com.obddoctor

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Uri
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obddoctor.alerts.AlertEngine
import com.obddoctor.alerts.AlertEvent
import com.obddoctor.obd.AppLook
import com.obddoctor.obd.Ble
import com.obddoctor.obd.BleDevice
import com.obddoctor.obd.BleScanner
import com.obddoctor.obd.CarInfo
import com.obddoctor.obd.Dimension
import com.obddoctor.obd.FuelCalc
import com.obddoctor.obd.FuelTrimAnalysis
import com.obddoctor.obd.FuelTrimConfig
import com.obddoctor.obd.FuelTrimResult
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.FuelType
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.Group
import com.obddoctor.obd.Thresholds
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimRun
import com.obddoctor.obd.TrimSample
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.obd.UnitSet
import com.obddoctor.reminders.ReminderPrefs
import com.obddoctor.reminders.ReminderWorker
import com.obddoctor.obd.DashItem
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.DeviceUnresponsiveException
import com.obddoctor.obd.DtcDb
import com.obddoctor.obd.Ecu
import com.obddoctor.obd.Elm327
import com.obddoctor.obd.Pid
import com.obddoctor.obd.RpmGaugeStyle
import com.obddoctor.obd.VinDecoder
import com.obddoctor.data.BatteryResult
import com.obddoctor.data.BatteryStore
import com.obddoctor.data.BackupManager
import com.obddoctor.data.BackupReminder
import com.obddoctor.data.BackupReminderState
import com.obddoctor.data.BackupReminderStatus
import com.obddoctor.data.BackupProblem
import com.obddoctor.data.BackupSettings
import com.obddoctor.data.ChecklistEntry
import com.obddoctor.data.ChecklistItem
import com.obddoctor.data.ChecklistRun
import com.obddoctor.data.ChecklistStore
import com.obddoctor.data.ChecklistTemplate
import com.obddoctor.data.FaultCode
import com.obddoctor.data.FaultLogStore
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.data.FuelTrimStore
import com.obddoctor.data.DocumentController
import com.obddoctor.data.Ids
import com.obddoctor.data.JobEvent
import com.obddoctor.data.JobEventRecorder
import com.obddoctor.data.JobEventStore
import com.obddoctor.data.JobStatus
import com.obddoctor.data.OdometerPolicy
import com.obddoctor.data.OdometerReading
import com.obddoctor.data.Reminder
import com.obddoctor.data.ReminderController
import com.obddoctor.data.ReminderEngine
import com.obddoctor.data.ReminderStatus
import com.obddoctor.data.ReminderStore
import com.obddoctor.data.WorkDocStatus
import com.obddoctor.data.WorkDocType
import com.obddoctor.data.WorkDocument
import com.obddoctor.data.WorkDocumentStore
import com.obddoctor.data.WorkshopLogo
import com.obddoctor.data.WorkshopProfile
import com.obddoctor.data.WorkshopStore
import com.obddoctor.data.LogCsv
import com.obddoctor.data.LogSample
import com.obddoctor.data.LogSession
import com.obddoctor.data.MeasurePhase
import com.obddoctor.data.SessionRecorder
import com.obddoctor.data.SessionStore
import com.obddoctor.data.ImportMode
import com.obddoctor.data.ImportOutcome
import com.obddoctor.data.KEY_LIVE_PIDS
import com.obddoctor.data.SnapshotKind
import com.obddoctor.data.StoreFiles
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.sin

sealed interface Conn {
    data object Idle : Conn
    data object Connecting : Conn
    data class Connected(val name: String) : Conn
    data class Failed(val message: String) : Conn
}

/**
 * حالة حساس واحد: قراءة صالحة، أو غير مدعوم في هذه الوحدة، أو مدعوم لكن آخر ردود غير صالحة،
 * أو بيانات خام بلا صيغة قياسية منشورة (لا تُختلق لها قيمة).
 */
enum class PidState { OK, UNSUPPORTED, INVALID, RAW }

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
    /** الكود الذي سجّل إطار التجميد (مثل P0171)؛ null إن لم يُقرأ أو لا إطار. */
    val freezeDtc: String? = null,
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

/** مرحلة قياس تحليل تعديل الوقود. */
enum class FuelTrimStage { IDLE, RECORDING, RESULT, ERROR }

/**
 * حالة شاشة تحليل تعديل الوقود.
 *
 * القياس على خطوتين (تباطؤ تسخين ثم سرعة ثابتة) وتُجمع في [FuelTrimResult]
 * الذي يحسبه [com.obddoctor.obd.FuelTrimAnalysis] (منطق خالص بلا أندرويد).
 */
data class FuelTrimUi(
    val stage: FuelTrimStage = FuelTrimStage.IDLE,
    /** الخطوة الجارية (أو آخر خطوة أُنهيت). */
    val step: TrimStep = TrimStep.IDLE,
    /** الزمن المنقضي في الخطوة الحالية (مللي ثانية). */
    val elapsedMs: Long = 0L,
    /** عدد العينات الصالحة في الخطوة. */
    val samples: Int = 0,
    /** عدد العينات المهملة (دورات خارج النطاق المطلوب). */
    val discarded: Int = 0,
    /** دورات المحرك الآن. */
    val rpm: Float? = null,
    /** حرارة ماء التبريد الآن (°C). */
    val coolantC: Float? = null,
    /** التعديل القصير (البنك الأول) الآن. */
    val stft: Float? = null,
    /** التعديل الطويل (البنك الأول) الآن. */
    val ltft: Float? = null,
    /** التعديل القصير (البنك الثاني) الآن. */
    val stftBank2: Float? = null,
    /** التعديل الطويل (البنك الثاني) الآن. */
    val ltftBank2: Float? = null,
    /** حالة الحلقة المغلقة كما قرئت في آخر عيّنة. */
    val loopState: LoopState = LoopState.UNKNOWN,
    /** تحذير معروض للمستخدم (معرّف مورد) أو null. */
    val warningRes: Int? = null,
    /** خطأ معروض للمستخدم (معرّف مورد) أو null. */
    val errorRes: Int? = null,
    /** السيارة ديزل؟ (التحليل لا ينطبق عليها). */
    val diesel: Boolean = false,
    /** هل تدعم السيارة تعديل الوقود أصلاً؟ */
    val trimSupported: Boolean = true,
    /** نتيجة التحليل النهائية. */
    val result: FuelTrimResult? = null,
    /** عينات الخطوة الجارية (للرسم أثناء القياس). */
    val stepSamples: List<TrimSample> = emptyList(),
    /** عينات الخطوتين معاً (للرسم بعد انتهاء القياس). */
    val allSamples: List<TrimSample> = emptyList(),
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

    /** جذر بيانات التطبيق: كل الملفات مشتقّة منه ([StoreFiles]) فلا تتناثر المسارات. */
    private val dataRoot: File by lazy { getApplication<Application>().filesDir }

    private val sessionStore: SessionStore by lazy { SessionStore(StoreFiles.sessions(dataRoot)) }
    private val faultLogStore: FaultLogStore by lazy { FaultLogStore(StoreFiles.faults(dataRoot)) }
    private val vehicleStore: VehicleStore by lazy { VehicleStore(StoreFiles.vehicles(dataRoot)) }
    private val recorder: SessionRecorder by lazy { SessionRecorder(sessionStore) }
    private val workshopStore: WorkshopStore by lazy { WorkshopStore(StoreFiles.workshop(dataRoot)) }
    private val logoFile: File by lazy { StoreFiles.logo(dataRoot) }

    /** قوائم الفحص: القوالب القابلة للتعديل ونتائج التشغيل لكل سيارة. */
    private val checklistStore: ChecklistStore by lazy {
        ChecklistStore(
            templatesFile = StoreFiles.checklistTemplates(dataRoot),
            runsFile = StoreFiles.checklistRuns(dataRoot),
            defaults = { template -> defaultChecklistItems(template) },
        )
    }

    /** نتائج اختبار البطارية والمولد. */
    private val batteryStore: BatteryStore by lazy { BatteryStore(StoreFiles.battery(dataRoot)) }

    /** نتائج تحليل تعديل الوقود (ملف واحد لكل السيارات). */
    private val fuelTrimStore: FuelTrimStore by lazy { FuelTrimStore(StoreFiles.fuelTrims(dataRoot)) }

    /** عروض الأسعار والفواتير. */
    private val documentStore: WorkDocumentStore by lazy { WorkDocumentStore(StoreFiles.documents(dataRoot)) }

    /** التذكيرات وقراءات العدّاد. */
    private val reminderStore: ReminderStore by lazy { ReminderStore(StoreFiles.reminders(dataRoot)) }

    /** سجل انتقالات مراحل الشغل (مصدر إحصائيات الورشة). */
    private val jobEventStore: JobEventStore by lazy { JobEventStore(StoreFiles.jobEvents(dataRoot)) }

    /** تصدير واستيراد نسخة واحدة من كل بيانات التطبيق. */
    private val backupManager: BackupManager by lazy {
        BackupManager(
            dataRoot,
            vehicleStore,
            faultLogStore,
            workshopStore,
            sessionStore,
            checklistStore,
            batteryStore,
            fuelTrimStore,
            documentStore,
            reminderStore,
            jobEventStore,
        )
    }

    /** بيانات الورشة (الاسم والهاتف والعنوان والشعار) التي تظهر في ترويسة التقرير. */
    val workshop = MutableStateFlow(WorkshopProfile())

    /** جلسات التسجيل المحفوظة (الأحدث أولاً). */
    val sessions = MutableStateFlow<List<LogSession>>(emptyList())
    /** لقطات الأعطال المحفوظة (الأحدث أولاً). */
    val faultLog = MutableStateFlow<List<FaultSnapshot>>(emptyList())
    /** ملفات السيارات المعروفة (من رقم الهيكل). */
    val vehicles = MutableStateFlow<List<VehicleProfile>>(emptyList())

    /** تشغيلات قوائم الفحص المحفوظة (الأحدث أولاً). */
    val checklistRuns = MutableStateFlow<List<ChecklistRun>>(emptyList())

    /** بنود قوائم الفحص لكل قالب (المعدّلة أو الافتراضية). */
    val checklistTemplates = MutableStateFlow<Map<ChecklistTemplate, List<ChecklistItem>>>(emptyMap())

    /** نتائج اختبار البطارية والمولد المحفوظة (الأحدث أولاً). */
    val batteryResults = MutableStateFlow<List<BatteryResult>>(emptyList())

    /** نتائج تحليل تعديل الوقود المحفوظة (الأحدث أولاً). */
    val fuelTrimResults = MutableStateFlow<List<FuelTrimRecord>>(emptyList())

    /** مستندات الورشة المحفوظة (عروض الأسعار والفواتير). */
    val documents = MutableStateFlow<List<WorkDocument>>(emptyList())

    /** التذكيرات المحفوظة. */
    val reminders = MutableStateFlow<List<Reminder>>(emptyList())

    /** قراءات العدّاد المحفوظة (الأحدث زمنياً أولاً). */
    val odometerReadings = MutableStateFlow<List<OdometerReading>>(emptyList())

    /** سجل أحداث الشغل (مصدر إحصائيات الورشة). */
    val jobEvents = MutableStateFlow<List<JobEvent>>(emptyList())

    /** حالة شاشة تحليل تعديل الوقود. */
    val fuelTrim = MutableStateFlow(FuelTrimUi())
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

    /** تصميم عداد الدورات في شاشة الحالة (كلاسيكي / الافتراضي / جديد)، محفوظ بين مرات التشغيل. */
    val rpmStyle = MutableStateFlow(RpmGaugeStyle.decode(prefs.getString("rpm_style", null)))

    fun setRpmStyle(style: RpmGaugeStyle) {
        rpmStyle.value = style
        runCatching { prefs.edit().putString("rpm_style", style.code).apply() }
    }

    /**
     * شكل التطبيق (زجاجي / كوكبيت / غروب). null = المستخدم لم يختر بعد، فتظهر له شاشة الاختيار عند أول تشغيل.
     * يُحفظ بين مرات التشغيل ويُغيَّر من «إضافات ← المظهر».
     */
    val look = MutableStateFlow(AppLook.decode(prefs.getString("look", null)))

    init {
        // الألوان تُقرأ من LookState، فنضبطه قبل أول إطار حتى لا يومض الشكل الافتراضي
        com.obddoctor.ui.LookState.current = look.value ?: AppLook.GLASS
    }

    fun setLook(value: AppLook) {
        look.value = value
        com.obddoctor.ui.LookState.current = value
        runCatching { prefs.edit().putString("look", value.code).apply() }
    }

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
        // أي قياس جارٍ يتوقف مع الاتصال (لا تكمل قياساً على وصلة مقطوعة)
        fuelTrimJob?.cancel()
        fuelTrimJob = null
        trimTestActive = false
        trimIdleSamples.clear()
        trimCruiseSamples.clear()
        trimDtcs = null
        fuelTrim.value = FuelTrimUi()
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
                        // أثناء قياس تعديل الوقود تتوقف القراءة العامة:
                        // أولوية الجهاز للقياس حتى لا تتأخر العينات.
                        if (trimTestActive) {
                            delay(150)
                            continue
                        }
                        val e = elm ?: break
                        val sup = supported
                        cycle++
                        // نسأل فقط عن الحساسات المعروضة فعلاً (الحالة + الحساسات المختارة)، فلا يضيع
                        // وقت الجهاز على بيانات لا يراها المستخدم.
                        val wanted = HashSet<Pid>().apply {
                            dash.value.forEach { add(it.pid) }
                            addAll(sensorSel.value)
                            // عداد الدورات الكبير في شاشة الحالة يحتاج هذه الأربعة دائماً،
                            // حتى لو أزالها الفني من العدادات أو من الحساسات المختارة
                            add(Pid.RPM); add(Pid.SPEED); add(Pid.LOAD); add(Pid.THROTTLE)
                            add(Pid.DIST_CLEAR); add(Pid.RUNTIME_CLEAR)
                            // بلاطات الشكل المختار (كوكبيت / غروب) ثابتة دائماً، فلا تُترك فارغة إن أزالها الفني من العدادات
                            look.value?.let { addAll(it.keyPids) }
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
                                // الصفوف الخامية (بلا صيغة قياسية) لا قيمة لها أصلاً:
                                // خامها السداسي هو كل ما يمكن عرضه، فلا يُتهم بأنها «قراءة صالحة»
                                newAvail[p] = if (p.hasValue) PidState.INVALID else PidState.RAW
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
        else -> extendedPeriod(p)
    }

    /**
     * وتيرة قراءة الحساسات الموسّعة (المرحلة الأولى).
     *
     * الأسرع تغيّراً (جهد الأكسجين، لامدا، ضغط البوست، الدواسة) كل دورة أو كل دورتين،
     * والبطيئة (حرارة الكتلايزر، حساسات العادم، فلتر الجسيمات) كل 20 دورة.
     * كلما زاد عدد الحساسات المختارة ثقل جهاز ELM327، فالتوقيت مضبوط لا عشوائي.
     */
    private fun extendedPeriod(p: Pid): Int = when (p.group) {
        Group.PEDAL -> 1
        Group.OXYGEN -> 2
        Group.TURBO -> 2
        Group.EGR -> 4
        Group.FUEL_AIR -> 4
        Group.EXHAUST -> 20
        Group.DIESEL -> 20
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
        // الديزل يعمل بخليط فقير متغيّر، فنسبة 14.5 لا تصلح: لا يُقدَّر استهلاكه من MAF أبداً،
        // ويُستعمل معدل الضخ (PID 5E) فقط، وإن غاب فلا رقم بدل رقم مبالَغ فيه.
        val mafUsable = if (diesel) null else maf
        val lph = if (mafUsable != null) FuelCalc.litersPerHour(mafUsable, false) else rate
        val per100 = if (speed != null) {
            when {
                mafUsable != null -> FuelCalc.litersPer100km(mafUsable, speed, false)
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
                val frame = e.readFreezeFrameData()
                val freeze = frame.values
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
                    DiagUi(done = true, error = true, freeze = freeze, freezeDtc = frame.dtc, voltage = e.moduleVoltage, vin = vin)
                } else {
                    DiagUi(
                        done = true,
                        mil = status.mil,
                        dtcCount = status.dtcCount,
                        monitorsComplete = status.monitorsComplete,
                        monitorsIncomplete = status.monitorsIncomplete,
                        readiness = status.monitors.map { it.nameRes to it.status },
                        freeze = freeze,
                        freezeDtc = frame.dtc,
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
        freeze = mapOf(
            Pid.COOLANT to 91f, Pid.LOAD to 47.5f, Pid.SPEED to 62f, Pid.RPM to 2150f,
            Pid.SHORT_TRIM to 9.4f, Pid.LONG_TRIM to 13.3f, Pid.VOLTS to 14.1f,
        ),
        freezeDtc = "P0171",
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
        val f = sessionStore.csvFileOrNull(id) ?: return null
        return if (f.exists()) f else null
    }

    /** عيّنات جلسة محفوظة، لإعادة رسم المخطط من ملفها. */
    fun sessionSamples(id: String): List<LogSample> {
        val meta = sessionStore.load(id) ?: return emptyList()
        val f = sessionStore.csvFileOrNull(id) ?: return emptyList()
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
            // القيم الحية لحظة الالتقاط: تُستعمل في جدول «قبل / بعد» بتقرير الإصلاح
            live = KEY_LIVE_PIDS.mapNotNull { p -> live.value[p]?.let { p.name to it } }.toMap(),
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

    // ------------------------------------------------- الزبائن وأوامر العمل

    /** يحفظ بيانات الزبون وأمر العمل لسيارة (النصوص تُنظَّف في المخزن). */
    fun updateJob(
        vin: String,
        customerName: String,
        customerPhone: String,
        plate: String,
        mileageKm: Long,
        status: JobStatus,
        techNotes: String,
        workDone: String,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val old = vehicleStore.find(vin)
            val saved = runCatching {
                vehicleStore.updateJob(
                    vin, customerName, customerPhone, plate, mileageKm,
                    status, techNotes, workDone, now,
                )
            }.getOrNull()
            if (saved != null) {
                // حدث الشغل: يُسجَّل فقط عند تغيّر المرحلة فعلاً
                JobEventRecorder.recordIfChanged(old?.jobStatus, saved.jobStatus, now, saved.vin)
                    ?.let { jobEventStore.append(it) }
                // قراءة العدّاد: تُضاف تلقائياً إن كانت مختلفة وأحدث من آخر قراءة
                recordOdometer(saved.vin, saved.mileageKm, now)
            }
            vehicles.value = vehicleStore.list()
            jobEvents.value = jobEventStore.list()
            odometerReadings.value = reminderStore.readings()
        }
    }

    /**
     * يضيف قراءة عداد تلقائياً عند حفظ الشغل.
     *
     * القراءة الأقل من آخر قراءة لا تُحفظ هنا: تحتاج موافقة صريحة من الفني
     * (تصحيح) فتُضاف من شاشة التذكيرات بعد التأكيد.
     */
    private fun recordOdometer(vin: String, km: Long, now: Long) {
        val last = reminderStore.latestReading(vin)
        // القراءة الأقل من آخر قراءة لا تُحفظ هنا: تحتاج موافقة صريحة من الفني
        if (!OdometerPolicy.autoAdd(last, km)) return
        reminderStore.saveReading(OdometerReading(Ids.newId("odo", now), vin, km, now))
    }

    /** ينقل أمر العمل إلى المرحلة التالية بضغطة واحدة (يبقي بقية البيانات كما هي). */
    fun advanceJob(vin: String) {
        val v = vehicles.value.firstOrNull { VehicleStore.normalize(it.vin) == VehicleStore.normalize(vin) } ?: return
        val next = v.jobStatus.next() ?: return
        updateJob(v.vin, v.customerName, v.customerPhone, v.plate, v.mileageKm, next, v.techNotes, v.workDone)
    }

    /** يضيف سيارة يدوياً (لسيارة لا تعطي رقم هيكل). [onDone] يُستدعى على الخيط الرئيسي بالملف الجديد أو null. */
    fun addManualVehicle(title: String, onDone: (VehicleProfile?) -> Unit) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                runCatching { vehicleStore.addManual(title, System.currentTimeMillis()) }.getOrNull()
                    .also { vehicles.value = vehicleStore.list() }
            }
            onDone(created)
        }
    }

    // ----------------------------------------------------------- الورشة

    /** يحفظ اسم الورشة وهاتفها وعنوانها واسم الفني (الشعار يُدار بدالتيه المستقلتين). */
    fun saveWorkshop(name: String, phone: String, address: String, techName: String = workshop.value.techName) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = runCatching {
                workshopStore.save(
                    workshop.value.copy(name = name, phone = phone, address = address, techName = techName),
                )
            }.getOrNull()
            if (saved != null) workshop.value = saved
        }
    }

    // ------------------------------------------------------------ التذكيرات

    /** تفضيلات التذكيرات (إشعارات + آخر نسخة احتياطية): لا تدخل النسخة الاحتياطية. */
    private val reminderPrefs: ReminderPrefs by lazy { ReminderPrefs(getApplication<Application>()) }

    /** عمليات التذكيرات (منطقها في [ReminderController]). */
    private val reminderController: ReminderController by lazy { ReminderController(reminderStore) }

    /** هل التذكير بالإشعار مفعّل؟ */
    val reminderNotificationsEnabled = MutableStateFlow(false)

    /** حالة تذكير النسخة الاحتياطية (لشريط التنبيه في شاشة النسخ). */
    val backupReminder = MutableStateFlow(BackupReminderStatus(BackupReminderState.DISABLED, null))

    /** وقت آخر نسخة احتياطية **ناجحة** (epoch millis) أو null. */
    val backupLastAt = MutableStateFlow<Long?>(null)

    /** هل تذكير النسخة الاحتياطية مفعّل؟ */
    val backupReminderEnabled = MutableStateFlow(false)

    /** ينفّذ عملية على التذكيرات ثم يحدّث القائمة. */
    private fun withReminders(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { block() }
            reminders.value = reminderStore.reminders()
        }
    }

    /** يحفظ تذكيراً. */
    fun saveReminder(reminder: Reminder) = withReminders { reminderController.save(reminder) }

    /** يحذف تذكيراً. */
    fun deleteReminder(id: String) = withReminders { reminderController.delete(id) }

    /** يؤجل تذكيراً (لا يغيّر الاستحقاق الأصلي). */
    fun snoozeReminder(reminder: Reminder, days: Long) = withReminders {
        reminderController.snooze(reminder, LocalDate.now().toEpochDay(), days)
    }

    /** يستبعد تذكيراً. */
    fun dismissReminder(reminder: Reminder) = withReminders { reminderController.dismiss(reminder) }

    /** «تم وجدّد»: يقفل التذكير وينشئ دورة جديدة. */
    fun renewReminder(reminder: Reminder, newBaseKm: Long?) = withReminders {
        val now = System.currentTimeMillis()
        reminderController.renew(reminder, newBaseKm, LocalDate.now().toEpochDay(), now, Ids.newId("rem", now))
    }

    /** يضيف قراءة عداد (الأقل من آخر قراءة يحتاج موافقة صريحة). */
    fun saveOdometerReading(vin: String, km: Long, approved: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val last = reminderStore.latestReading(vin)
            if (!OdometerPolicy.autoAdd(last, km) && !(approved && OdometerPolicy.needsApproval(last, km))) return@launch
            val now = System.currentTimeMillis()
            runCatching { reminderStore.saveReading(OdometerReading(Ids.newId("odo", now), vin, km, now)) }
            odometerReadings.value = reminderStore.readings()
        }
    }

    /** يفعّل أو يوقف التذكير بالإشعار (يعمل الإيقاف بلا أي إذن). */
    fun setReminderNotifications(enabled: Boolean) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                reminderPrefs.notificationsEnabled = enabled
                if (enabled) ReminderWorker.schedule(app) else ReminderWorker.cancel(app)
            }
            reminderNotificationsEnabled.value = enabled
        }
    }

    /** يضبط تذكير النسخة الاحتياطية (لا يدخل النسخة الاحتياطية). */
    fun setBackupReminder(enabled: Boolean, intervalDays: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = reminderPrefs
                if (enabled && !prefs.backupReminderEnabled) prefs.backupEnabledAt = LocalDate.now().toEpochDay()
                prefs.backupIntervalDays = intervalDays.coerceIn(1, 365)
                prefs.backupReminderEnabled = enabled
            }
            refreshBackupReminder()
        }
    }

    /** يسجّل وقت آخر نسخة بعد نجاح الكتابة فقط. */
    fun recordBackupWritten(now: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { reminderPrefs.lastBackupAt = now }
            refreshBackupReminder()
        }
    }

    /** يعيد حساب حالة تذكير النسخة الاحتياطية. */
    private fun refreshBackupReminder() {
        val zone = ZoneId.systemDefault()
        val hasData = vehicles.value.isNotEmpty() || documents.value.isNotEmpty() ||
            reminders.value.isNotEmpty() || faultLog.value.isNotEmpty()
        backupLastAt.value = reminderPrefs.lastBackupAt
        backupReminderEnabled.value = reminderPrefs.backupReminderEnabled
        backupReminder.value = BackupReminder.status(
            today = LocalDate.now(zone).toEpochDay(),
            lastBackupAt = reminderPrefs.lastBackupAt?.let {
                java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay()
            },
            enabledAt = reminderPrefs.backupEnabledAt,
            intervalDays = reminderPrefs.backupIntervalDays,
            hasData = hasData,
            enabled = reminderPrefs.backupReminderEnabled,
        )
    }

    /** عمليات المستندات (منطقها في [DocumentController]). */
    private val documentController: DocumentController by lazy {
        DocumentController(documentStore, vehicleStore)
    }

    /** ينفّذ عملية على المستندات ثم يحدّث القائمة. */
    private fun <T> withDocuments(block: () -> T, onDone: (T?) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { block() }.getOrNull() }
            documents.value = documentStore.list()
            onDone(res)
        }
    }

    /** يحفظ مسودة مستند (المستند الصادر لا يُعدَّل). */
    fun saveDocument(doc: WorkDocument, onDone: (WorkDocument?) -> Unit) =
        withDocuments({ documentController.saveDraft(doc) }, onDone)

    /** يصدر مستنداً: يمنعه رقماً وتاريخ إصدار ولقطة الزبون والسيارة. */
    fun issueDocument(doc: WorkDocument, onDone: (WorkDocument?) -> Unit) =
        withDocuments({ documentController.issue(doc, System.currentTimeMillis(), ZoneId.systemDefault()) }, onDone)

    /** يغيّر حالة مستند (قبول/رفض/دفع). */
    fun setDocumentStatus(doc: WorkDocument, status: WorkDocStatus, onDone: (WorkDocument?) -> Unit) =
        withDocuments({ documentController.changeStatus(doc, status, System.currentTimeMillis()) }, onDone)

    /** يلغي مستنداً بسبب (لا ملغى بلا سبب). */
    fun voidDocument(doc: WorkDocument, reason: String, onDone: (WorkDocument?) -> Unit) =
        withDocuments({ documentController.void(doc, reason, System.currentTimeMillis()) }, onDone)

    /** يحذف مسودة (لا حذف لمستند صادر). */
    fun deleteDocument(doc: WorkDocument, onDone: (Boolean) -> Unit) =
        withDocuments({ documentController.delete(doc) }) { ok -> onDone(ok == true) }

    /** يحوّل عرض سعر مقبولاً إلى فاتورة مسودة جديدة. */
    fun convertQuoteToInvoice(doc: WorkDocument, onDone: (WorkDocument?) -> Unit) =
        withDocuments({ documentController.convertToInvoice(doc, System.currentTimeMillis()) }, onDone)

    /** ملف شعار الورشة إن وُجد فعلاً (الاسم وحده في الإعدادات لا يكفي: الملف قد يُحذف). */
    fun workshopLogoFile(): File? = logoFile.takeIf { workshop.value.logoStamp > 0 && it.exists() }

    /** يستورد صورة الشعار من [uri]. [onResult] يُستدعى على الخيط الرئيسي (true = نجح). */
    fun setWorkshopLogo(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val imported = WorkshopLogo.import(getApplication<Application>(), uri, logoFile)
                if (imported) {
                    runCatching {
                        workshop.value = workshopStore.save(workshop.value.copy(logoStamp = System.currentTimeMillis()))
                    }
                }
                imported
            }
            onResult(ok)
        }
    }

    fun clearWorkshopLogo() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { logoFile.delete() }
            runCatching { workshop.value = workshopStore.save(workshop.value.copy(logoStamp = 0L)) }
        }
    }

    // ------------------------------------------------------ قوائم الفحص الفني

    /** بنود قالب الفحص: المُعدّلة إن وُجدت وإلا الافتراضية. */
    fun checklistItems(template: ChecklistTemplate): List<ChecklistItem> =
        checklistStore.templateItems(template)

    /** يحفظ بنود قالب بعد تعديلها (إضافة أو حذف أو إعادة ترتيب). */
    fun saveChecklistTemplate(template: ChecklistTemplate, items: List<ChecklistItem>) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { checklistStore.saveTemplate(template, items) }
            checklistTemplates.value = loadChecklistTemplates()
        }
    }

    /** يرجّع القالب إلى بنوده الافتراضية. */
    fun resetChecklistTemplate(template: ChecklistTemplate) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { checklistStore.resetTemplate(template) }
            checklistTemplates.value = loadChecklistTemplates()
        }
    }

    /** يحفظ نتيجة قائمة فحص (لكل سيارة ولكل قالب). */
    fun saveChecklist(
        vin: String,
        template: ChecklistTemplate,
        entries: List<ChecklistEntry>,
        techName: String = workshop.value.techName,
    ) {
        val now = System.currentTimeMillis()
        val run = ChecklistRun(
            id = "chk_" + now + "_" + UUID.randomUUID().toString().take(6),
            vin = vin,
            template = template,
            timestamp = now,
            entries = entries,
            techName = techName,
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { checklistStore.saveRun(run) }
            checklistRuns.value = checklistStore.allRuns()
        }
    }

    /** أحدث قائمة فحص محفوظة لسيارة وقالب. */
    fun latestChecklist(vin: String, template: ChecklistTemplate): ChecklistRun? =
        checklistStore.latestRun(vin, template)

    /** بنود القوالب كما هي محفوظة الآن. */
    private fun loadChecklistTemplates(): Map<ChecklistTemplate, List<ChecklistItem>> {
        val out = LinkedHashMap<ChecklistTemplate, List<ChecklistItem>>()
        ChecklistTemplate.entries.forEach { out[it] = checklistStore.templateItems(it) }
        return out
    }

    /** البنود الافتراضية لكل قالب (نصوص من الموارد بلغة التطبيق). */
    private fun defaultChecklistItems(template: ChecklistTemplate): List<ChecklistItem> {
        val arr = when (template) {
            ChecklistTemplate.PRE_SALE -> R.array.chk_default_pre_sale
            ChecklistTemplate.POST_REPAIR -> R.array.chk_default_post_repair
        }
        return strArray(arr).mapIndexed { index, text ->
            ChecklistItem(template.key + "_" + (index + 1), text, index)
        }
    }

    /** مصفوفة نصوص بلغة التطبيق المختارة (لا بلغة النظام). */
    private fun strArray(id: Int): Array<String> {
        val app = getApplication<Application>()
        val tag = LocalePrefs.saved(app)
        if (tag.isNullOrBlank()) return app.resources.getStringArray(id)
        val cfg = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return app.createConfigurationContext(cfg).resources.getStringArray(id)
    }

    // ----------------------------------------------- اختبار البطارية والمولد

    /** يقرأ الجهد مرة واحدة من الجهاز المتصل (null إن لم يوجد اتصال أو فشلت القراءة). */
    suspend fun readVolts(): Float? {
        val e = elm ?: return null
        return runCatching { e.readPidRaw(Pid.VOLTS).first }.getOrNull()
    }

    /**
     * يأخذ عيّنات الجهد بأسرع ما يمكن (لمحظة التقليب) ويمرّر كل عينة.
     *
     * كثير من أجهزة ELM327 تبطئ أثناء التقليب أو تنقطع: نتوقّف عند أول خطأ
     * بدل أن يسقط التطبيق، ويبقى أقل جهد رأيناه صالحاً.
     */
    suspend fun sampleVolts(onSample: (Float?) -> Unit) {
        val e = elm ?: return
        try {
            while (currentCoroutineContext().isActive) {
                if (elm !== e) break
                val v = runCatching { e.readPidRaw(Pid.VOLTS).first }.getOrNull()
                onSample(v)
                delay(40)
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            // انقطاع أثناء التقليب: نُعلم المستخدم بنهاية المراقبة
            onSample(null)
        }
    }

    /** يحفظ نتيجة اختبار البطارية والمولد مع السيارة. */
    fun saveBatteryResult(result: BatteryResult) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { batteryStore.save(result) }
            batteryResults.value = batteryStore.list()
        }
    }

    /** نتائج اختبار البطارية والمولد لسيارة (الأحدث أولاً). */
    fun batteryFor(vin: String): List<BatteryResult> = batteryStore.forVehicle(vin)

    // ----------------------------------------------- تحليل تعديل الوقود

    /** مهمة القياس الجاري (تُلغى عند قطع الاتصال أو إلغاء المستخدم). */
    private var fuelTrimJob: Job? = null

    /**
     * أثناء قياس تعديل الوقود تتوقف القراءة العامة.
     *
     * القراءة العامة تستهلك وقت الجهاز (كل أمر رحلة ذهاب وإياب)، فتنافس
     * مع قياس التعديلات وتُفسد دقته. الأولوية للقياس أثناء تشغيله.
     */
    @Volatile
    private var trimTestActive = false

    /** عينات الخطوة الأولى (اللاحم). */
    private val trimIdleSamples = ArrayList<TrimSample>()

    /** عينات الخطوة الثانية (سرعة ثابتة). */
    private val trimCruiseSamples = ArrayList<TrimSample>()

    /** أكواد الأعطال المخزنة (تُقرأ مرة واحدة قبل الحكم). null = لم تُقرأ. */
    private var trimDtcs: List<String>? = null

    /**
     * الفحص المبدئي: هل السيارة تصلح للتحليل؟ (ديزل أو بلا تعديل وقود)
     * مع قراءة حرارة الماء وحالة الحلقة المغلقة.
     */
    fun prepareFuelTrim() {
        // لا نمسح قياساً جارياً ولا نتيجة جاهزة (إعادة فتح الشاشة مثلاً)
        val cur = fuelTrim.value
        if (cur.stage == FuelTrimStage.RECORDING || cur.stage == FuelTrimStage.RESULT) return
        // بين الخطوتين (انتهى اللاحم وننتظر السرعة الثابتة): إعادة فتح الشاشة لا تمسح ما جُمع
        if (cur.stage == FuelTrimStage.IDLE && cur.step == TrimStep.CRUISE && trimIdleSamples.isNotEmpty()) return
        val e = elm
        if (e == null) {
            fuelTrim.value = FuelTrimUi(stage = FuelTrimStage.ERROR, errorRes = R.string.ft_need_connection)
            return
        }
        viewModelScope.launch {
            try {
                val diesel = isDiesel()
                val sup = supported
                // خريطة الدعم قد لا تُقرأ: عندئذ نجرّب القراءة ونحكم على النتيجة
                val trimSupported = sup == null ||
                    (sup.contains(Pid.SHORT_TRIM.id) && sup.contains(Pid.LONG_TRIM.id))
                val coolant = e.readPidRaw(Pid.COOLANT).first
                val status = e.readPidRaw(Pid.FUEL_SYSTEM_1).first?.toInt()
                // البنك الثاني: نفس شرط القياس (أعلنته الوحدة أو لم تُقرأ خريطة الدعم).
                // نقرأ حالته وتعديله القصير معاً، لأن حالته لا تُعتمد إلا مع تعديلاته في العينة نفسها.
                val tryBank2 = sup == null || sup.contains(Pid.SHORT_TRIM_B2.id)
                val stftB2 = if (tryBank2) e.readPidRaw(Pid.SHORT_TRIM_B2).first else null
                val status2 = if (tryBank2 && (sup == null || sup.contains(Pid.FUEL_SYSTEM_2.id))) {
                    e.readPidRaw(Pid.FUEL_SYSTEM_2).first?.toInt()
                } else {
                    null
                }
                val (loop, _) = FuelTrimAnalysis.loopStateOf(
                    listOf(
                        TrimSample(
                            0L, 0f, coolant,
                            stftBank2 = stftB2,
                            fuelStatus = status,
                            fuelStatusBank2 = status2,
                        ),
                    ),
                )
                fuelTrim.value = FuelTrimUi(
                    stage = FuelTrimStage.IDLE,
                    diesel = diesel,
                    trimSupported = trimSupported,
                    coolantC = coolant,
                    loopState = loop,
                )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (elm === e) lost() else {
                    fuelTrim.value = FuelTrimUi(stage = FuelTrimStage.ERROR, errorRes = R.string.ft_read_failed)
                }
            }
        }
    }

    /**
     * يبدأ قياس خطوة (تباطؤ أو سرعة ثابتة).
     *
     * العينات خارج نطاق الدورات تُهمَل ولا تُحسب، والقياس ينتهي بعد
     * [FuelTrimConfig.STEP_MIN_MS] إن كثرت العينات الصالحة، أو عند
     * [FuelTrimConfig.STEP_MAX_MS] على أي حال.
     */
    fun startFuelTrimStep(step: TrimStep) {
        val e = elm ?: return
        if (fuelTrimJob?.isActive == true) return
        val ui = fuelTrim.value
        // ديزل أو بلا تعديل وقود: لا قياس أصلاً
        if (ui.diesel || !ui.trimSupported) return
        // قياس جديد من أوله: لا نعيد استعمال أكواد قُرئت في قياس سابق (قد تكون مُسحت أو لسيارة أخرى)
        if (step == TrimStep.IDLE) {
            trimDtcs = null
            trimCruiseSamples.clear()
        }

        fuelTrimJob = viewModelScope.launch {
            trimTestActive = true
            val collected = ArrayList<TrimSample>()
            var discarded = 0
            var failures = 0
            val started = System.currentTimeMillis()
            var failed = false
            try {
                fuelTrim.update {
                    it.copy(
                        stage = FuelTrimStage.RECORDING,
                        step = step,
                        elapsedMs = 0L,
                        samples = 0,
                        discarded = 0,
                        warningRes = null,
                        errorRes = null,
                        stepSamples = emptyList(),
                        result = null,
                    )
                }
                while (isActive) {
                    val elapsed = System.currentTimeMillis() - started
                    val sample = readTrimSample(e, elapsed)
                    if (sample == null) {
                        // قراءة فاشلة: نعيد المحاولة، وبعد ثلاث محاولات متتالية نوقف
                        failures++
                        if (failures >= 3) {
                            fuelTrim.update {
                                it.copy(stage = FuelTrimStage.ERROR, errorRes = R.string.ft_read_failed)
                            }
                            failed = true
                            break
                        }
                        delay(FuelTrimConfig.SAMPLE_INTERVAL_MS)
                        continue
                    }
                    failures = 0
                    val range = FuelTrimConfig.rpmRange(step)
                    if (sample.rpm < range.start || sample.rpm > range.endInclusive) {
                        // خارج النطاق: العينة مهملة ولا تدخل في المتوسط
                        discarded++
                        fuelTrim.update {
                            it.copy(
                                elapsedMs = elapsed,
                                discarded = discarded,
                                rpm = sample.rpm,
                                coolantC = sample.coolantC,
                                warningRes = R.string.ft_rpm_out_of_range,
                            )
                        }
                    } else {
                        collected += sample
                        fuelTrim.update {
                            it.copy(
                                elapsedMs = elapsed,
                                samples = FuelTrimAnalysis.trimSampleCount(collected),
                                discarded = discarded,
                                rpm = sample.rpm,
                                coolantC = sample.coolantC,
                                stft = sample.stft,
                                ltft = sample.ltft,
                                stftBank2 = sample.stftBank2,
                                ltftBank2 = sample.ltftBank2,
                                loopState = FuelTrimAnalysis.loopStateOf(listOf(sample)).first,
                                stepSamples = collected.toList(),
                                warningRes = null,
                            )
                        }
                        if (elapsed >= FuelTrimConfig.STEP_MIN_MS &&
                            FuelTrimAnalysis.trimSampleCount(collected) >= FuelTrimConfig.MIN_SAMPLES
                        ) break
                    }
                    if (elapsed >= FuelTrimConfig.STEP_MAX_MS) break
                    delay(FuelTrimConfig.SAMPLE_INTERVAL_MS)
                }
                if (failed) return@launch

                if (FuelTrimAnalysis.trimSampleCount(collected) < FuelTrimConfig.MIN_SAMPLES) {
                    fuelTrim.update {
                        it.copy(stage = FuelTrimStage.ERROR, errorRes = R.string.ft_insufficient_samples)
                    }
                    return@launch
                }

                if (step == TrimStep.IDLE) {
                    trimIdleSamples.clear()
                    trimIdleSamples.addAll(collected)
                    // الخطوة التالية: السرعة الثابتة
                    fuelTrim.update {
                        it.copy(
                            stage = FuelTrimStage.IDLE,
                            step = TrimStep.CRUISE,
                            warningRes = null,
                            errorRes = null,
                            stepSamples = emptyList(),
                        )
                    }
                    return@launch
                }

                trimCruiseSamples.clear()
                trimCruiseSamples.addAll(collected)
                // الأكواد المخزنة تُقرأ مرة واحدة: نحتاجها لملاحظة «التعديلات طبيعية لكن في أكواد»
                if (trimDtcs == null) {
                    trimDtcs = runCatching { e.readDtcs("03") }.getOrNull()
                }
                val result = FuelTrimAnalysis.analyze(
                    TrimRun(
                        idle = trimIdleSamples.toList(),
                        cruise = trimCruiseSamples.toList(),
                        diesel = isDiesel(),
                        trimSupported = fuelTrim.value.trimSupported,
                        dtcCount = trimDtcs?.size,
                        dtcCodes = trimDtcs.orEmpty(),
                    ),
                )
                fuelTrim.update {
                    it.copy(
                        stage = FuelTrimStage.RESULT,
                        result = result,
                        allSamples = trimIdleSamples.toList() + trimCruiseSamples.toList(),
                        stepSamples = emptyList(),
                        warningRes = null,
                        errorRes = null,
                    )
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (elm === e) lost() else {
                    fuelTrim.value = FuelTrimUi(stage = FuelTrimStage.ERROR, errorRes = R.string.ft_read_failed)
                }
            } finally {
                trimTestActive = false
            }
        }
    }

    /**
     * يقرأ عيّنة واحدة: دورات، حرارة ماء، تعديلات الوقود، وحالة نظام الوقود.
     * يرجع null إن تعذّرت قراءة الدورات (أساس العيّنة).
     */
    private suspend fun readTrimSample(e: Elm327, elapsed: Long): TrimSample? {
        val sup = supported
        val pids = ArrayList<Pid>()
        pids += Pid.RPM
        pids += Pid.COOLANT
        pids += Pid.SHORT_TRIM
        pids += Pid.LONG_TRIM
        // البنك الثاني: إن أعلنته الوحدة أو لم تُقرأ خريطة الدعم فنجرّبه
        if (sup == null || sup.contains(Pid.SHORT_TRIM_B2.id)) {
            pids += Pid.SHORT_TRIM_B2
            pids += Pid.LONG_TRIM_B2
        }
        pids += Pid.FUEL_SYSTEM_1
        if (sup == null || sup.contains(Pid.FUEL_SYSTEM_2.id)) pids += Pid.FUEL_SYSTEM_2

        val res = e.readPids(pids).toMap()
        val rpm = res[Pid.RPM]?.first ?: return null
        return TrimSample(
            elapsedMs = elapsed,
            rpm = rpm,
            coolantC = res[Pid.COOLANT]?.first,
            stft = res[Pid.SHORT_TRIM]?.first,
            ltft = res[Pid.LONG_TRIM]?.first,
            stftBank2 = res[Pid.SHORT_TRIM_B2]?.first,
            ltftBank2 = res[Pid.LONG_TRIM_B2]?.first,
            fuelStatus = res[Pid.FUEL_SYSTEM_1]?.first?.toInt(),
            fuelStatusBank2 = res[Pid.FUEL_SYSTEM_2]?.first?.toInt(),
        )
    }

    /**
     * يلغي القياس الجاري ويمسح ما جُمع.
     *
     * التصفير يمسح أيضاً معلومات السيارة (ديزل، دعم التعديل، حرارة الماء، حالة الحلقة)،
     * فإن كان الاتصال قائماً نعيد الفحص المبدئي حتى لا يختفي تحذير الديزل ويُفتح زر «ابدأ».
     */
    fun cancelFuelTrim() {
        fuelTrimJob?.cancel()
        fuelTrimJob = null
        trimTestActive = false
        trimIdleSamples.clear()
        trimCruiseSamples.clear()
        trimDtcs = null
        fuelTrim.value = FuelTrimUi()
        if (conn.value is Conn.Connected) prepareFuelTrim()
    }

    /**
     * يحفظ نتيجة التحليل مع السيارة.
     *
     * [fallbackVin] يُستعمل إن لم تعطِ السيارة رقم هيكل (بعض السيارات لا تعطي).
     * [phase] مرحلة القياس (قبل الإصلاح / بعده / بلا تصنيف): القياس بلا
     * تصنيف لا يدخل في مقارنة «قبل / بعد».
     */
    fun saveFuelTrimResult(fallbackVin: String = "", phase: MeasurePhase = MeasurePhase.UNSET) {
        val r = fuelTrim.value.result ?: return
        val vin = car.value?.vin?.takeIf { it.isNotBlank() } ?: fallbackVin
        val record = FuelTrimRecord(
            id = "ftr_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().take(6),
            vin = vin,
            timestamp = System.currentTimeMillis(),
            verdict = r.verdict,
            severity = r.severity,
            loopState = r.loopState,
            blockReason = r.blockReason,
            causes = r.causes,
            dtcCount = r.dtcCount,
            dtcCodes = r.dtcCodes,
            coolantC = r.coolantC,
            banks = r.banks,
            samples = fuelTrim.value.allSamples,
            phase = phase,
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { fuelTrimStore.save(record) }
            fuelTrimResults.value = fuelTrimStore.list()
        }
    }

    /** نتائج تحليل تعديل الوقود لسيارة (الأحدث أولاً). */
    fun fuelTrimFor(vin: String): List<FuelTrimRecord> = fuelTrimStore.forVehicle(vin)

    /** أحدث نتيجة تحليل تعديل الوقود لسيارة. */
    fun latestFuelTrim(vin: String): FuelTrimRecord? = fuelTrimStore.latest(vin)

    // ----------------------------------------------------- النسخ الاحتياطي

    /**
     * يصدّر نسخة من كل بيانات التطبيق (في خيط IO) ويمرّر نصها للواجهة
     * لتكتبه في الملف الذي يختاره المستخدم.
     */
    fun exportBackup(password: String?, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { backupManager.export(backupSettings(), appVersion(), password) }.getOrNull()
            }
            onDone(text)
        }
    }

    /** يستورد نسخة: يفحصها ثم يطبّقها (دمج أو استبدال الكل). */
    fun importBackup(text: String, password: String?, mode: ImportMode, onDone: (ImportOutcome) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { backupManager.import(text, password, mode) }
                    .getOrElse { ImportOutcome.Failed(BackupProblem.CORRUPT, it.message.orEmpty()) }
            }
            if (outcome is ImportOutcome.Done) {
                applyBackupSettings(outcome.settings)
                refreshStores()
            }
            onDone(outcome)
        }
    }

    /** يعيد قراءة كل المخازن وتحديث الواجهة بعد استيراد. */
    private fun refreshStores() {
        runCatching { sessions.value = sessionStore.list() }
        runCatching { faultLog.value = faultLogStore.list() }
        runCatching { vehicles.value = vehicleStore.list() }
        runCatching { workshop.value = workshopStore.load() }
        runCatching { checklistRuns.value = checklistStore.allRuns() }
        runCatching { checklistTemplates.value = loadChecklistTemplates() }
        runCatching { batteryResults.value = batteryStore.list() }
        runCatching { fuelTrimResults.value = fuelTrimStore.list() }
        runCatching { documents.value = documentStore.list() }
        runCatching { reminders.value = reminderStore.reminders() }
        runCatching { odometerReadings.value = reminderStore.readings() }
        runCatching { jobEvents.value = jobEventStore.list() }
        refreshBackupReminder()
    }

    /** إعدادات التطبيق كما تُصدَّر في النسخة. */
    private fun backupSettings(): BackupSettings = BackupSettings(
        units = settings.value.units.encode(),
        thresholds = Thresholds.encode(settings.value.thresholds),
        alertsEnabled = settings.value.alertsEnabled,
        alertSound = settings.value.alertSound,
        alertVibrate = settings.value.alertVibrate,
        wifiHost = settings.value.wifiHost,
        wifiPort = settings.value.wifiPort,
        dashLayout = DashLayout.encode(dash.value),
        sensors = sensorSel.value.joinToString(",") { it.name },
    )

    /** يطبّق إعدادات وردت من نسخة (بعد نجاح الاستيراد). */
    private fun applyBackupSettings(s: BackupSettings?) {
        if (s == null) return
        val units = UnitPrefs.decode(s.units)
        val thresholds = Thresholds.decode(s.thresholds)
        settings.update { cur ->
            cur.copy(
                units = units ?: cur.units,
                thresholds = thresholds ?: cur.thresholds,
                alertsEnabled = s.alertsEnabled,
                alertSound = s.alertSound,
                alertVibrate = s.alertVibrate,
                wifiHost = s.wifiHost.ifBlank { cur.wifiHost },
                wifiPort = s.wifiPort.ifBlank { cur.wifiPort },
            )
        }
        runCatching {
            prefs.edit()
                .putString("units", s.units)
                .putString("thresholds", s.thresholds)
                .putBoolean("alerts_on", s.alertsEnabled)
                .putBoolean("alert_sound", s.alertSound)
                .putBoolean("alert_vibrate", s.alertVibrate)
                .putString("wifi_host", s.wifiHost)
                .putString("wifi_port", s.wifiPort)
                .putString("layout", s.dashLayout)
                .putString("sensors", s.sensors)
                .apply()
        }
        runCatching { DashLayout.decode(s.dashLayout) }.getOrNull()?.let { dash.value = it }
        val pids = s.sensors.split(',').mapNotNull { n -> Pid.entries.firstOrNull { it.name == n } }.distinct()
        if (pids.isNotEmpty()) sensorSel.value = pids
    }

    /** إصدار التطبيق كما هو في حزمة النظام (يكتب في ترويسة النسخة). */
    private fun appVersion(): String {
        val app = getApplication<Application>()
        return runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
    }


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
            runCatching { workshop.value = workshopStore.load() }
            runCatching { checklistRuns.value = checklistStore.allRuns() }
            runCatching { checklistTemplates.value = loadChecklistTemplates() }
            runCatching { batteryResults.value = batteryStore.list() }
            runCatching { fuelTrimResults.value = fuelTrimStore.list() }
            runCatching { documents.value = documentStore.list() }
            runCatching { reminders.value = reminderStore.reminders() }
            runCatching { odometerReadings.value = reminderStore.readings() }
            runCatching { jobEvents.value = jobEventStore.list() }
            runCatching { reminderNotificationsEnabled.value = reminderPrefs.notificationsEnabled }
            runCatching { refreshBackupReminder() }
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
