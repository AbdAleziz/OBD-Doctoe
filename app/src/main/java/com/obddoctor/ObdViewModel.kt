package com.obddoctor

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obddoctor.obd.DashItem
import com.obddoctor.obd.DashLayout
import com.obddoctor.obd.Ecu
import com.obddoctor.obd.Elm327
import com.obddoctor.obd.Pid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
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
    val readiness: List<Pair<String, Int>> = emptyList(),
    val freeze: Map<Pid, Float> = emptyMap(),
    val voltage: Float? = null,
    val vin: String? = null,
    /** جاهزية دورة القيادة الحالية (0141)؛ null = غير متاح. */
    val thisCycle: List<Pair<String, Int>>? = null,
    /** نتائج الوضع 06؛ null = السيارة لا تدعمه. */
    val tests: List<Elm327.MonitorTest>? = null,
    /** عدّادات الأداء (09 08)؛ null = غير متاحة. */
    val counters: List<Pair<String, Int>>? = null,
    /** بيانات التشغيل من الوضع 01. */
    val opData: Map<Pid, Float> = emptyMap(),
    /** عدد اختبارات الخدمة المدعومة في الوضع 08 (للعرض فقط، لا تُنفَّذ)؛ null = غير متاح. */
    val serviceCount: Int? = null,
)

