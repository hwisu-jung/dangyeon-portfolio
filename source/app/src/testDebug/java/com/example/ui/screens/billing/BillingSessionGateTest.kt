package com.example.ui.screens.billing

import org.junit.Assert.*
import org.junit.Test

class BillingSessionGateTest {
    @Test fun duplicatePurchaseIsBlockedUntilFinished() {
        val gate = BillingSessionGate()
        gate.change("alice")
        val session = gate.beginPurchase()
        assertNotNull(session)
        assertNull(gate.beginPurchase())
        gate.finishPurchase(session)
        assertNotNull(gate.beginPurchase())
    }

    @Test fun oldResponseCannotAffectAnotherSessionEvenWhenReturningToSameUid() {
        val gate = BillingSessionGate()
        gate.change("alice")
        val old = gate.beginPurchase()!!
        gate.change("bob")
        assertFalse(gate.accepts(old))
        gate.change("alice")
        val current = gate.beginPurchase()
        gate.finishPurchase(old)
        assertEquals(current, gate.purchase)
        assertFalse(gate.accepts(old))
    }

    @Test fun signedOutUsersCannotStartOrReceivePurchase() {
        val gate = BillingSessionGate()
        assertNull(gate.beginPurchase())
        gate.change("alice")
        val session = gate.beginPurchase()!!
        gate.change(null)
        assertFalse(gate.accepts(session))
        assertNull(gate.purchase)
    }
}
