package com.obddoctor.obd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/** بروتوكول ELM327 فوق أي نقل (Bluetooth أو WiFi). كل الأوامر متسلسلة عبر Mutex. */
class Elm327(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClose: () -> Unit,
) {
    private val lock = Mutex()

    suspend fun send(cmd: String, timeoutMs: Long = 4000): String = lock.withLock {
        withContext(Dispatchers.IO) {
            while (input.available() > 0) input.read()
            output.write("$cmd\r".toByteArray())
            output.flush()
            val sb = StringBuilder()
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                if (input.available() > 0) {
                    val c = input.read().toChar()
                    if (c == '>') break
                    sb.append(c)
                } else delay(5)
            }
            sb.toString().lines().map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("SEARCHING") && it != cmd }
                .joinToString("\n")
        }
    }

    suspend fun init(): Boolean {
        send("ATZ", 6000)
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) send(c)
        val r = send("0100", 10000).uppercase().replace(" ", "")
        return !r.contains("UNABLE") && !r.contains("ERROR") && r.contains("4100")
    }

    private fun isFailure(r: String): Boolean {
        val u = r.uppercase()
        return u.contains("NO DATA") || u.contains("UNABLE") || u.contains("ERROR") || u.contains("?") || u.isEmpty()
    }

    /** يرجع البايتات (hex) بعد ترويسة الرد، أو null. */
    suspend fun query(mode: String, pid: String): String? {
        val r = send(mode + pid)
        if (isFailure(r)) return null
        val hex = r.uppercase().replace(Regex("[^0-9A-F]"), "")
        val tag = (mode.toInt(16) + 0x40).toString(16).uppercase().padStart(2, '0') + pid
        val i = hex.indexOf(tag)
        return if (i < 0) null else hex.substring(i + tag.length)
    }

    suspend fun readPid(p: Pid): Float? {
        val hex = query("01", p.id) ?: return null
        val b = hex.chunked(2).take(p.bytes).map { it.toInt(16) }
        return if (b.size < p.bytes) null else p.calc(b)
    }

    /** mode: "03" مخزنة، "07" قيد الانتظار. */
    suspend fun readDtcs(mode: String): List<String> {
        val raw = send(mode, 6000)
        if (isFailure(raw)) return emptyList()
        val resp = (mode.toInt(16) + 0x40).toString(16).uppercase().padStart(2, '0')

        // دمج إطارات CAN متعددة (0: 1: 2: ...) في رسالة واحدة
        val messages = mutableListOf<String>()
        for (line in raw.lines()) {
            val l = line.uppercase().replace(" ", "")
            val multi = Regex("^([0-9A-F]):(.*)$").find(l)
            if (multi != null) {
                val (idx, data) = multi.destructured
                if (idx == "0" || messages.isEmpty()) messages += data else messages[messages.lastIndex] += data
            } else if (l.matches(Regex("[0-9A-F]{4,}"))) {
                messages += l
            }
        }

        val codes = mutableListOf<String>()
        for (m in messages) {
            var h = if (m.startsWith(resp)) m.substring(2) else m
            if (h.length % 4 == 2) h = h.substring(2) // بايت العدد في CAN
            h.chunked(4).filter { it.length == 4 && it != "0000" }.forEach { codes += decodeDtc(it) }
        }
        return codes.distinct()
    }

    suspend fun clearDtcs(): Boolean = send("04", 6000).replace(" ", "").contains("44")

    fun close() = onClose()
}

fun decodeDtc(hex4: String): String {
    val v = hex4.toInt(16)
    val letter = "PCBU"[v shr 14]
    val d1 = (v shr 12) and 3
    val rest = (v and 0xFFF).toString(16).uppercase().padStart(3, '0')
    return "$letter$d1$rest"
}
