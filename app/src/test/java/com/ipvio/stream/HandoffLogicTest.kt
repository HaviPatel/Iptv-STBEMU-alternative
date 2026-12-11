package com.ipvio.stream

import com.ipvio.stream.HandoffLogic.KeyState
import com.ipvio.stream.HandoffLogic.PHONE
import com.ipvio.stream.HandoffLogic.TV
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-091: one device at a time. Key rules, pairing links, signing and encryption of the handoff between TV and phone. */
class HandoffLogicTest {
    @Test fun higherNumberWinsAndTheTvWinsATie() {
        assertEquals(KeyState(PHONE, 5), HandoffLogic.winner(KeyState(TV, 4), KeyState(PHONE, 5)))
        assertEquals(KeyState(TV, 6), HandoffLogic.winner(KeyState(PHONE, 5), KeyState(TV, 6)))
        assertEquals(KeyState(TV, 5), HandoffLogic.winner(KeyState(PHONE, 5), KeyState(TV, 5)))
        assertEquals(KeyState(TV, 5), HandoffLogic.winner(KeyState(TV, 5), KeyState(PHONE, 5)))
    }

    @Test fun handingOverAlwaysRaisesTheNumber() {
        assertEquals(KeyState(PHONE, 1), HandoffLogic.handTo(PHONE, KeyState(TV, 0)))
        assertEquals(KeyState(TV, 8), HandoffLogic.handTo(TV, KeyState(TV, 3), KeyState(PHONE, 7)))
    }

    @Test fun tvStartFollowsThePhoneOrTakesTheKeyBack() {
        // The phone took the key while the TV app was off and still answers: the TV stays locked
        assertEquals(KeyState(PHONE, 4), HandoffLogic.tvStart(KeyState(TV, 3), KeyState(PHONE, 4)))
        // The phone does not answer: it is not streaming, the TV takes the key with a higher number
        assertEquals(KeyState(TV, 5), HandoffLogic.tvStart(KeyState(PHONE, 4), null))
        // TV held the key and the phone is off: the number goes up by one
        assertEquals(KeyState(TV, 4), HandoffLogic.tvStart(KeyState(TV, 3), null))
        // The phone took the key alone (PHONE 4) while the TV was off and is not answering now: when it comes back, the TV keeps it
        assertEquals(KeyState(TV, 4), HandoffLogic.winner(HandoffLogic.tvStart(KeyState(TV, 3), null), KeyState(PHONE, 4)))
        assertTrue(HandoffLogic.holds(TV, KeyState(TV, 3)))
        assertFalse(HandoffLogic.holds(PHONE, KeyState(TV, 3)))
    }

    @Test fun keyStateRoundTripAndBadInput() {
        assertEquals(KeyState(PHONE, 12), KeyState.decode(KeyState(PHONE, 12).encode()))
        assertNull(KeyState.decode("box:1"))
        assertNull(KeyState.decode("tv:-1"))
        assertNull(KeyState.decode("tv"))
        assertNull(KeyState.decode(null))
    }

    @Test fun pairingLinkOnlyAcceptsTheHomeNetwork() {
        val k = "0123456789abcdef0123456789abcdef"
        val l = HandoffLogic.parseLink(HandoffLogic.appLink("192.168.1.20", 8790, k))
        assertNotNull(l)
        assertEquals("192.168.1.20", l!!.host)
        assertEquals(8790, l.port)
        assertEquals(k, l.secret)
        assertNotNull(HandoffLogic.parseLink(HandoffLogic.pairPageUrl("10.0.0.5", 8795, k)))
        assertNull(HandoffLogic.parseLink(HandoffLogic.appLink("8.8.8.8", 8790, k)))
        assertNull(HandoffLogic.parseLink(HandoffLogic.appLink("192.168.1.20", 80, k)))
        assertNull(HandoffLogic.parseLink(HandoffLogic.appLink("192.168.1.20", 8790, "short")))
        assertNull(HandoffLogic.parseLink("ipvio://pair?h=tv.local&p=8790&k=$k"))
        assertTrue(HandoffLogic.localHost("172.20.3.4"))
        assertFalse(HandoffLogic.localHost("172.32.3.4"))
    }

