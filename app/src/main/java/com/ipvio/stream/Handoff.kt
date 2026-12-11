package com.ipvio.stream

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.ipvio.stream.HandoffLogic.KeyState
import com.ipvio.stream.HandoffLogic.PHONE
import com.ipvio.stream.HandoffLogic.TV
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address

/**
 * T-091: the TV and one phone share the Stalker login, one device at a time (rules in [HandoffLogic]).
 *
 * Not paired ([role] null): nothing changes, every check here allows everything. Paired: only the device that holds the key
 * may contact the portal ([mayUsePortal], checked in [StalkerApi]); the other one shows the lock card ([HandoffUi]).
 * The phone never downloads lists from the portal: it copies the TV's lists over the home Wi-Fi ([mayDownloadList]).
 *
 * Stored in the prefs file "ipvio_handoff" (new, no existing key is touched). The shared key is stored encrypted with [Secrets].
 */
object Handoff {
    private const val PREFS = "ipvio_handoff"
    /** Copied list files waiting for the next fresh start of the phone app (see [applyStagedLists]). */
    private const val STAGED = ".handoff"

    @Volatile var role: String? = null
        private set
    @Volatile var state: KeyState = KeyState(TV, 0)
        private set
    @Volatile var sharedUrl: String? = null
        private set
    @Volatile private var portalHost: String? = null
    @Volatile private var key: ByteArray? = null
    @Volatile var peerHost: String? = null
        private set
    @Volatile var peerPort: Int = 0
        private set
    @Volatile var peerName: String = ""
        private set
    @Volatile private var homePrint: String? = null
    /** Phone: connected to the home Wi-Fi right now (checked by the network callback). */
    @Volatile var wifiOk: Boolean = false
        private set
    /** Start check (TV: is the phone watching? Phone: did the TV take the key?) not finished yet: portal requests wait. */
    @Volatile private var checking = false
    @Volatile private var wifiNet: Network? = null
    @Volatile private var lastListVer: String? = null

    /** TV: pairing secret shown in the QR code, and until when it is valid. */
    @Volatile var pairSecret: String? = null
        private set
    @Volatile var pairUntil: Long = 0L
        private set

    /** Something changed for the screens ([HandoffUi] redraws). */
    @Volatile var onChange: (() -> Unit)? = null
    /** The player must close now (this device lost the key, or the phone left the home Wi-Fi or the app). */
    @Volatile var onClosePlayer: (() -> Unit)? = null

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var server: HandoffServer? = null
    private var probe: Thread? = null
    @Volatile private var foreground = false

    val paired: Boolean get() = role != null
    val isTv: Boolean get() = role == TV
    val isPhone: Boolean get() = role == PHONE
    /** This device holds the key (or is not paired). */
    val holdsKey: Boolean get() { val r = role ?: return true; return state.holder == r }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun changed() { main.post { runCatching { onChange?.invoke() } } }
    private fun closePlayer() { main.post { runCatching { onClosePlayer?.invoke() } } }

    // ------------------------------------------------------------------ gate (called from network threads)

    /** May this device send anything to the portal now? Not paired: always. */
    fun mayUsePortal(): Boolean {
        val r = role ?: return true
        if (!awaitCheck()) return false
        if (state.holder != r) return false
        if (r == PHONE && !wifiOk) return false
        return true
    }

    /** May a Stalker list be downloaded from the portal? The phone never does; it copies the TV's lists. */
    fun mayDownloadList(): Boolean {
        val r = role ?: return true
        return r == TV && mayUsePortal()
    }

    /** Requests to the portal's own host (logos) while this device does not hold the key are refused (see [DevicePerf]). */
    fun blocksHost(host: String?): Boolean {
        if (role == null || host == null) return false
        val p = portalHost ?: return false
        return host.equals(p, ignoreCase = true) && !mayUsePortal()
    }

    /** Text of a refused portal request (shown as the error of a load or of the player). */
    fun lockedText(): String = when {
        role == PHONE && state.holder == PHONE && !wifiOk -> "Connect the phone to your home Wi-Fi to watch."
        role == PHONE -> "The TV is using the login. Press Watch on phone."
        else -> "Playing on the phone. Press Watch on TV."
    }

    /** Phone: a list refresh was asked for; the phone takes its lists from the TV instead of the portal. */
    fun noDownloadText(): String = if (role == PHONE) "The lists come from the TV and update by themselves after the TV refreshes them."
    else lockedText()