data class Settings(
    val demo: Boolean = false,
    val mph: Boolean = false,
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

    private fun str(id: Int): String = getApplication<Application>().getString(id)

    val conn = MutableStateFlow<Conn>(Conn.Idle)
    val paired = MutableStateFlow<List<Paired>>(emptyList())
    val live = MutableStateFlow<Map<Pid, Float>>(emptyMap())
    val available = MutableStateFlow<Map<Pid, PidState>>(emptyMap())
    val rawHex = MutableStateFlow<Map<Pid, String>>(emptyMap())
    val faults = MutableStateFlow(FaultUi())
    val diag = MutableStateFlow(DiagUi())
    val settings = MutableStateFlow(Settings())
    val ecu = MutableStateFlow(Ecu.ENGINE)

    private val prefs by lazy { getApplication<Application>().getSharedPreferences("dash", 0) }

    /** عناصر شاشة الحالة بالترتيب الذي اختاره المستخدم (محفوظة بين مرات التشغيل). */
    val dash = MutableStateFlow(
        runCatching { DashLayout.decode(prefs.getString("layout", null)) }.getOrNull() ?: DashLayout.DEFAULT,
    )

    fun setDash(items: List<DashItem>) {
        dash.value = items
        runCatching { prefs.edit().putString("layout", DashLayout.encode(items)).apply() }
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
    fun connectBluetooth(p: Paired) = connect(p.name, "bt_" + p.address) { proto ->
        val adapter = getApplication<Application>().getSystemService(BluetoothManager::class.java).adapter
        // التطبيق لا يبدأ بحثاً عن أجهزة أصلاً، وcancelDiscovery() تتطلب صلاحية BLUETOOTH_SCAN على
        // أندرويد 12+ (غير مطلوبة هنا)، فنتجاهل الاستثناء بدل أن يفشل الاتصال كله.
        runCatching { adapter.cancelDiscovery() }
        val device = adapter.getRemoteDevice(p.address)
        var socket = device.createRfcommSocketToServiceRecord(SPP)
        try {
            socket.connect()
        } catch (e: IOException) {
            runCatching { socket.close() }   // لا نترك المقبس مفتوحاً عند الفشل
            // كثير من أجهزة ELM327 الرخيصة ترفض القناة الآمنة: نجرّب غير الآمنة قبل الاستسلام
            socket = device.createInsecureRfcommSocketToServiceRecord(SPP)
            try {
                socket.connect()
            } catch (e2: IOException) {
                runCatching { socket.close() }
                throw e2
            }
        }
        val s = socket
        Elm327(s.inputStream, s.outputStream, { runCatching { s.close() } }, proto)
    }

    @Suppress("DEPRECATION")
    fun connectWifi() = connect(str(R.string.conn_wifi), "wifi_" + settings.value.wifiHost.trim()) { proto ->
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
        socket.connect(InetSocketAddress(host, port), 6000)
        // بدون هذا تجمّع خوارزمية Nagle الأوامر الصغيرة وتؤخرها (~40-200ms لكل طلب)
        runCatching { socket.tcpNoDelay = true }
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

    private fun connect(name: String, key: String, open: suspend (String?) -> Elm327) {
        if (conn.value is Conn.Connecting) return
        disconnect()
        conn.value = Conn.Connecting
        connectJob = viewModelScope.launch {
            var opened: Elm327? = null
            try {
                val saved = runCatching { prefs.getString("proto_$key", null) }.getOrNull()
                val e = withContext(Dispatchers.IO) { open(saved).also { opened = it } }
                val ok = e.init()
                if (!ok) throw IOException(str(R.string.conn_no_answer))
                // نحفظ البروتوكول الذي نجح ليكون الاتصال القادم فورياً
                e.protocolCode?.let { c -> runCatching { prefs.edit().putString("proto_$key", c).apply() } }
                e.setEcu(ecu.value.address)
                supported = e.readSupportedPids().takeIf { it.isNotEmpty() }
                elm = e
                conn.value = Conn.Connected(name)
                startLive()
            } catch (ex: CancellationException) {
                // المستخدم قطع الاتصال أثناء المحاولة: نغلق المقبس ولا نغيّر الحالة (disconnect ضبطها)
                runCatching { opened?.close() }
                throw ex
            } catch (ex: Exception) {
                runCatching { opened?.close() }
                conn.value = Conn.Failed(
                    if (ex is SecurityException) str(R.string.conn_no_permission)
                    else ex.message ?: str(R.string.conn_failed),
                )
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        liveJob?.cancel()
        liveJob = null
        elm?.close()
        elm = null
        supported = null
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
            // نقطع الاتصال الحقيقي أولاً، وdisconnect() يطفئ المحاكاة فنفعّلها بعده.
            if (elm != null) disconnect()
            settings.update { it.copy(demo = true) }
            conn.value = Conn.Connected(str(R.string.status_demo_badge))
            startLive()
        } else {
            settings.update { it.copy(demo = false) }
            // كان وضع المحاكاة هو «الاتصال» الحالي (لا يوجد اتصال حقيقي)
            if (conn.value is Conn.Connected && elm == null) disconnect()
        }
    }

    fun setMph(on: Boolean) = settings.update { it.copy(mph = on) }

    fun setWifiHost(v: String) = settings.update { it.copy(wifiHost = v.filter { ch -> ch in '0'..'9' || ch == '.' }.take(15)) }

    fun setWifiPort(v: String) = settings.update { it.copy(wifiPort = v.filter { ch -> ch in '0'..'9' }.take(5)) }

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
                        }
                        val newAvail = HashMap<Pid, PidState>()
                        val newRaw = HashMap<Pid, String>()
                        val due = ArrayList<Pid>()
                        for (p in Pid.entries) {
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
                        // الحالة الثانوية تُنشر مرة واحدة لكل دورة بدل تحديث خريطة جديدة لكل حساس
                        if (newAvail.isNotEmpty()) available.update { it + newAvail }
                        if (newRaw.isNotEmpty()) rawHex.update { it + newRaw }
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

    private suspend fun loadFaults(e: Elm327, clearFailed: Boolean = false) {
        faults.value = FaultUi(loading = true)
        val ecuAtStart = ecu.value
        try {
            val status = e.readStatus()
            val stored = e.readDtcs("03")
            val pending = e.readDtcs("07")
            val permanent = e.readDtcs("0A")
            // انقطع الاتصال أو تغيّرت الوحدة أثناء القراءة: النتيجة لا تخص الحالة الحالية
            if (elm !== e || ecu.value != ecuAtStart) return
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
                val cleared = e.clearDtcs()
                diag.value = diag.value.copy(done = false)
                loadFaults(e, clearFailed = !cleared)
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
                if (elm !== e || ecu.value != ecuAtStart) return@launch
                diag.value = if (status == null) {
                    DiagUi(done = true, error = true, freeze = freeze, voltage = e.moduleVoltage, vin = vin)
                } else {
                    DiagUi(
                        done = true,
                        mil = status.mil,
                        dtcCount = status.dtcCount,
                        monitorsComplete = status.monitorsComplete,
                        monitorsIncomplete = status.monitorsIncomplete,
                        readiness = status.monitors.map { it.name to it.status },
                        freeze = freeze,
                        voltage = e.moduleVoltage,
                        vin = vin,
                        thisCycle = cycle?.map { it.name to it.status },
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
            "كشف الاحتراق العشوائي" to 2,
            "نظام الوقود" to 2,
            "المكوّنات الشاملة" to 2,
            "الكتلايزر" to 1,
            "نظام تبخير الوقود" to 1,
            "حساس الأوكسجين" to 2,
            "تسخين حساس الأوكسجين" to 2,
        ),
        freeze = mapOf(Pid.RPM to 2150f, Pid.SPEED to 62f, Pid.COOLANT to 91f, Pid.LOAD to 47.5f, Pid.VOLTS to 14.1f),
        voltage = 14.1f,
        thisCycle = listOf("كشف الاحتراق العشوائي" to 2, "نظام الوقود" to 2, "الكتلايزر" to 1, "حساس الأوكسجين" to 1),
        tests = listOf(
            Elm327.MonitorTest(0x21, 0x01, 120, 0, 500),
            Elm327.MonitorTest(0x01, 0x07, 900, 0, 800),
            Elm327.MonitorTest(0xA1, 0x0B, 0, 0, 20),
        ),
        counters = listOf("عدد مرات تشغيل المحرك" to 312, "الكتلايزر 1: اكتمل" to 148, "الكتلايزر 1: ظروف الفحص" to 160),
        opData = mapOf(Pid.RUNTIME to 1840f, Pid.DIST_MIL to 126f, Pid.WARMUPS to 18f, Pid.DIST_CLEAR to 210f, Pid.RUNTIME_CLEAR to 95f),
        serviceCount = 4,
    )

    override fun onCleared() {
        disconnect()
    }
}