    @Test fun signedMessagesAreCheckedAndUsedOnce() {
        val key = HandoffLogic.unhex(HandoffLogic.randomHex(32))!!
        val body = """{"op":"take","ts":1,"n":"abc"}"""
        val sig = HandoffLogic.sign(key, body)
        assertTrue(HandoffLogic.verify(key, body, sig))
        assertFalse(HandoffLogic.verify(key, body.replace("take", "state"), sig))
        assertFalse(HandoffLogic.verify(HandoffLogic.derive(key, "other"), body, sig))
        assertFalse(HandoffLogic.verify(key, body, null))
        val n = HandoffLogic.Nonces(2)
        assertTrue(n.accept("a"))
        assertFalse(n.accept("a"))
        assertTrue(n.accept("b")); assertTrue(n.accept("c"))
        assertFalse(n.accept(""))
        assertTrue(HandoffLogic.fresh(1_000_000L, 1_000_000L + 60_000L))
        assertFalse(HandoffLogic.fresh(1_000_000L, 1_000_000L + HandoffLogic.MAX_SKEW_MS + 1))
    }

    @Test fun encryptionRoundTripAndTampering() {
        val key = HandoffLogic.unhex(HandoffLogic.randomHex(32))!!
        val t = HandoffLogic.encrypt(key, "stalker:http://portal.example#mac=00:1A:79:00:00:01")
        assertEquals("stalker:http://portal.example#mac=00:1A:79:00:00:01", HandoffLogic.decrypt(key, t))
        val broken = t.dropLast(2) + (if (t.endsWith("00")) "11" else "00")
        assertNull(HandoffLogic.decrypt(key, broken))
        assertNull(HandoffLogic.decrypt(HandoffLogic.derive(key, "x"), t))
    }

    @Test fun homeNetworkAndListFiles() {
        assertEquals("192.168.1.1/24", HandoffLogic.homePrint("192.168.1.1", 24))
        assertNull(HandoffLogic.homePrint("8.8.8.8", 24))
        assertNull(HandoffLogic.homePrint("192.168.1.1", null))
        assertTrue(HandoffLogic.sameHome("192.168.1.1/24", "192.168.1.1/24"))
        assertFalse(HandoffLogic.sameHome("192.168.1.1/24", "192.168.0.1/24"))
        assertFalse(HandoffLogic.sameHome("192.168.1.1/24", null))
        assertTrue(HandoffLogic.allowedFile(42, "pl_42.bin"))
        assertFalse(HandoffLogic.allowedFile(42, "pl_43.bin"))
        assertFalse(HandoffLogic.allowedFile(42, "../shared_prefs/ipvio.xml"))
    }

    @Test fun onlyAPlainUserAgentFromTheTvIsUsed() {
        assertTrue(HandoffLogic.validAgent("Dalvik/2.1.0 (Linux; U; Android 11; AFTKRT Build/RS8101.1849N)"))
        assertFalse(HandoffLogic.validAgent("short"))
        assertFalse(HandoffLogic.validAgent("Dalvik/2.1.0\r\nX-Evil: 1"))
        assertFalse(HandoffLogic.validAgent("x".repeat(241)))
    }

    @Test fun androidSeventeenNeedsTheLocalNetworkPermissionToReachTheOtherDevice() {
        assertTrue(HandoffLogic.needsLocalNetwork(37, granted = false))
        assertTrue(HandoffLogic.needsLocalNetwork(38, granted = false))
        assertFalse(HandoffLogic.needsLocalNetwork(37, granted = true))
        assertFalse(HandoffLogic.needsLocalNetwork(36, granted = false))
        assertFalse(HandoffLogic.needsLocalNetwork(30, granted = false))
    }
}