    /** Phone of a pair, for the shared playlist: lists are only read from the stored copy (never from the portal). */
    fun copiedList(url: String): Boolean {
        if (role != PHONE) return false
        val s = sharedUrl ?: return false
        return PlaylistStore.key(url) == PlaylistStore.key(s)
    }

    /**
     * Waits for the start check. False = it did not finish in time, so the portal stays closed (fail closed): the start check
     * can take up to about 20 s when the other device moved to a new address and has to be looked for on the network.
     */
    private fun awaitCheck(): Boolean {
        if (!checking) return true
        if (Looper.myLooper() == Looper.getMainLooper()) return true
        val until = System.currentTimeMillis() + CHECK_MAX_MS
        while (checking && System.currentTimeMillis() < until) Thread.sleep(50)
        return !checking
    }

    /** Longest wait for the start check (state message, look-up on the network, second try). */
    private const val CHECK_MAX_MS = 30_000L

    // ------------------------------------------------------------------ start

    /** Called first thing in MainActivity.onCreate (before the playlist is read). */
    fun init(c: Context) {
        if (this::app.isInitialized) return
        app = c.applicationContext
        val p = prefs(app)
        val r = p.getString("role", null)?.takeIf { it == TV || it == PHONE }
        val k = p.getString("key_enc", null)?.let { Secrets.decrypt(it) } ?: p.getString("key_plain", null)
        val kb = k?.let { HandoffLogic.unhex(it) }?.takeIf { it.size == 32 }
        if (r == null || kb == null) { role = null; return }
        role = r
        key = kb
        state = KeyState.decode(p.getString("state", null)) ?: KeyState(TV, 0)
        sharedUrl = p.getString("url_enc", null)?.let { Secrets.decrypt(it) } ?: p.getString("url_plain", null)
        portalHost = sharedUrl?.let { StalkerLogic.parse(it)?.portal }?.let { runCatching { java.net.URI(it).host }.getOrNull() }
        peerHost = p.getString("peer_host", null)
        peerPort = p.getInt("peer_port", 0)
        peerName = p.getString("peer_name", "").orEmpty()
        homePrint = p.getString("home", null)
        lastListVer = p.getString("list_ver", null)
        if (r == PHONE) { applyStagedLists(); watchWifi(); useTvAgent(p.getString("tv_ua", null), save = false) }
        startServer()
        // Before the first portal request: ask the other device who holds the key
        checking = true
        Thread({ try { startCheck() } finally { checking = false; changed() } }, "handoff-start").start()
    }

    private fun startCheck() {
        if (role == TV) {
            val reply = send("state", timeoutMs = HandoffLogic.START_WAIT_MS.toInt())
            setState(HandoffLogic.tvStart(state, reply?.st))
        } else {
            // Phone: if the TV took the key back meanwhile, follow it. TV off: keep what we had.
            val reply = send("state", timeoutMs = 2_500)
            if (reply?.st != null) setState(HandoffLogic.winner(state, reply.st))
        }
    }

    private fun save() {
        val p = prefs(app).edit()
        p.putString("state", state.encode())
        p.putString("peer_host", peerHost).putInt("peer_port", peerPort).putString("peer_name", peerName)
        p.apply()
    }

    /** New key state; when this device just lost the key, the player closes and the portal session is dropped. */
    @Synchronized
    private fun setState(new: KeyState) {
        val r = role ?: return
        val had = state.holder == r
        state = new
        prefs(app).edit().putString("state", new.encode()).commit()
        if (had && new.holder != r) dropPortal()
        if (!had && new.holder == r) runCatching { DownloadStore.resumeAfterHandoff(app) }
        changed()
    }

    /**
     * This device must stop using the login now: the player closes, the portal session is dropped, requests still running are
     * cancelled, movie downloads pause and recordings stop (each of them streams from the provider too).
     */
    private fun dropPortal() {
        closePlayer()
        runCatching { StalkerApi.forgetSessions() }
        runCatching { DownloadStore.pauseForHandoff(app) }
        main.post { runCatching { Recorder.active.filter { it.running }.forEach { Recorder.stop(app, it) } } }
    }

    // ------------------------------------------------------------------ phone: app on screen or not, Wi-Fi

    fun onForeground() {
        foreground = true
        if (role != PHONE) return
        startProbe()
    }

    fun onBackground() {
        foreground = false
        if (role != PHONE) return
        // Mom left the app or turned the screen off: nothing plays in the background
        if (state.holder == PHONE) dropPortal()
    }

