package com.ipvio.stream

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * T-091: one provider login used on the TV and on one phone in the same home, never at the same time (without Android,
 * testable). Only the device that holds the "key" may contact the portal. Every handover raises [KeyState.gen]; when the two
 * devices disagree, the higher number wins, and on a tie the TV wins (both sides apply the same rule, see [winner]).
 *
 * Messages between the two devices are signed with a key both got at pairing (HMAC-SHA256 over the whole body, plus a time
 * and a one-time number against replays). The login itself only travels encrypted (AES-GCM).
 */
object HandoffLogic {
    const val TV = "tv"
    const val PHONE = "phone"

    /** Ports of the handoff server (separate from the phone-remote server on 8765 to 8775). */
    val PORTS = 8790..8795

    /** A pairing code on the TV is valid this long. */
    const val PAIR_MS = 5 * 60_000L
    /** Messages older or newer than this (clock difference included) are refused. */
    const val MAX_SKEW_MS = 5 * 60_000L
    /** Pause between the stop on one device and the start on the other, so two portal sessions never overlap. */
    const val GAP_MS = 3_000L
    /** "Watch on TV" while the phone does not answer: the TV keeps trying this long, then takes the key. */
    const val RELEASE_WAIT_MS = 10_000L
    /** TV app start: wait this long for the phone's answer before the first portal request. */
    const val START_WAIT_MS = 4_000L
    /** The phone checks the TV this often while it holds the key. */
    const val PROBE_MS = 20_000L

    data class KeyState(val holder: String, val gen: Long) {
        fun encode(): String = "$holder:$gen"

        companion object {
            fun decode(s: String?): KeyState? {
                val p = s?.split(':') ?: return null
                if (p.size != 2) return null
                val h = p[0].takeIf { it == TV || it == PHONE } ?: return null
                val g = p[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
                return KeyState(h, g)
            }
        }
    }

    /** Which state counts when the two devices disagree: higher [KeyState.gen]; on a tie the TV's claim. */
    fun winner(a: KeyState, b: KeyState): KeyState = when {
        a.gen > b.gen -> a
        b.gen > a.gen -> b
        a.holder == TV -> a
        else -> b
    }

    /** Hand the key to [holder]: one number higher than anything either side has seen. */
    fun handTo(holder: String, local: KeyState, seen: KeyState? = null): KeyState =
        KeyState(holder, maxOf(local.gen, seen?.gen ?: 0L) + 1)

    /**
     * TV app start. [peer] = what the phone answered, null = it did not answer within [START_WAIT_MS].
     * A phone that does not answer is not streaming (it only streams while its app is open), so the TV takes the key, always
     * one number higher: a key the phone took alone while the TV was off (at most one higher than the TV's) then ties, and on
     * a tie the TV wins, so opening the phone app later never stops the TV.
     */
    fun tvStart(local: KeyState, peer: KeyState?): KeyState {
        if (peer != null) return winner(local, peer)
        return handTo(TV, local)
    }

    /** May this device ([me]) contact the portal with [state]? */
    fun holds(me: String, state: KeyState): Boolean = state.holder == me

    // ------------------------------------------------------------------ pairing links

    class PairLink(val host: String, val port: Int, val secret: String)

    /** Address in the QR code on the TV: opens a small page on the TV that hands over to the app. */
    fun pairPageUrl(host: String, port: Int, secret: String): String = "http://$host:$port/pair?k=$secret"

    /** Link the page opens in the app (intent filter in the manifest). */
    fun appLink(host: String, port: Int, secret: String): String = "ipvio://pair?h=$host&p=$port&k=$secret"

    /** Android intent link for browsers (opens the installed app, or nothing). */
    fun intentLink(host: String, port: Int, secret: String): String =
        "intent://pair?h=$host&p=$port&k=$secret#Intent;scheme=ipvio;package=com.ipvio.stream;end"

    private val HOST = Regex("""^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$""")
    private val SECRET = Regex("""^[0-9a-f]{32}$""")

    /** Only a private IPv4 address on the home network counts (no names, no public addresses). */
    fun localHost(h: String?): Boolean {
        val t = h?.trim() ?: return false
        if (!HOST.matches(t)) return false
        val p = t.split('.').map { it.toInt() }
        return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
    }

