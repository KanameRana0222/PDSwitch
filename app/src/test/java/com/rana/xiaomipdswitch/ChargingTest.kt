package com.rana.xiaomipdswitch

import org.junit.Assert.*
import org.junit.Test

class ChargingTest {
    private val usb = "/sys/class/power_supply/usb/"
    private val battery = "/sys/class/power_supply/battery/"

    private fun sample(vararg fields: Pair<String, String>) = parseSnapshot(
        fields.joinToString("", "0\n", "\n@@END\n") { (path, value) -> "\n@@$path\n$value\n" }
    )

    @Test fun skipsMissingAndInvalidSwitches() {
        val data = sample(switches[0] to "", switches[1] to "1", switches[2] to "0")
        assertEquals(switches[1], data.path)
        assertEquals(true, data.enabled)
        assertEquals(false, sample(switches[0] to "invalid", switches[2] to "0").enabled)
        assertNull(sample(switches[0] to "2").path)
    }

    @Test fun rejectsUnprivilegedOrPartialReads() {
        assertThrows(IllegalStateException::class.java) { parseSnapshot("10000\n\n@@END") }
        assertThrows(IllegalStateException::class.java) { parseSnapshot("0\n\n@@${switches[0]}\n1") }
    }

    @Test fun convertsUnitsAndDirection() {
        val data = sample(usb + "online" to "1", usb + "voltage_now" to "9000000",
            usb + "current_now" to "2500000", battery + "temp" to "326",
            battery + "current_now" to "-3000000", battery + "voltage_now" to "4100000")
        assertEquals("22.5", data.power)
        assertEquals("32.6 °C", data.temperature)
        assertEquals("12.30 W", data.battery.toMap()["电池侧功率"])
        assertEquals("3.00 A · 充入", data.battery.toMap()["电流"])
    }

    @Test fun hidesOfflineAndMalformedValues() {
        assertEquals("—", sample(usb + "online" to "0", usb + "voltage_now" to "9000000").voltage)
        assertEquals("—", sample(usb + "online" to "1", usb + "current_now" to "bad").current)
    }

    @Test fun fallsBackToSecondaryRevisionAndUsbType() {
        val input = sample("/sys/class/usb_power_delivery/pd0/revision" to "",
            "/sys/class/usb_power_delivery/pd1/revision" to "3.0", usb + "type" to "USB_PD").input.toMap()
        assertEquals("3.0", input["PD 版本"])
        assertEquals("USB_PD", input["协议档位"])
    }
}