    /** Phone: every [HandoffLogic.PROBE_MS] while the app is open, compare with the TV (it may have taken the key back). */
    private fun startProbe() {
        if (probe?.isAlive == true) return
        probe = Thread({
            while (foreground && role == PHONE) {
                runCatching {
                    val reply = send("state", timeoutMs = 3_000)
                    if (reply?.st != null) setState(HandoffLogic.winner(state, reply.st))
                    reply?.files?.let { stageListsIfNew(it, reply.listVer) }
                }
                Thread.sleep(HandoffLogic.PROBE_MS)
            }
        }, "handoff-probe").apply { isDaemon = true; start() }
    }

    /**
     * Phone: all app traffic goes over the Wi-Fi (never over mobile data, which would come from another internet address),
     * and the Wi-Fi must be the home network saved at pairing.
     */
    private fun watchWifi() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching {
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    wifiNet = network
                    runCatching { cm.bindProcessToNetwork(network) }
                    check(cm.getLinkProperties(network))
                }

                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                    if (network == wifiNet) check(lp)
                }

                override fun onLost(network: Network) {
                    if (network != wifiNet) return
                    // The process stays bound to the lost Wi-Fi: requests fail instead of going over mobile data
                    wifiOk = false
                    if (state.holder == PHONE) dropPortal()
                    changed()
                }

                private fun check(lp: LinkProperties?) {
                    val ok = HandoffLogic.sameHome(homePrint, printOf(lp))
                    if (wifiOk && !ok && state.holder == PHONE) dropPortal()
                    wifiOk = ok
                    changed()
                }
            })
        }
    }

    private fun printOf(lp: LinkProperties?): String? {
        lp ?: return null
        val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        val prefix = lp.linkAddresses.firstOrNull { it.address is Inet4Address }?.prefixLength
        return HandoffLogic.homePrint(gw, prefix)
    }

    /** Home print of the Wi-Fi the phone uses now (null = not on Wi-Fi). */
    private fun currentPrint(): String? {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        @Suppress("DEPRECATION")
        val nets = cm.allNetworks
        val wifi = nets.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } ?: return null
        return printOf(cm.getLinkProperties(wifi))
    }

    /**
     * Phone: video requests without their own browser name carry the system's ("Dalvik/… (Linux; U; Android …; model …)").
     * The phone uses the TV's, so the provider's video servers see the same name from both devices.
     */
    private fun useTvAgent(ua: String?, save: Boolean = true) {
        val v = ua?.takeIf { HandoffLogic.validAgent(it) } ?: return
        if (System.getProperty("http.agent") != v) runCatching { System.setProperty("http.agent", v) }
        if (save && prefs(app).getString("tv_ua", null) != v) prefs(app).edit().putString("tv_ua", v).apply()
    }

    // ------------------------------------------------------------------ continue where the other device stopped

    /** What a device was playing: list entry, episode, live or not, position (ms). */
    class Play(val id: String, val season: Int, val ep: Int, val live: Boolean, val pos: Long)

    /** Set by MainActivity while something plays (position not tracked here; it comes from "Continue watching"). */
    @Volatile var nowPlaying: Play? = null
    /** What this device was playing when it lost the key, and when. */
    @Volatile private var stopped: Play? = null
    @Volatile private var stoppedAt = 0L
    /** This device just took over: MainActivity starts this title (then clears it). */
    @Volatile var resume: Play? = null

    /** MainActivity, main thread: the player is closing because the key went to the other device. */
    fun notePlaying(id: String, season: Int, ep: Int, live: Boolean) {
        stopped = Play(id, season, ep, live, 0L)
        stoppedAt = System.currentTimeMillis()
    }

    /** After losing the key: wait for the player to close and save its position, then describe it for the other device. */
    private fun stoppedPlay(wasPlaying: Boolean): JSONObject? {
        if (!wasPlaying) return null
        val until = System.currentTimeMillis() + 1_500L
        while (System.currentTimeMillis() < until && (stopped == null || System.currentTimeMillis() - stoppedAt > 60_000L)) Thread.sleep(50)
        val p = stopped?.takeIf { System.currentTimeMillis() - stoppedAt < 60_000L } ?: return null
        // The player saves the position when it closes ("Continue watching")
        Thread.sleep(400)
        val pos = if (p.live) 0L else runCatching {
            WatchStore.entries.toList().firstOrNull { it.itemId == p.id && !it.next && it.season == p.season && it.ep == p.ep }?.pos
        }.getOrNull() ?: 0L
        return JSONObject().put("id", p.id).put("s", p.season).put("e", p.ep).put("live", p.live).put("pos", pos)
    }

    private fun takeOver(play: JSONObject?) {
        val o = play ?: return
        val id = o.optString("id").takeIf { it.isNotEmpty() && it.length < 400 } ?: return
        resume = Play(id, o.optInt("s"), o.optInt("e"), o.optBoolean("live"), o.optLong("pos").coerceAtLeast(0L))
        changed()
    }

    // ------------------------------------------------------------------ handover (called from the lock card)

    /** Phone: the TV did not answer; the next press within this time takes the key without the TV ("TV app is off"). */
    @Volatile private var soloUntil = 0L

    /**
     * "Watch on TV" (on the TV) or "Watch on phone" (on the phone). Runs on a background thread; returns a short text for the
     * screen, or "" when this device now holds the key.
     */
    fun takeHere(): String {
        val r = role ?: return ""
        if (state.holder == r) return ""
        return if (r == TV) takeOnTv() else takeOnPhone()
    }

    private fun takeOnTv(): String {
        val until = System.currentTimeMillis() + HandoffLogic.RELEASE_WAIT_MS
        var reply: Reply? = null
        while (reply == null && System.currentTimeMillis() < until) {
            reply = send("release", timeoutMs = 3_000)
            if (reply == null) Thread.sleep(700)
        }
        // The phone did not confirm that it stopped: the TV does not start on its own. Only a second press (the phone is
        // off or its app is closed) takes the login without it.
        if (reply == null) {
            val now = System.currentTimeMillis()
            if (now > soloUntil) {
                soloUntil = now + 30_000L
                return "Mom's phone isn't answering, so the TV didn't start. If the phone app is closed or the phone is off, press Watch on TV again."
            }
            soloUntil = 0L
        } else if (reply.st?.holder != TV) {
            return "The phone did not hand over. Try again."
        }
        // The phone stopped (or does not answer, so it is not streaming): wait the gap, then the TV may start
        val next = if (reply?.st != null) HandoffLogic.winner(state, reply.st) else HandoffLogic.handTo(TV, state)
        Thread.sleep(HandoffLogic.GAP_MS)
        setState(next)
        takeOver(reply?.play)
        // Tell the phone the final number (it may have been off; it learns it at its next start otherwise)
        if (reply == null) send("state", timeoutMs = 1_500)
        return ""
    }

    private fun takeOnPhone(): String {
        if (!wifiOk) return "Connect the phone to your home Wi-Fi first."
        val reply = send("take", timeoutMs = 4_000)
        if (reply?.st != null && reply.st.holder == PHONE) {
            reply.files?.let { stageListsIfNew(it, reply.listVer) }
            Thread.sleep(HandoffLogic.GAP_MS)
            setState(HandoffLogic.winner(state, reply.st))
            takeOver(reply.play)
            return ""
        }
        if (reply != null) return "The TV did not hand over. Try again."
        val now = System.currentTimeMillis()
        if (now > soloUntil) {
            soloUntil = now + 30_000L
            return "The TV isn't answering, so the phone didn't start. If the TV or its app is off, press Watch on phone again."
        }
        soloUntil = 0L
        setState(HandoffLogic.handTo(PHONE, state))
        return ""
    }

    // ------------------------------------------------------------------ messages

    class Reply(val st: KeyState?, val listVer: String?, val files: JSONArray?, val play: JSONObject?)

    /** Signed message to the other device; null = no (valid) answer. */
    private fun send(op: String, timeoutMs: Int): Reply? = signedMessage(op)?.let { postMessage(it, timeoutMs) }

    /** A message with everything taken from this moment (key, role, state, port), sent later by [postMessage]. */
    private class Msg(val k: ByteArray, val body: String, val nonce: String, val role: String, val host: String?, val port: Int)

    private fun signedMessage(op: String): Msg? {
        val k = key ?: return null
        val r = role ?: return null
        val n = HandoffLogic.randomHex(12)
        val body = JSONObject().put("op", op).put("ts", System.currentTimeMillis()).put("n", n)
            .put("from", r).put("st", state.encode()).put("port", server?.port ?: 0).toString()
        return Msg(k, body, n, r, peerHost, peerPort)
    }

    private fun postMessage(m: Msg, timeoutMs: Int = 2_000): Reply? {
        val ans = postToPeer("/h/msg", m.body, m.k, timeoutMs, m.role, m.host, m.port) ?: return null
        return parseReply(ans, m.k, m.nonce)
    }

    private fun postToPeer(
        path: String, body: String, k: ByteArray, timeoutMs: Int, myRole: String, h: String?, hPort: Int,
    ): HandoffNet.Answer? {
        if (h != null && hPort > 0) HandoffNet.post(h, hPort, path, body, HandoffLogic.sign(k, body), timeoutMs)?.let { return it }
        // Address changed (new address from the router)? Look for the other device on the home network
        val other = if (myRole == PHONE) HandoffNet.SERVICE_TV else HandoffNet.SERVICE_PHONE
        val found = HandoffNet.discover(app, other, 4_000) ?: return null
        if (found.first == h && found.second == hPort) return null
        val a = HandoffNet.post(found.first, found.second, path, body, HandoffLogic.sign(k, body), timeoutMs) ?: return null
        // Still paired (not unpaired meanwhile): remember the new address
        if (role == myRole) { peerHost = found.first; peerPort = found.second; save() }
        return a
    }

    private fun parseReply(a: HandoffNet.Answer, k: ByteArray, nonce: String): Reply? {
        if (a.code != 200 || !HandoffLogic.verify(k, a.body, a.sig)) return null
        val o = runCatching { JSONObject(a.body) }.getOrNull() ?: return null
        if (o.optString("rn") != nonce) return null
        if (role == PHONE) useTvAgent(o.optString("ua"))
        return Reply(KeyState.decode(o.optString("st")), o.optString("lv").ifEmpty { null }, o.optJSONArray("files"), o.optJSONObject("play"))
    }

    /** Server side: a signed message from the other device. Returns the signed answer body, or null (refused). */
    internal fun onMessage(body: String, sig: String?, fromHost: String): String? {
        val k = key ?: return null
        if (!HandoffLogic.verify(k, body, sig)) return null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!HandoffLogic.fresh(o.optLong("ts"), System.currentTimeMillis()) || !nonces.accept(o.optString("n"))) return null
        val other = if (role == TV) PHONE else TV
        if (o.optString("from") != other) return null
        // Remember where the other device is now
        val port = o.optInt("port")
        if (HandoffLogic.localHost(fromHost) && port in HandoffLogic.PORTS && (fromHost != peerHost || port != peerPort)) {
            peerHost = fromHost; peerPort = port; save()
        }
        val theirs = KeyState.decode(o.optString("st"))
        var play: JSONObject? = null
        when (o.optString("op")) {
            "state" -> if (theirs != null) setState(HandoffLogic.winner(state, theirs))
            // Phone asks for the key: the TV stops first, then answers (with what it was playing)
            "take" -> if (role == TV) {
                val was = holdsKey && nowPlaying != null
                setState(HandoffLogic.handTo(PHONE, state, theirs))
                play = stoppedPlay(was)
            }
            // TV asks for the key back: the phone stops first, then answers
            "release" -> if (role == PHONE) {
                val was = holdsKey && nowPlaying != null
                setState(HandoffLogic.handTo(TV, state, theirs))
                play = stoppedPlay(was)
            }
            // Unpair a moment later, after the signed answer went out
            "unpair" -> { main.postDelayed({ unpair(app, tellOther = false) }, 1_000L); return answer(k, o, withLists = false) }
            else -> return null
        }
        return answer(k, o, withLists = role == TV, play = play)
    }

    private val nonces = HandoffLogic.Nonces()

    /** Signature of an answer (the other device checks that it came from this device). */
    internal fun signAnswer(a: String): String? = key?.let { HandoffLogic.sign(it, a) }

    private fun answer(k: ByteArray, req: JSONObject, withLists: Boolean, play: JSONObject? = null): String {
        val a = JSONObject().put("ok", true).put("rn", req.optString("n")).put("st", state.encode())
        if (play != null) a.put("play", play)
        if (role == TV) a.put("ua", System.getProperty("http.agent").orEmpty())
        if (withLists) listInfo()?.let { (ver, files) -> a.put("lv", ver).put("files", files) }
        return a.toString()
    }

    // ------------------------------------------------------------------ lists (TV hands its files to the phone)

    private var infoCache: Pair<String, JSONArray>? = null
    /**
     * Lock of the list files only. Not the object's own lock: [setState] uses that one, and a handover must never wait for a
     * list download or for checksums of large files.
     */
    private val listLock = Any()

    /** TV: version and checksums of the shared playlist's list files (checksums only recomputed when a file changed). */
    private fun listInfo(): Pair<String, JSONArray>? = synchronized(listLock) { listInfoLocked() }

    private fun listInfoLocked(): Pair<String, JSONArray>? {
        val u = sharedUrl ?: return null
        val names = HandoffLogic.listFiles(PlaylistStore.key(u))
        val files = names.map { File(app.filesDir, it) }.filter { it.isFile }
        if (files.none { it.name.endsWith(".bin") }) return null
        val ver = HandoffLogic.listVersion(files.map { it.length() to it.lastModified() })
        infoCache?.let { if (it.first == ver) return it }
        val a = JSONArray()
        for (f in files) a.put(JSONObject().put("n", f.name).put("s", f.length()).put("h", sha256Of(f) ?: return null))
        return (ver to a).also { infoCache = it }
    }

    private fun sha256Of(f: File): String? = runCatching {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val buf = ByteArray(1 shl 16); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        HandoffLogic.hex(md.digest())
    }.getOrNull()

    /** Server side: may the phone download this file? Only the shared playlist's list files, only to the paired phone. */
    internal fun fileFor(body: String, sig: String?): File? {
        val k = key ?: return null
        if (role != TV || !HandoffLogic.verify(k, body, sig)) return null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!HandoffLogic.fresh(o.optLong("ts"), System.currentTimeMillis()) || !nonces.accept(o.optString("n"))) return null
        val u = sharedUrl ?: return null
        val name = o.optString("name")
        if (!HandoffLogic.allowedFile(PlaylistStore.key(u), name)) return null
        return File(app.filesDir, name).takeIf { it.isFile }
    }

    /** Phone: download the TV's list files when they changed; they are used at the next fresh start of the app. */
    private fun stageListsIfNew(files: JSONArray, ver: String?) {
        synchronized(listLock) { stageListsLocked(files, ver) }
    }

    private fun stageListsLocked(files: JSONArray, ver: String?) {
        if (ver == null || ver == lastListVer) return
        val k = key ?: return
        if (downloadLists(files, k, staged = true)) {
            lastListVer = ver
            prefs(app).edit().putString("list_ver", ver).apply()
        }
    }

    /** Download every listed file and check its checksum; [staged] = keep under a waiting name until the next start. */
    private fun downloadLists(files: JSONArray, k: ByteArray, staged: Boolean): Boolean {
        val u = sharedUrl ?: return false
        val pk = PlaylistStore.key(u)
        val done = ArrayList<Pair<File, File>>()
        for (i in 0 until files.length()) {
            val o = files.optJSONObject(i) ?: return false
            val name = o.optString("n")
            if (!HandoffLogic.allowedFile(pk, name)) return false
            val tmp = File(app.filesDir, "$name.part-handoff")
            val body = JSONObject().put("ts", System.currentTimeMillis()).put("n", HandoffLogic.randomHex(12)).put("name", name).toString()
            val h = peerHost ?: return false
            val sha = HandoffNet.download(h, peerPort, body, HandoffLogic.sign(k, body), tmp)
            if (sha == null || sha != o.optString("h") || tmp.length() != o.optLong("s")) { tmp.delete(); done.forEach { it.first.delete() }; return false }
            done.add(tmp to File(app.filesDir, if (staged) name + STAGED else name))
        }
        for ((tmp, dest) in done) { dest.delete(); if (!tmp.renameTo(dest)) return false }
        return true
    }

    /** Phone, fresh start: put the waiting list files in place before the playlist is read. */
    private fun applyStagedLists() {
        runCatching {
            app.filesDir.listFiles { f -> f.name.endsWith(STAGED) }?.forEach { f ->
                val dest = File(app.filesDir, f.name.removeSuffix(STAGED))
                dest.delete()
                f.renameTo(dest)
            }
        }
    }

    // ------------------------------------------------------------------ pairing

    private fun startServer() {
        if (server != null) return
        val s = HandoffServer(if (role == PHONE) HandoffNet.SERVICE_PHONE else HandoffNet.SERVICE_TV)
        if (s.start(app)) server = s
    }

    /** TV: show a QR code for pairing. Returns the address in the code, or null when the TV is not on a Wi-Fi/LAN. */
    fun startPairing(c: Context): String? {
        if (!this::app.isInitialized) init(c)
        if (role == PHONE) return null
        val ip = PhoneImport.localIp() ?: return null
        startServer()
        val port = server?.port ?: return null
        val secret = HandoffLogic.randomHex(16)
        pairSecret = secret
        pairUntil = System.currentTimeMillis() + HandoffLogic.PAIR_MS
        return HandoffLogic.pairPageUrl(ip, port, secret)
    }

    fun cancelPairing() {
        pairSecret = null; pairUntil = 0L
        if (role == null) { server?.stop(); server = null }
    }

    /** TV: the QR page may only be shown for the current pairing code. */
    internal fun pairPageFor(secret: String?): Pair<String, Int>? {
        val s = pairSecret ?: return null
        if (System.currentTimeMillis() > pairUntil || secret?.lowercase() != s) return null
        val ip = PhoneImport.localIp() ?: return null
        return ip to (server?.port ?: return null)
    }

    /**
     * TV: the phone proves it knows the pairing secret. The answer (encrypted with a key from that secret) holds the shared key,
     * the login exactly as stored, and the list files. The pairing secret is used once.
     */
    @Synchronized
    internal fun onPair(body: String, sig: String?, fromHost: String): String? {
        val s = pairSecret ?: return null
        if (System.currentTimeMillis() > pairUntil) return null
        val sb = HandoffLogic.unhex(s) ?: return null
        if (!HandoffLogic.verify(HandoffLogic.derive(sb, "pair-req"), body, sig)) return null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!HandoffLogic.fresh(o.optLong("ts"), System.currentTimeMillis()) || !nonces.accept(o.optString("n"))) return null
        val port = o.optInt("port")
        if (!HandoffLogic.localHost(fromHost) || port !in HandoffLogic.PORTS) return null
        val url = PlaylistStore.allUrls(app).firstOrNull { StalkerLogic.isSource(it) } ?: return null
        val name = PlaylistStore.hostOf(url)
        val shared = HandoffLogic.randomHex(32)
        // Become the TV of this pair (the key starts on the TV)
        pairSecret = null; pairUntil = 0L
        val p = prefs(app).edit()
        p.putString("role", TV)
        Secrets.encrypt(shared)?.let { p.putString("key_enc", it).remove("key_plain") } ?: p.putString("key_plain", shared)
        Secrets.encrypt(url)?.let { p.putString("url_enc", it).remove("url_plain") } ?: p.putString("url_plain", url)
        p.putString("state", KeyState(TV, maxOf(state.gen, 0L)).encode())
        p.putString("peer_host", fromHost).putInt("peer_port", port).putString("peer_name", o.optString("name").take(40))
        p.commit()
        role = TV; key = HandoffLogic.unhex(shared); sharedUrl = url
        portalHost = StalkerLogic.parse(url)?.portal?.let { runCatching { java.net.URI(it).host }.getOrNull() }
        state = KeyState(TV, state.gen)
        peerHost = fromHost; peerPort = port; peerName = o.optString("name").take(40)
        val payload = JSONObject().put("key", shared).put("url", url).put("name", name).put("st", state.encode())
            .put("tv", Build.MODEL ?: "TV").put("ua", System.getProperty("http.agent").orEmpty())
            // Same language selection as the TV, so the phone can use the TV's stored list as it is
            .put("hidden", LangTagLogic.encode(LangFilter.hidden)).put("all", LangFilter.allChosen)
        listInfo()?.let { (ver, files) -> payload.put("lv", ver).put("files", files) }
        changed()
        val enc = HandoffLogic.encrypt(HandoffLogic.derive(sb, "pair-enc"), payload.toString())
        return JSONObject().put("rn", o.optString("n")).put("d", enc).toString()
    }

    /** Android 17+: without "Nearby devices" the app can't open connections to the other device (they just time out). */
    fun localNetworkAllowed(c: Context): Boolean = !HandoffLogic.needsLocalNetwork(
        Build.VERSION.SDK_INT,
        Build.VERSION.SDK_INT < HandoffLogic.LOCAL_NETWORK_SDK ||
            c.checkSelfPermission(HandoffLogic.LOCAL_NETWORK_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    )

    const val LOCAL_NETWORK_TEXT = "Allow \"Nearby devices\" for IPVIO Stream, so the phone can reach the TV on your Wi-Fi."

    /** Phone: pairing from the QR code's link. Runs on a background thread; returns "" on success or a text for the screen. */
    fun pairWith(c: Context, link: String): String {
        if (!this::app.isInitialized) init(c)
        val l = HandoffLogic.parseLink(link) ?: return "This pairing code is not valid. Show a new code on the TV."
        if (role == TV) return "This device is already the TV of a pair."
        if (!localNetworkAllowed(app)) return LOCAL_NETWORK_TEXT
        val print = currentPrint() ?: return "Connect the phone to your home Wi-Fi first."
        if (server == null) { val s = HandoffServer(HandoffNet.SERVICE_PHONE); if (s.start(app)) server = s }
        val myPort = server?.port ?: return "The phone could not open its connection. Restart the app and try again."
        val sb = HandoffLogic.unhex(l.secret) ?: return "This pairing code is not valid."
        val nonce = HandoffLogic.randomHex(12)
        val body = JSONObject().put("ts", System.currentTimeMillis()).put("n", nonce).put("port", myPort)
            .put("name", (Build.MODEL ?: "Phone").take(40)).toString()
        val a = HandoffNet.post(l.host, l.port, "/h/pair", body, HandoffLogic.sign(HandoffLogic.derive(sb, "pair-req"), body), 6_000)
            ?: return "Can't reach the TV. Phone and TV must be on the same home Wi-Fi, not a guest network. If they are, the router may keep devices apart (often called AP or client isolation); turn that off in the router settings."
        if (a.code != 200) return "The TV refused the code. Show a new code on the TV and scan it again."
        val o = runCatching { JSONObject(a.body) }.getOrNull() ?: return "The TV sent an unknown answer."
        if (o.optString("rn") != nonce) return "The TV sent an unknown answer."
        val plain = HandoffLogic.decrypt(HandoffLogic.derive(sb, "pair-enc"), o.optString("d")) ?: return "The TV's answer could not be read."
        val d = JSONObject(plain)
        val shared = d.optString("key")
        val kb = HandoffLogic.unhex(shared)?.takeIf { it.size == 32 } ?: return "The TV's answer could not be read."
        val url = PlaylistLogic.normalizeUrl(d.optString("url"))?.takeIf { StalkerLogic.isSource(it) } ?: return "The TV has no portal login to share."
        val st = KeyState.decode(d.optString("st")) ?: KeyState(TV, 0)
        // Files first: without the TV's lists the phone would have to download them from the portal
        key = kb; sharedUrl = url; peerHost = l.host; peerPort = l.port
        val files = d.optJSONArray("files") ?: return "The TV has no saved lists yet. Load the lists on the TV first."
        if (!downloadLists(files, kb, staged = false)) return "Copying the lists from the TV failed. Try again."
        val p = prefs(app).edit()
        p.putString("role", PHONE)
        Secrets.encrypt(shared)?.let { p.putString("key_enc", it).remove("key_plain") } ?: p.putString("key_plain", shared)
        Secrets.encrypt(url)?.let { p.putString("url_enc", it).remove("url_plain") } ?: p.putString("url_plain", url)
        p.putString("state", st.encode()).putString("home", print).putString("list_ver", d.optString("lv"))
        p.putString("peer_host", l.host).putInt("peer_port", l.port).putString("peer_name", d.optString("tv").take(40))
        p.commit()
        // In memory too: until the app restarts, the gate must already treat this device as the paired phone
        role = PHONE; state = st; homePrint = print
        portalHost = StalkerLogic.parse(url)?.portal?.let { runCatching { java.net.URI(it).host }.getOrNull() }
        useTvAgent(d.optString("ua"))
        Profiles.sp(app, "ipvio_lang").edit().putString("hidden", LangTagLogic.encode(LangTagLogic.decode(d.optString("hidden"))))
            .putBoolean("all", d.optBoolean("all")).commit()
        // The login exactly as the TV stores it (same MAC, serial, device IDs, box model)
        PlaylistStore.importLists(app, JSONArray().put(JSONObject().put("name", d.optString("name")).put("url", url)))
        val i = PlaylistStore.allUrls(app).indexOf(url)
        if (i >= 0) PlaylistStore.activate(app, i)
        return ""
    }

    /** Unpair on this device (and tell the other one). The phone also removes the copied login and lists. */
    fun unpair(c: Context, tellOther: Boolean = true) {
        if (!this::app.isInitialized) init(c)
        // The signed message is built now, before the fields below are cleared (the thread runs after that)
        val msg = if (tellOther) signedMessage("unpair") else null
        if (msg != null) Thread({ runCatching { postMessage(msg) } }, "handoff-unpair").start()
        val wasPhone = role == PHONE
        // The phone was watching: it stops now (its copied login is removed below)
        if (wasPhone && state.holder == PHONE) dropPortal()
        val url = sharedUrl
        prefs(app).edit().clear().commit()
        role = null; key = null; peerHost = null; peerPort = 0; peerName = ""
        state = KeyState(TV, 0)
        if (wasPhone && url != null) {
            val i = PlaylistStore.allUrls(app).indexOf(url)
            if (i >= 0) PlaylistStore.remove(app, i)
            runCatching { cmUnbind() }
        }
        sharedUrl = null; portalHost = null
        server?.stop(); server = null
        changed()
    }

    private fun cmUnbind() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        cm.bindProcessToNetwork(null)
    }
}
