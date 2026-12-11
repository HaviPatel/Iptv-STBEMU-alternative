package com.ipvio.stream

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** T-091: messages between the TV and the paired phone over the home Wi-Fi (client side and device discovery). */
object HandoffNet {
    const val NSD_TYPE = "_ipviohandoff._tcp."
    const val SERVICE_TV = "ipvio-tv"
    const val SERVICE_PHONE = "ipvio-phone"
    /** Largest request body the server reads (messages are a few hundred bytes). */
    const val MAX_BODY = 16 * 1024

    class Answer(val code: Int, val body: String, val sig: String?)

    /** POST a signed JSON body to the other device; null = not reachable. */
    fun post(host: String, port: Int, path: String, body: String, sig: String, timeoutMs: Int): Answer? {
        if (!HandoffLogic.localHost(host) || port !in HandoffLogic.PORTS) return null
        return runCatching {
            val c = java.net.URI("http://$host:$port$path").toURL().openConnection() as HttpURLConnection
            try {
                c.connectTimeout = timeoutMs
                c.readTimeout = timeoutMs
                c.requestMethod = "POST"
                c.doOutput = true
                c.useCaches = false
                c.instanceFollowRedirects = false
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("X-Sig", sig)
                val b = body.toByteArray()
                c.setFixedLengthStreamingMode(b.size)
                c.outputStream.use { it.write(b) }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.use { readLimited(it, MAX_BODY * 4) }.orEmpty()
                Answer(code, text, c.getHeaderField("X-Sig"))
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    /** Download one list file from the TV into [dest]; returns its SHA-256 (hex), or null. */
    fun download(host: String, port: Int, body: String, sig: String, dest: File): String? {
        if (!HandoffLogic.localHost(host) || port !in HandoffLogic.PORTS) return null
        return runCatching {
            val c = java.net.URI("http://$host:$port/h/file").toURL().openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 6_000
                c.readTimeout = 20_000
                c.requestMethod = "POST"
                c.doOutput = true
                c.useCaches = false
                c.instanceFollowRedirects = false
                c.setRequestProperty("X-Sig", sig)
                val b = body.toByteArray()
                c.setFixedLengthStreamingMode(b.size)
                c.outputStream.use { it.write(b) }
                if (c.responseCode != 200) return@runCatching null
                val md = MessageDigest.getInstance("SHA-256")
                c.inputStream.use { ins ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
                HandoffLogic.hex(md.digest())
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    internal fun readLimited(ins: InputStream, max: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw IllegalStateException("too large")
        }
        return out.toString("UTF-8")
    }

    // ------------------------------------------------------------------ discovery (the router gave a device a new address)

    /** Find the other device on the home network; (address, port) or null. */
    fun discover(c: Context, service: String, timeoutMs: Long): Pair<String, Int>? {
        val nsd = c.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return null
        val done = CountDownLatch(1)
        var result: Pair<String, Int>? = null
        var resolving = false
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { done.countDown() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceName.startsWith(service) || resolving) return
                resolving = true
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { resolving = false }
                    override fun onServiceResolved(r: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val h = r.host?.hostAddress
                        if (HandoffLogic.localHost(h) && r.port in HandoffLogic.PORTS) { result = h!! to r.port; done.countDown() }
                        else resolving = false
                    }
                })
            }
        }
        if (runCatching { nsd.discoverServices(NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.isFailure) return null
        runCatching { done.await(timeoutMs, TimeUnit.MILLISECONDS) }
        runCatching { nsd.stopServiceDiscovery(listener) }
        return result
    }
}

/**
 * T-091: small HTTP server of the handoff (ports 8790–8795, separate from the phone remote on 8765–8775).
 *
 * Routes: GET /pair?k= (TV, pairing page for the phone's camera; only with the current pairing code), POST /h/pair (TV,
 * pairing), POST /h/msg (both, signed key messages), POST /h/file (TV, list files for the paired phone). Everything else: 404.
 */
class HandoffServer(private val service: String) {
    @Volatile private var socket: ServerSocket? = null
    @Volatile var port: Int = 0
        private set
    private val slots = Semaphore(4)
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    fun start(c: Context): Boolean {
        if (socket != null) return true
        val ss = HandoffLogic.PORTS.firstNotNullOfOrNull { p ->
            runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p)) } }.getOrNull()
        } ?: return false
        socket = ss
        port = ss.localPort
        thread(isDaemon = true, name = "handoff-server") {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                if (!slots.tryAcquire()) { runCatching { s.close() }; continue }
                thread(isDaemon = true, name = "handoff-req") {
                    try { runCatching { handle(s) } } finally { runCatching { s.close() }; slots.release() }
                }
            }
        }
        register(c)
        return true
    }

    fun stop() {
        runCatching { reg?.let { nsd?.unregisterService(it) } }
        reg = null
        runCatching { socket?.close() }
        socket = null
    }

    private fun register(c: Context) {
        val m = c.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply { serviceName = service; serviceType = HandoffNet.NSD_TYPE; port = this@HandoffServer.port }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        if (runCatching { m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) { nsd = m; reg = l }
    }

    private fun handle(s: Socket) {
        s.soTimeout = 8_000
        val from = s.inetAddress?.hostAddress.orEmpty()
        val ins = BufferedInputStream(s.getInputStream())
        val out = s.getOutputStream()
        val line = readLine(ins) ?: return
        val parts = line.split(' ')
        if (parts.size < 2) return
        val method = parts[0]
        val target = parts[1]
        val headers = HashMap<String, String>()
        while (true) {
            val h = readLine(ins) ?: return
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            if (headers.size > 40) return
        }
        // Only devices on the home network
        if (!HandoffLogic.localHost(from)) { respond(out, 403, "text/plain", "forbidden".toByteArray()); return }
        val path = target.substringBefore('?')
        if (method == "GET" && path == "/pair") {
            val k = target.substringAfter("k=", "").substringBefore('&')
            val hp = Handoff.pairPageFor(k)
            if (hp == null) { respond(out, 410, "text/html; charset=utf-8", HandoffPage.expired().toByteArray()); return }
            respond(out, 200, "text/html; charset=utf-8", HandoffPage.pair(hp.first, hp.second, k.lowercase()).toByteArray())
            return
        }
        if (method != "POST") { respond(out, 404, "text/plain", "not found".toByteArray()); return }
        val len = headers["content-length"]?.toIntOrNull() ?: -1
        if (len !in 0..HandoffNet.MAX_BODY) { respond(out, 413, "text/plain", "too large".toByteArray()); return }
        val buf = ByteArray(len)
        var read = 0
        while (read < len) { val n = ins.read(buf, read, len - read); if (n < 0) return; read += n }
        val body = String(buf, Charsets.UTF_8)
        val sig = headers["x-sig"]
        when (path) {
            "/h/pair" -> {
                val a = Handoff.onPair(body, sig, from)
                if (a == null) respond(out, 403, "text/plain", "refused".toByteArray())
                else respond(out, 200, "application/json", a.toByteArray())
            }
            "/h/msg" -> {
                val a = Handoff.onMessage(body, sig, from)
                if (a == null) respond(out, 403, "text/plain", "refused".toByteArray())
                else respond(out, 200, "application/json", a.toByteArray(), Handoff.signAnswer(a))
            }
            "/h/file" -> {
                val f = Handoff.fileFor(body, sig)
                if (f == null) { respond(out, 403, "text/plain", "refused".toByteArray()); return }
                val head = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${f.length()}\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray())
                f.inputStream().use { it.copyTo(out, 1 shl 16) }
                out.flush()
            }
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
    }

    private fun readLine(ins: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = ins.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 4096) return null
        }
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray, sig: String? = null) {
        val reason = when (code) { 200 -> "OK"; 403 -> "Forbidden"; 404 -> "Not Found"; 410 -> "Gone"; 413 -> "Payload Too Large"; else -> "Error" }
        val h = StringBuilder("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n")
        if (sig != null) h.append("X-Sig: ").append(sig).append("\r\n")
        h.append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        out.write(h.toString().toByteArray())
        out.write(body)
        out.flush()
    }
}

