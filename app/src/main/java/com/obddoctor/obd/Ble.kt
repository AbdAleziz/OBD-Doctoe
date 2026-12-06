package com.obddoctor.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** جهاز BLE مكتشف أثناء البحث. */
data class BleDevice(val name: String, val address: String, val rssi: Int)

/** ثوابت ومعرفة أجهزة ELM327 عبر BLE. */
object Ble {
    /** الخدمات التي تستخدمها أغلب أجهزة ELM327 اللاسلكية (Vgate iCar Pro وغيرها). */
    val KNOWN_SERVICES: List<UUID> = listOf(
        UUID.fromString("0000f0f0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("0000f000-0000-1000-8000-00805f9b34fb"),
    )

    /** واصف إعداد الاشعار (CCCD). */
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** كلمات تدل على جهاز OBD في الاسم المعلن. */
    private val NAME_HINTS =
        Regex("elm|obd|vgate|icar|v-?link|torque|b30|dronice|lks|carpro", RegexOption.IGNORE_CASE)

    /** هل يبدو هذا الجهاز قارئ OBD؟ */
    fun looksLikeObd(name: String?, services: List<UUID>): Boolean {
        if (services.any { it in KNOWN_SERVICES }) return true
        val n = name ?: return false
        return NAME_HINTS.containsMatchIn(n)
    }

    /**
     * يفتح وصلة BLE مع الجهاز: يكتشف خدمته، ويشغّل الإشعارات، ويعيد [BleTransport].
     * يرمي IOException برسالة مفهومة عند الفشل.
     *
     * لا تُسلَّم الوصلة قبل اكتمال تفعيل الإشعارات (CCCD) وإقرار الجهاز بها: كثير من
     * الأجهزة تفقد أول أمر (ATZ) إن وصلناها قبل أن يبدأ الجهاز ببثّ الردود.
     */
    suspend fun connect(context: Context, device: BluetoothDevice): BleTransport {
        val transport = suspendCancellableCoroutine { cont ->
            val conn = Connection(context, device)
            cont.invokeOnCancellation { conn.abort() }
            conn.start { result ->
                result.fold(
                    onSuccess = { cont.resume(it) },
                    onFailure = { cont.resumeWithException(it) },
                )
            }
        }
        try {
            // مهلة إقلاع: جهاز ELM327 يحتاج لحظة بعد التوصيل ليُهيَّأ قبل استقبال الأوامر،
            // فالأمر الأول (ATZ) يذهب للجهاز قبل جهوزيته فيضيع.
            delay(BOOT_DELAY_MS)
        } catch (e: CancellationException) {
            runCatching { transport.close() }
            throw e
        }
        return transport
    }

    /** مهلة إقلاع الجهاز بعد فتح الوصلة (ملّي ثانية). */
    private const val BOOT_DELAY_MS = 1000L
}

/**
 * البحث عن أجهزة BLE قريبة.
 *
 * البحث لا يبدأ تلقائياً (يستهلك البطارية) بل بطلب صريح من المستخدم.
 */
class BleScanner(private val context: Context) {
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val found = LinkedHashMap<String, BleDevice>()
    private var stopped = false

    private val devicesFlow = MutableStateFlow<List<BleDevice>>(emptyList())
    private val scanningFlow = MutableStateFlow(false)

    /** الأجهزة المكتشفة حتى الآن (الأقوى إشارة أولاً). */
    val devices: StateFlow<List<BleDevice>> = devicesFlow

    /** هل البحث جارٍ؟ */
    val scanning: StateFlow<Boolean> = scanningFlow

    @SuppressLint("MissingPermission")
    fun start() {
        stopped = false
        // قراءة المحوّل وماسح BLE تحتاجان إذن BLUETOOTH_CONNECT وBLUETOOTH_SCAN على أندرويد 12+،
        // فرفض الإذن يعني خطأً لا انهياراً: نوقف البحث ونُبلغ الواجهة.
        val s = try {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return
            val adapter = bm.adapter ?: return
            adapter.bluetoothLeScanner ?: return
        } catch (e: SecurityException) {
            scanningFlow.value = false
            return
        }
        scanner = s
        scanningFlow.value = true
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = offer(result)

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { offer(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                scanningFlow.value = false
            }
        }
        callback = cb
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            s.startScan(null, settings, cb)
        } catch (e: SecurityException) {
            scanningFlow.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        stopped = true
        scanningFlow.value = false
        val s = scanner
        val cb = callback
        if (s != null && cb != null) runCatching { s.stopScan(cb) }
        scanner = null
        callback = null
    }