    /** Parse "ipvio://pair?h=…&p=…&k=…" (or the page address); null = not a valid pairing link. */
    fun parseLink(raw: String?): PairLink? {
        val s = raw?.trim() ?: return null
        val q = s.substringAfter('?', "")
        if (q.isEmpty()) return null
        val m = HashMap<String, String>()
        for (kv in q.split('&')) { val i = kv.indexOf('='); if (i > 0) m[kv.substring(0, i)] = kv.substring(i + 1) }
        // The page address "http://HOST:PORT/pair?k=…" carries host and port in front instead of in the query
        val auth = if (s.startsWith("http://", true)) s.substring(7).substringBefore('/').substringBefore('?') else ""
        val h = m["h"] ?: auth.substringBefore(':').takeIf { it.isNotEmpty() } ?: return null
        val p = (m["p"] ?: auth.substringAfter(':', "")).toIntOrNull()?.takeIf { it in PORTS } ?: return null
        val k = m["k"]?.lowercase()?.takeIf { SECRET.matches(it) } ?: return null
        if (!localHost(h)) return null
        return PairLink(h, p, k)
    }

    /** A browser name taken over from the TV: printable ASCII only, not too long (it goes into request headers). */
    /** Android 17 (API 37) blocks home-network connections of apps that target it until "Nearby devices" is allowed. */
    const val LOCAL_NETWORK_SDK = 37
    const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** True when this device must ask for the local network permission before it can reach the other device. */
    fun needsLocalNetwork(sdk: Int, granted: Boolean): Boolean = sdk >= LOCAL_NETWORK_SDK && !granted

    fun validAgent(ua: String): Boolean = ua.length in 8..240 && ua.all { it.code in 32..126 }

    // ------------------------------------------------------------------ home network

    /** "Fingerprint" of the Wi-Fi network: router address and network size, e.g. "192.168.1.1/24". */
    fun homePrint(gateway: String?, prefix: Int?): String? {
        if (!localHost(gateway) || prefix == null || prefix !in 8..30) return null
        return "$gateway/$prefix"
    }

    /** Same home network as at pairing? No saved print (very old pairing) = only the Wi-Fi itself counts. */
    fun sameHome(saved: String?, now: String?): Boolean = now != null && (saved == null || saved == now)

    // ------------------------------------------------------------------ crypto helpers

    private val rnd = SecureRandom()

    fun randomHex(bytes: Int): String = hex(ByteArray(bytes).also { rnd.nextBytes(it) })

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    fun unhex(h: String): ByteArray? {
        if (h.length % 2 != 0) return null
        val out = ByteArray(h.length / 2)
        for (i in out.indices) out[i] = (h.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null).toByte()
        return out
    }

    fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** Key for one purpose from a secret (pairing secret or shared key). */
    fun derive(secret: ByteArray, label: String): ByteArray = hmac(secret, ("ipvio-handoff-" + label).toByteArray(Charsets.UTF_8))

    fun sign(key: ByteArray, body: String): String = hex(hmac(key, body.toByteArray(Charsets.UTF_8)))

    fun verify(key: ByteArray, body: String, sig: String?): Boolean {
        val want = unhex(sig?.trim()?.lowercase() ?: return false) ?: return false
        return MessageDigest.isEqual(want, hmac(key, body.toByteArray(Charsets.UTF_8)))
    }

    fun sha256(b: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(b))

    /** AES-GCM with a fresh 12-byte IV: "IV:ciphertext" in hex. */
    fun encrypt(key32: ByteArray, plain: String): String {
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(128, iv))
        return hex(iv) + ":" + hex(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** null when the text was changed or the key is wrong. */
    fun decrypt(key32: ByteArray, token: String): String? = runCatching {
        val p = token.split(':')
        if (p.size != 2) return null
        val iv = unhex(p[0]) ?: return null
        val ct = unhex(p[1]) ?: return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(128, iv))
        String(c.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    /** Time window of a message ([MAX_SKEW_MS] either way). */
    fun fresh(ts: Long, now: Long): Boolean = kotlin.math.abs(now - ts) <= MAX_SKEW_MS

    /** Remembers recent one-time numbers: the same signed message is accepted only once. */
    class Nonces(private val max: Int = 256) {
        private val seen = LinkedHashSet<String>()

        /** true = new (accepted), false = already seen or empty. */
        @Synchronized
        fun accept(n: String?): Boolean {
            if (n.isNullOrBlank() || n.length > 64) return false
            if (!seen.add(n)) return false
            while (seen.size > max) seen.remove(seen.first())
            return true
        }
    }

    // ------------------------------------------------------------------ files copied from the TV

    /** List files of the shared playlist that the phone copies from the TV (never anything else). */
    fun listFiles(key: Int): List<String> = listOf("pl_$key.bin", "pl_$key.m3u.gz", "stalker_more_$key.tsv", "stalker_cats_$key.tsv")

    /** A file name the TV hands out for playlist [key]: only these exact names, no paths. */
    fun allowedFile(key: Int, name: String?): Boolean = name != null && name in listFiles(key)

    /** Version of the TV's lists: changes whenever the TV saved new lists. */
    fun listVersion(sizes: List<Pair<Long, Long>>): String = sizes.joinToString("|") { "${it.first}.${it.second}" }
}