/** T-091: the page the phone's camera opens from the TV's QR code. */
object HandoffPage {
    private const val APK = "https://github.com/HaviPatel/iptv-stbemu-alternative/releases/latest/download/IPVIO-Stream.apk"

    private fun shell(body: String) = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>IPVIO Stream</title>
<style>body{font-family:system-ui,sans-serif;background:#111;color:#f2f2f2;margin:0;padding:28px;line-height:1.45}
h1{font-size:24px;margin:0 0 12px}p{color:#bbb;font-size:17px}
a.b{display:block;text-align:center;background:#f2f2f2;color:#111;text-decoration:none;padding:16px;border-radius:14px;
font-size:19px;font-weight:600;margin:18px 0}a.s{background:#333;color:#f2f2f2}</style></head><body>$body</body></html>"""

    fun pair(host: String, port: Int, secret: String): String = shell(
        "<h1>Connect to the TV</h1><p>Open IPVIO Stream on this phone to finish. The TV shows when it's done.</p>" +
            "<a class=\"b\" href=\"${HandoffLogic.intentLink(host, port, secret)}\">Open IPVIO Stream</a>" +
            "<p>Not installed yet? Install the app, open it once, then scan the code on the TV again.</p>" +
            "<a class=\"b s\" href=\"$APK\">Download IPVIO Stream</a>"
    )

    fun expired(): String = shell("<h1>This code has expired</h1><p>Show a new code on the TV and scan it again.</p>")
}
