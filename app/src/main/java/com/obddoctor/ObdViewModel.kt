package com.obddoctor

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obddoctor.obd.Elm327
import com.obddoctor.obd.Pid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

sealed interface Conn {
    data object Idle : Conn
    data object Connecting : Conn
    data class Connected(val name: String) : Conn
    data class Failed(val message: String) : Conn
}

data class Paired(val name: String, val address: String)
data class Fault(val code: String, val pending: Boolean)
data class FaultUi(
    val loading: Boolean = false,
    val done: Boolean = false,
    val mil: Boolean = false,
    val items: List<Fault> = emptyList(),
)

class ObdViewModel(app: Application) : AndroidViewModel(app) {
    private companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        const val WIFI_HOST = "192.168.0.10"
        const val WIFI_PORT = 35000
    }

    private var elm: Elm327? = null
    private var liveJob: Job? = null

    val conn = MutableStateFlow<Conn>(Conn.Idle)
    val paired = MutableStateFlow<List<Paired>>(emptyList())
    val live = MutableStateFlow<Map<Pid, Float>>(emptyMap())
    val faults = MutableStateFlow(FaultUi())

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
    fun connectBluetooth(p: Paired) = connect(p.name) {
        val adapter = getApplication<Application>().getSystemService(BluetoothManager::class.java).adapter
        adapter.cancelDiscovery()
        val socket = adapter.getRemoteDevice(p.address).createRfcommSocketToServiceRecord(SPP)
        socket.connect()
        Elm327(socket.inputStream, socket.outputStream) { runCatching { socket.close() } }
    }

    @Suppress("DEPRECATION")
    fun connectWifi() = connect("WiFi") {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val socket = wifi?.socketFactory?.createSocket() ?: Socket()
        socket.connect(InetSocketAddress(WIFI_HOST, WIFI_PORT), 5000)
        Elm327(socket.getInputStream(), socket.getOutputStream()) { runCatching { socket.close() } }
    }

    private fun connect(name: String, open: suspend () -> Elm327) {
        if (conn.value is Conn.Connecting) return
        disconnect()
        conn.value = Conn.Connecting
        viewModelScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { open() }
                if (!e.init()) {
                    e.close()
                    throw IOException("الجهاز ما رد من السيارة. شغّل المفتاح (ON) وجرب مرة ثانية.")
                }
                elm = e
                conn.value = Conn.Connected(name)
            } catch (e: Exception) {
                conn.value = Conn.Failed(e.message ?: "فشل الاتصال")
            }
        }
    }

    fun disconnect() {
        liveJob?.cancel()
        elm?.close()
        elm = null
        live.value = emptyMap()
        faults.value = FaultUi()
        conn.value = Conn.Idle
    }

    private fun lost() {
        disconnect()
        conn.value = Conn.Failed("انقطع الاتصال بالجهاز")
    }

    fun startLive() {
        val e = elm ?: return
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch {
            val skip = mutableSetOf<Pid>()
            try {
                while (isActive) {
                    for (p in Pid.entries) {
                        if (p in skip) continue
                        val v = e.readPid(p)
                        if (v == null) skip += p else live.update { it + (p to v) }
                    }
                }
            } catch (ex: IOException) {
                lost()
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
    }

    fun readFaults() {
        val e = elm ?: return
        viewModelScope.launch {
            faults.value = FaultUi(loading = true)
            try {
                val milByte = e.query("01", "01")?.take(2)?.toIntOrNull(16)
                val mil = milByte != null && (milByte and 0x80) != 0
                val stored = e.readDtcs("03").map { Fault(it, false) }
                val pending = e.readDtcs("07").map { Fault(it, true) }
                faults.value = FaultUi(done = true, mil = mil, items = (stored + pending).distinctBy { it.code })
            } catch (ex: IOException) {
                lost()
            }
        }
    }

    fun clearFaults() {
        val e = elm ?: return
        viewModelScope.launch {
            try {
                e.clearDtcs()
                readFaults()
            } catch (ex: IOException) {
                lost()
            }
        }
    }

    override fun onCleared() {
        disconnect()
    }
}
