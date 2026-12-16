package io.github.blelockrelay.relay.core

import co.candyhouse.sesame.ble.CHDeviceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventLogTest {

    @Test
    fun `keeps only the newest entries`() {
        val log = BoundedEventLog(3)
        for (i in 1..5) log.add(EventEntry.create(i.toLong(), EventKind.LOCK_STATE, "e$i"))
        assertEquals(listOf("e3", "e4", "e5"), log.snapshot().map { it.detail })
        assertEquals(3, log.size)
    }

    @Test
    fun `encode and decode round trip`() {
        val e = EventEntry.create(1234L, EventKind.COMMAND_RESULT, "LOCK confirmed LOCKED")
        assertEquals(e, EventEntry.decode(e.encode()))
    }

    @Test
    fun `details stay on one line and short`() {
        val e = EventEntry.create(1L, EventKind.SERVICE_ERROR, "a\nb\tc" + "x".repeat(500))
        assertEquals("a b c", e.detail.take(5))
        assertEquals(EventEntry.MAX_DETAIL_LENGTH, e.detail.length)
        assertEquals(e, EventEntry.decode(e.encode()))
    }

    @Test
    fun `bad lines are skipped`() {
        assertNull(EventEntry.decode("garbage"))
        assertNull(EventEntry.decode("1\tNO_SUCH_KIND\tx"))
        assertNull(EventEntry.decode("time\tLOCK_STATE\tx"))
    }

    @Test
    fun `error text keeps only short plain messages`() {
        assertEquals("without receivedBle", safeErrorText(RuntimeException("without receivedBle")))
        assertEquals("error", safeErrorText(RuntimeException("id 0123456789abcdef")))
        assertEquals("error", safeErrorText(RuntimeException("deadbeef01")))
        assertEquals("error", safeErrorText(RuntimeException("x".repeat(41))))
        assertEquals("error", safeErrorText(RuntimeException("line\nbreak")))
        assertEquals("error", safeErrorText(null))
    }
}

class BatteryEstimateTest {

    @Test
    fun `voltage is little-endian times two millivolts`() {
        // 2925 = 0x0B6D -> 5.85 V
        assertEquals(5.85, BatteryEstimate.voltage(byteArrayOf(0x6D, 0x0B, 0, 0, 0, 0, 0))!!, 1e-9)
        assertNull(BatteryEstimate.voltage(byteArrayOf(1)))
    }

    @Test
    fun `percent follows the table`() {
        assertEquals(100, BatteryEstimate.percent(6.0))
        assertEquals(100, BatteryEstimate.percent(5.85))
        assertEquals(50, BatteryEstimate.percent(5.60))
        assertEquals(0, BatteryEstimate.percent(4.6))
        assertEquals(0, BatteryEstimate.percent(3.0))
        assertEquals(97, BatteryEstimate.percent(5.835))
    }
}

class SdkMappingTest {

    @Test
    fun `only the three logged-in lock states are ready`() {
        val ready = CHDeviceStatus.entries.filter { SdkMapping.status(it.name).connection == ConnectionState.READY }
        assertEquals(listOf(CHDeviceStatus.Locked, CHDeviceStatus.Unlocked, CHDeviceStatus.Moved), ready)
    }

    @Test
    fun `lock states`() {
        assertEquals(LockState.LOCKED, SdkMapping.status("Locked").lockState)
        assertEquals(LockState.UNLOCKED, SdkMapping.status("Unlocked").lockState)
        assertEquals(LockState.MOVED, SdkMapping.status("Moved").lockState)
        assertEquals(LockState.UNKNOWN, SdkMapping.status("NoBleSignal").lockState)
    }

    @Test
    fun `registration and server states are unexpected`() {
        for (name in listOf("ReadyToRegister", "Registering", "WaitingForAuth", "Reset", "DfuMode", "NoSettings", "Busy")) {
            assertEquals(name, ConnectionState.UNEXPECTED, SdkMapping.status(name).connection)
        }
    }

    @Test
    fun `connection progress`() {
        assertEquals(ConnectionState.NO_SIGNAL, SdkMapping.status("NoBleSignal").connection)
        assertEquals(ConnectionState.FOUND, SdkMapping.status("ReceivedAdV").connection)
        assertEquals(ConnectionState.CONNECTING, SdkMapping.status("DiscoverServices").connection)
        assertEquals(ConnectionState.LOGGING_IN, SdkMapping.status("BleLogining").connection)
    }

    @Test
    fun `errors raised before sending`() {
        assertEquals(NotSentReason.NOT_CONNECTED, SdkMapping.notSentReason("Sesame BLE unlogin"))
        assertEquals(NotSentReason.BLUETOOTH_OFF, SdkMapping.notSentReason("PoweredOff"))
        assertEquals(NotSentReason.NO_PERMISSION, SdkMapping.notSentReason("Unauthorized"))
        assertNull(SdkMapping.notSentReason("4"))
        assertEquals(4, SdkMapping.resultCode("4"))
        assertNull(SdkMapping.resultCode("PoweredOff"))
    }
}
