package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.data.sync.IdentityState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A2 identity gate behavior. The shell must consume Loading/Ready/Failed and
 * must never show Home while identity is loading, failed, or a late-decoded
 * PIN makes the picker mandatory.
 */
class IdentityGateBehaviorTest {

    @Test
    fun `gate view is ready only when both identity stores decoded`() {
        assertEquals(
            IdentityGateView.READY,
            identityGateView(IdentityState.READY, IdentityState.READY)
        )
        assertEquals(
            IdentityGateView.LOADING,
            identityGateView(IdentityState.READY, IdentityState.LOADING)
        )
        assertEquals(
            IdentityGateView.LOADING,
            identityGateView(IdentityState.LOADING, IdentityState.READY)
        )
        assertEquals(
            IdentityGateView.LOADING,
            identityGateView(IdentityState.LOADING, IdentityState.LOADING)
        )
    }

    @Test
    fun `failed is reachable and wins over loading`() {
        assertEquals(
            IdentityGateView.FAILED,
            identityGateView(IdentityState.FAILED, IdentityState.LOADING)
        )
        assertEquals(
            IdentityGateView.FAILED,
            identityGateView(IdentityState.LOADING, IdentityState.FAILED)
        )
        assertEquals(
            IdentityGateView.FAILED,
            identityGateView(IdentityState.FAILED, IdentityState.READY)
        )
    }

    @Test
    fun `loading and failed launch entries never use home`() {
        listOf(IdentityGateView.LOADING, IdentityGateView.FAILED).forEach { view ->
            listOf(false, true).forEach { pickerOnLaunch ->
                assertTrue(
                    "view=$view pickerOnLaunch=$pickerOnLaunch must open the picker",
                    identityGateNeedsPicker(view, pickerOnLaunch)
                )
            }
        }
        assertFalse(
            "a ready launch without picker gate may open Home",
            identityGateNeedsPicker(IdentityGateView.READY, pickerOnLaunch = false)
        )
        assertTrue(
            "a ready launch with picker gate must open the picker",
            identityGateNeedsPicker(IdentityGateView.READY, pickerOnLaunch = true)
        )
    }

    @Test
    fun `delayed pin decode after a settled ready launch forces the picker`() {
        // Initial composition: stores ready, no PIN yet, picker switched off,
        // so the viewer can land on Home.
        val initial = identityGateMove(
            view = IdentityGateView.READY,
            pickerRequired = false,
            onPicker = false,
            gateSettled = true,
            pickerOnLaunch = false
        )
        assertEquals(IdentityGateMove.NONE, initial)

        // Delayed vault/profile decode reveals a PIN while Home is visible.
        val latePin = identityGateMove(
            view = IdentityGateView.READY,
            pickerRequired = true,
            onPicker = false,
            gateSettled = true,
            pickerOnLaunch = false
        )
        assertEquals(
            "late PIN must pull Home back to the picker gate",
            IdentityGateMove.TO_PICKER,
            latePin
        )
    }

    @Test
    fun `loading launch moves home only once after becoming ready`() {
        val whileLoading = identityGateMove(
            view = IdentityGateView.LOADING,
            pickerRequired = false,
            onPicker = true,
            gateSettled = false,
            pickerOnLaunch = false
        )
        assertEquals(IdentityGateMove.NONE, whileLoading)

        val readyMove = identityGateMove(
            view = IdentityGateView.READY,
            pickerRequired = false,
            onPicker = true,
            gateSettled = false,
            pickerOnLaunch = false
        )
        assertEquals(IdentityGateMove.TO_HOME, readyMove)

        val afterPick = identityGateMove(
            view = IdentityGateView.READY,
            pickerRequired = false,
            onPicker = false,
            gateSettled = true,
            pickerOnLaunch = false
        )
        assertEquals("the settled gate never bounces a pick", IdentityGateMove.NONE, afterPick)
    }

    @Test
    fun `delayed pin during loading never moves from picker to home`() {
        val moveWhenReady = identityGateMove(
            view = IdentityGateView.READY,
            pickerRequired = true,
            onPicker = true,
            gateSettled = false,
            pickerOnLaunch = false
        )
        assertEquals(IdentityGateMove.NONE, moveWhenReady)
    }

    @Test
    fun `failed store forces the picker from any screen`() {
        assertEquals(
            IdentityGateMove.TO_PICKER,
            identityGateMove(
                view = IdentityGateView.FAILED,
                pickerRequired = false,
                onPicker = false,
                gateSettled = true,
                pickerOnLaunch = false
            )
        )
    }

    @Test
    fun `picker stays when the launch itself required it`() {
        assertEquals(
            IdentityGateMove.NONE,
            identityGateMove(
                view = IdentityGateView.READY,
                pickerRequired = false,
                onPicker = true,
                gateSettled = false,
                pickerOnLaunch = true
            )
        )
    }
}
