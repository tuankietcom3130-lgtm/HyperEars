package dev.hyperears.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionIslandLedgerTest {
    @Test fun disconnectOnlyForKnownPhysicalConnectionAndOnlyOnce() {
        val ledger = ConnectionIslandLedger<String>()
        assertNull(ledger.consume("a", "one", true))
        ledger.remember("a", "one", "headset")
        assertNull(ledger.consume("a", "one", false))
        assertEquals("headset", ledger.consume("a", "one", true))
        assertNull(ledger.consume("a", "one", true))
    }

    @Test fun oldConnectionCannotConsumeNewConnectionOrAnotherDevice() {
        val ledger = ConnectionIslandLedger<String>()
        ledger.remember("a", "old", "old")
        ledger.remember("a", "new", "fresh")
        ledger.remember("b", "other", "other device")
        assertNull(ledger.consume("a", "old", true))
        assertEquals("fresh", ledger.consume("a", "new", true))
        assertEquals("other device", ledger.consume("b", null, true))
    }

    @Test fun clearingOrForgettingRemovesStaleDevice() {
        val ledger = ConnectionIslandLedger<String>()
        ledger.remember("a", "one", "a")
        ledger.remember("b", "two", "b")
        ledger.forget("a")
        assertNull(ledger.consume("a", "one", true))
        ledger.clear()
        assertNull(ledger.consume("b", "two", true))
    }
}