    private fun offer(r: ScanResult) {
        if (stopped) return
        try {
            val dev = r.device
            val record = r.scanRecord
            val name = safeName(dev, record)
            val address = safeAddress(dev)
            if (address.isEmpty()) return
            val services = record?.serviceUuids?.map { it.uuid } ?: emptyList()
            if (!Ble.looksLikeObd(name, services)) return
            val d = BleDevice(name?.takeIf { it.isNotBlank() } ?: address, address, r.rssi)
            synchronized(found) {
                found[address] = d
                devicesFlow.value = found.values.sortedByDescending { it.rssi }
            }
        } catch (e: SecurityException) {
            // إذن البلوتوث مرفوض أثناء المسح: نتجاهل هذا الجهاز بدل أن يسقط التطبيق
        }
    }

    /**
     * اسم الجهاز: قراءته من [BluetoothDevice] تحتاج إذن BLUETOOTH_CONNECT على أندرويد 12+
     * فترمي استثناءً إن رُفض الإذن. نعود حينها إلى الاسم المعلن في سجل المسح.
     */
    private fun safeName(dev: BluetoothDevice, record: ScanRecord?): String? = try {
        dev.name ?: record?.deviceName
    } catch (e: SecurityException) {
        record?.deviceName
    }

    /**
     * عنوان الجهاز: يُقرأ من الكائن مباشرة (لا يحتاج إذناً)، ونتركه فارغاً إن تعذّر
     * حتى لا نُدرج جهازاً لا نستطيع الاتصال به.
     */
    private fun safeAddress(dev: BluetoothDevice): String = try {
        dev.address
    } catch (e: SecurityException) {
        ""
    }
}

/**
 * وصلة BLE جاهزة للقراءة والكتابة، تحاكي تدفّق البايتات الذي يتوقعه [Elm327]
 * فلا يحتاج محرك ELM327 أي تعديل البنية، سوى أنه لا ينتظر محفّز '>' .
 */
class BleTransport internal constructor(
    private val gatt: BluetoothGatt,
    private val writeChar: BluetoothGattCharacteristic,
    private val notifyChar: BluetoothGattCharacteristic,
    private val thread: HandlerThread,
    /** اسم الجهاز كما يُعرض في القوائم. */
    val name: String,
) : Closeable {

    /** تيار القراءة: ما يرسله الجهاز عبر خاصية الإشعار. */
    val input: InputStream = BleInputStream()

    /** تيار الكتابة: كل ما يُكتب هنا يُرسل للجهاز عبر خاصية الكتابة. */
    val output: OutputStream = BleOutputStream { bytes -> enqueue(bytes) }

    private companion object {
        /** مهلة انتظار تأكيد الكتابة العادية (يؤكّدها الجهاز). */
        const val WRITE_TIMEOUT_MS = 5_000L
        /** مهلة الكتابة بلا استجابة: لا تأكيد فيها فننتظر قليلاً ثم نرسل التالي. */
        const val WRITE_NO_RESPONSE_DELAY_MS = 30L
        /** مهلة إعادة المحاولة بعد فشل كتابة. */
        const val WRITE_RETRY_DELAY_MS = 60L
        /** أقصى عدد محاولات لإعادة الحزمة نفسها قبل إعلان فشل الوصلة. */
        const val MAX_WRITE_RETRIES = 5
    }

    private val handler = Handler(thread.looper)
    private val pending = ArrayDeque<ByteArray>()
    private var writeInFlight = false
    private var closed = false
    /** الحزمة التي تُرسل الآن: نحتفظ بها لنعيدها للطابور إن فشلت الكتابة. */
    private var inFlight: ByteArray? = null
    /** عدد المحاولات المتبقية لإعادة إرسال الحزمة الحالية. */
    private var writeRetries = 0
    /** رقم تسلسلي لكل كتابة: يميّز تأكيدات الكتابة المتأخرة عن تأكيدات الكتابة الحالية. */
    private var writeSeq = 0L

    private fun enqueue(bytes: ByteArray) {
        if (closed) return
        synchronized(pending) { pending.addLast(bytes) }
        handler.post { drain() }
    }

    /**
     * يرسل الحزمة التالية. يجب التحقق من نتيجة الكتابة: إن رُفضت (أو أُغلقت الوصة)
     * ولم نُعِد الحزمة للطابور تجمد طابور الكتابة إلى الأبد وضاعت كل الأوامر.
     */
    @Suppress("DEPRECATION")
    private fun drain() {
        if (closed || writeInFlight) return
        val ch = writeChar
        val next = synchronized(pending) { pending.removeFirstOrNull() } ?: return
        val noResponse =
            (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val type = if (noResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val seq = ++writeSeq
        val accepted = try {
            if (Build.VERSION.SDK_INT >= 33) {
                // النسخة الجديدة ترجع حالة العملية: نجاحها GATT_SUCCESS ورفضها أي رمز خطأ
                gatt.writeCharacteristic(ch, next, type) == BluetoothGatt.GATT_SUCCESS
            } else {
                // قبل أندرويد 13 لا توجد نسخة عامة تقبل نوع الكتابة، فنضبطه على الخاصية
                // ونستعمل النسخة القديمة التي ترسل بالنوع المحدد (وتنجح فتعطي true).
                ch.writeType = type
                ch.value = next
                gatt.writeCharacteristic(ch)
            }
        } catch (e: Exception) {
            false
        }
        if (!accepted) {
            // الوصة مشغولة أو رفضت الحزمة: نعيدها لمقدمة الطابور ونعيد المحاولة بعد قليل
            writeFailed(next)
            return
        }
        inFlight = next
        writeInFlight = true
        if (noResponse) {
            // الخاصية WRITE_NO_RESPONSE لا تعطي تأكيداً، فننتظر قليلاً ثم نرسل التالي
            handler.postDelayed({ if (seq == writeSeq) writeDone(success = true) }, WRITE_NO_RESPONSE_DELAY_MS)
        } else {
            // كتابة عادية (يؤكّدها الجهاز): إن لم يأتِ التأكيد نعتبرها فاشلة بدل التجمّد
            handler.postDelayed({ if (seq == writeSeq) writeDone(success = false) }, WRITE_TIMEOUT_MS)
        }
    }

    /**
     * انتهاء محاولة كتابة: نجحت فنرسل التالي، وفشلت فنعيدها لمقدمة الطابور ونعيد
     * المحاولة. وبعد [MAX_WRITE_RETRIES] محاولات نفشل الوصلة صراحةً حتى لا يبقى
     * الطابور معلّقاً بلا أثر ولا رجعة.
     */
    private fun writeDone(success: Boolean) {
        if (!writeInFlight) return
        writeInFlight = false
        val bytes = inFlight
        inFlight = null
        if (success) {
            writeRetries = 0
            drain()
            return
        }
        if (bytes == null || closed) return
        writeFailed(bytes)
    }

    /** يعيد الحزمة الفاشلة إلى مقدمة الطابور ويعيد المحاولة بعد مهلة قصيرة. */
    private fun writeFailed(bytes: ByteArray) {
        writeInFlight = false
        if (closed) return
        if (inFlight === bytes) inFlight = null
        if (++writeRetries > MAX_WRITE_RETRIES) {
            writeRetries = 0
            (input as BleInputStream).fail(localized("تعذّرت الكتابة إلى جهاز BLE", "Failed to write to the BLE device"))
            return
        }
        synchronized(pending) { pending.addFirst(bytes) }
        handler.postDelayed({ drain() }, WRITE_RETRY_DELAY_MS)
    }

    /**
     * تأكيد الكتابة من GATT: لا نتجاهله لأن حالته تحمل سبب الرفض (فإهمالها يعني
     * اعتبار الرفض نجاحاً).
     */
    internal fun onWritten(status: Int) {
        writeDone(success = status == BluetoothGatt.GATT_SUCCESS)
    }

    internal fun onData(data: ByteArray) {
        (input as BleInputStream).push(data)
    }

    internal fun onBroken() {
        (input as BleInputStream).fail(localized("انقطع اتصال BLE بالجهاز", "BLE connection to the device was lost"))
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
        (input as BleInputStream).fail(localized("تم قطع الاتصال", "Disconnected"))
        thread.quitSafely()
    }
}

/**
 * تيار البايتات الواردة عبر إشعارات BLE: يجمعها في مخزن دائري
 * ويجيب عن available() فوراً كما يتوقعه محرك ELM327.
 */
internal class BleInputStream : InputStream() {
    private val buf = ByteArray(8192)
    private var size = 0
    private var head = 0
    private var error: String? = null
    private val lock = Object()

    fun push(data: ByteArray) {
        if (data.isEmpty()) return
        synchronized(lock) {
            if (size == buf.size) {
                System.arraycopy(buf, head, buf, 0, size - head)
                size -= head
                head = 0
            }
            if (size == buf.size) {
                // مخزن ممتلئ: نتخلّص من أقدم نصفه بدل رفض البيانات الجديدة
                val drop = size / 2
                System.arraycopy(buf, head + drop, buf, 0, size - head - drop)
                size -= head + drop
                head = 0
            }
            val n = minOf(data.size, buf.size - size)
            System.arraycopy(data, 0, buf, size, n)
            size += n
            lock.notifyAll()
        }
    }

    /** يفشل التيار (انقطاع GATT): حينها يرمي available() استثناءً فيرى المحرك انقطاعاً حقيقياً. */
    fun fail(message: String) {
        synchronized(lock) {
            error = message
            lock.notifyAll()
        }
    }

    override fun available(): Int = synchronized(lock) {
        error?.let { throw IOException(it) }
        size - head
    }

    override fun read(): Int = synchronized(lock) {
        error?.let { throw IOException(it) }
        if (head >= size) return -1
        val b = buf[head].toInt() and 0xFF
        head++
        if (head == size) {
            head = 0
            size = 0
        }
        b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
        error?.let { throw IOException(it) }
        val n = minOf(len, size - head)
        if (n <= 0) return 0
        System.arraycopy(buf, head, b, off, n)
        head += n
        if (head == size) {
            head = 0
            size = 0
        }
        n
    }
}

/** تيار الكتابة: كل كتابة تُرسل كحزمة BLE واحدة. */
internal class BleOutputStream(private val sink: (ByteArray) -> Unit) : OutputStream() {
    override fun write(b: Int) {
        sink(byteArrayOf((b and 0xFF).toByte()))
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        sink(b.copyOfRange(off, off + len))
    }

    override fun flush() {}
}

/**
 * إنشاء وصلة GATT: يكتشف الخدمة المخصّصة للجهاز، ويختار خاصية الإشعار وخاصية
 * الكتابة داخلها، ثم يشغّل الإشعارات. الأجهزة تختلف في ترتيب الخصائص، فنبحث
 * في كل الخدمات ونفضّل الخدمات المعروفة.
 *
 * لا تُنهي الوصلة قبل اكتمال تفعيل الإشعارات: الكتابة في واصف الإشعار (CCCD)
 * عملية غير متزامنة، فإعلان النجاح قبلها يجعل أول أمر (ATZ) يذهب إلى الجهاز
 * قبل أن يبدأ ببثّ الردود فيضيع.
 */
private class Connection(
    private val context: Context,
    private val device: BluetoothDevice,
) : BluetoothGattCallback() {

    private val thread = HandlerThread("obd-ble-conn").apply { start() }
    private val handler = Handler(thread.looper)
    private val lock = Any()

    private var gatt: BluetoothGatt? = null
    private var transport: BleTransport? = null
    private var deviceName: String = device.address
    private var finished = false
    private var callback: ((Result<BleTransport>) -> Unit)? = null

    /** مرحلة التهيئة: SERVICES ← NOTIFY ← MTU ← DONE. */
    private var stage = Stage.SERVICES

    /** عدد محاولات كتابة واصف الإشعار (CCCD). */
    private var cccdAttempt = 0

    /** هل نجح التفعيل المحلي للإشعارات (setCharacteristicNotification)؟ */
    private var localNotifyEnabled = false

    private enum class Stage { SERVICES, NOTIFY, MTU, DONE }

    private companion object {
        /** مهلة انتظار تأكيد كتابة واصف الإشعار. */
        const val CCCD_TIMEOUT_MS = 5_000L
        /** مهلة إعادة محاولة كتابة الواصف. */
        const val CCCD_RETRY_DELAY_MS = 250L
        /** أقصى عدد محاولات لكتابة الواصف. */
        const val CCCD_MAX_ATTEMPTS = 2
        /** مهلة انتظار تأكيد طلب MTU. */
        const val MTU_TIMEOUT_MS = 3_000L
        /** MTU المطلوب: ردود أقل تجزئةً فهي أسرع على أجهزة BLE. */
        const val MTU_REQUEST = 247
        /** مهلة استقرار قبل إعلان نجاح الوصلة: نعطي الجهاز فرصة ليلتقط تفعيل الإشعارات. */
        const val SETTLE_MS = 250L
    }

    @SuppressLint("MissingPermission")
    fun start(cb: (Result<BleTransport>) -> Unit) {
        synchronized(lock) { callback = cb }
        try {
            val g = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE)
            synchronized(lock) { gatt = g }
        } catch (e: SecurityException) {
            finish(Result.failure(IOException(localized("صلاحية البلوتوث غير ممنوحة", "Bluetooth permission was not granted"))))
        } catch (e: Exception) {
            finish(Result.failure(IOException(e.message ?: localized("تعذّر فتح وصلة BLE", "Could not open the BLE link"))))
        }
    }

    fun abort() {
        val g = synchronized(lock) { gatt }
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
        thread.quitSafely()
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            g.discoverServices()
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            transport?.onBroken()
            // قبل اكتمال التهيئة لا يوجد ما ينقطع: الفشل هنا هو فشل الاتصال نفسه
            val msg = if (transport == null) localized("تعذّر الاتصال بجهاز BLE", "Could not connect to the BLE device") else localized("انقطع اتصال BLE بالجهاز", "BLE connection to the device was lost")
            finish(Result.failure(IOException(msg)))
        }
    }

    @Suppress("DEPRECATION")
    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            finish(Result.failure(IOException(localized("تعذّر قراءة خدمات الجهاز", "Could not read the device services"))))
            return
        }
        val pair = pickChars(g)
        if (pair == null) {
            finish(Result.failure(IOException(localized("لم يُعثر على خدمة ELM327 في الجهاز", "No ELM327 service was found on the device"))))
            return
        }
        val (notifyChar, writeChar) = pair
        val t = BleTransport(g, writeChar, notifyChar, thread, deviceName)
        transport = t
        // تفعيل الإشعارات محلياً: بدونه لا تصل أي بيانات من الجهاز
        val localEnabled = try {
            g.setCharacteristicNotification(notifyChar, true)
        } catch (e: Exception) {
            false
        }
        synchronized(lock) {
            stage = Stage.NOTIFY
            localNotifyEnabled = localEnabled
        }
        val desc = notifyChar.getDescriptor(Ble.CCCD)
        if (desc == null) {
            // جهاز بلا واصف إشعار: نعتمد على التفعيل المحلي وحده
            notifyReady(localEnabled)
            return
        }
        writeCccd(g, desc)
    }

    /** يكتب واصف تفعيل الإشعار (CCCD) وينتظر تأكيد الجهاز له. */
    @Suppress("DEPRECATION")
    private fun writeCccd(g: BluetoothGatt, desc: BluetoothGattDescriptor) {
        val attempt = synchronized(lock) { ++cccdAttempt }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(desc)
            }
        } catch (e: Exception) {
            if (attempt == currentAttempt()) notifyReady(false)
            return
        }
        // مهلة: بعض الأجهزة لا ترسل تأكيداً للواصف، فنكمل على أي حال بعد انقضائها
        handler.postDelayed({
            if (attempt == currentAttempt()) notifyReady(false)
        }, CCCD_TIMEOUT_MS)
    }

    /** عدد محاولات كتابة الواصف حتى الآن. */
    private fun currentAttempt(): Int = synchronized(lock) { cccdAttempt }

    override fun onDescriptorWrite(g: BluetoothGatt, desc: BluetoothGattDescriptor, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            if (currentAttempt() < CCCD_MAX_ATTEMPTS) {
                // قد يكون الجهاز مشغولاً بعملية أخرى: نعيد المحاولة
                handler.postDelayed({ writeCccd(g, desc) }, CCCD_RETRY_DELAY_MS)
                return
            }
            notifyReady(false)
            return
        }
        notifyReady(true)
    }

    /**
     * انتهت مرحلة تفعيل الإشعار: ننتقل إلى طلب MTU ثم إعلان نجاح الوصلة.
     * [ok] يقول هل فُعّلت الإشعارات فعلاً: إن فشلت التفعيل المحلي والواصف معاً
     * فلا بيانات قادمة، فنفشل مبكراً برسالة أوضح بدل انتظار وقت لا ينتهي.
     */
    private fun notifyReady(ok: Boolean) {
        val proceed = synchronized(lock) {
            if (stage == Stage.NOTIFY) {
                stage = Stage.MTU
                true
            } else {
                false
            }
        }
        if (!proceed) return
        if (!ok && !localNotifyEnabled) {
            finish(Result.failure(IOException(localized("تعذّر تفعيل إشعارات الجهاز", "Could not enable device notifications"))))
            return
        }
        // MTU أكبر يعني ردود أقل تجزئةً، وهي أسرع على أجهزة BLE
        val requested = try {
            gatt?.requestMtu(MTU_REQUEST) ?: false
        } catch (e: Exception) {
            false
        }
        if (!requested) {
            ready()
            return
        }
        handler.postDelayed({ ready() }, MTU_TIMEOUT_MS)
    }

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
        ready()
    }

    /** التهيئة اكتملت: مهلة استقرار قصيرة ثم نجاح الوصلة. */
    private fun ready() {
        val proceed = synchronized(lock) {
            if (stage == Stage.DONE) {
                false
            } else {
                stage = Stage.DONE
                true
            }
        }
        if (!proceed) return
        handler.postDelayed({
            val t = transport ?: return@postDelayed
            finish(Result.success(t))
        }, SETTLE_MS)
    }

    override fun onCharacteristicChanged(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        transport?.onData(value)
    }

    @Deprecated("تستخدمها إصدارات أندرويد قبل 33")
    @Suppress("DEPRECATION")
    override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        ch.value?.let { transport?.onData(it) }
    }

    override fun onCharacteristicWrite(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        status: Int,
    ) {
        // الحالة تحمل سبب الرفض: نمرّرها ليُعاد إرسال الحزمة بدل اعتبارها ناجحة
        transport?.onWritten(status)
    }

    /** يختار خاصية الإشعار وخاصية الكتابة داخل أنسب خدمة. */
    private fun pickChars(
        g: BluetoothGatt,
    ): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        val ordered = g.services.sortedBy { if (it.uuid in Ble.KNOWN_SERVICES) 0 else 1 }
        for (svc in ordered) {
            var notifyC: BluetoothGattCharacteristic? = null
            var writeC: BluetoothGattCharacteristic? = null
            for (ch in svc.characteristics) {
                val p = ch.properties
                val canNotify = (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                    (p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                val canWrite = (p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                // بعض الأجهزة تخدم القراءة والكتابة في خاصية واحدة
                if (canNotify && canWrite) return ch to ch
                if (canNotify && notifyC == null) notifyC = ch
                if (canWrite && writeC == null) writeC = ch
            }
            if (notifyC != null && writeC != null) return notifyC to writeC
        }
        return null
    }

    private fun finish(r: Result<BleTransport>) {
        val cb: ((Result<BleTransport>) -> Unit)? = synchronized(lock) {
            if (finished) {
                null
            } else {
                finished = true
                val c = callback
                callback = null
                c
            }
        }
        if (r.isFailure) {
            runCatching { gatt?.close() }
            thread.quitSafely()
        }
        cb?.invoke(r)
    }
}
