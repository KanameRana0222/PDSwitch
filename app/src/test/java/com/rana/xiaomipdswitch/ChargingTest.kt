package com.rana.xiaomipdswitch

import org.junit.Assert.*
import org.junit.Test

class ChargingTest {
    private val usb = "/sys/class/power_supply/usb/"
    private val battery = "/sys/class/power_supply/battery/"
    private val auth = "/sys/class/xm_power/typec/strategy_pd_auth/"

    private fun adapterSample(svid: String, online: String = "1", pd: String = "true",
                              type: String = "PD_PPS") =
        sample(usb + "online" to online, auth + "adapter_svid" to svid,
            auth + "adapter_id" to "00007561", auth + "is_pd_adapter" to pd,
            "/sys/class/qcom-battery/real_type" to type)

    @Test fun identifiesXiaomiAndPreservesHexIds() {
        val data = adapterSample("2717")
        assertEquals("小米适配器", data.adapter)
        assertEquals("0x2717", data.input.toMap()["厂商 SVID"])
        assertEquals("0x00007561", data.input.toMap()["适配器 ID"])
    }

    @Test fun distinguishesThirdPartyPpsFromOtherAdapters() {
        assertEquals("第三方 PPS", adapterSample("0x18d1").adapter)
        assertEquals("第三方适配器", adapterSample("18d1", type = "USB_PD").adapter)
    }

    @Test fun ignoresUnavailableAndStaleVendorIds() {
        for (value in listOf("", "0", "ffff", "ff00", "ff01", "invalid", "12345")) {
            assertNull(adapterSample(value).adapter)
        }
        assertNull(adapterSample("2717", pd = "false").adapter)
        val offline = adapterSample("2717", online = "0")
        assertNull(offline.adapter)
        assertEquals("—", offline.input.toMap()["适配器 ID"])
    }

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

    private fun charging(current: String = "0", power: String = "", online: String = "1",
                         voltage: String = "9000000", status: String = "Charging", ibat: String = "-3000000") =
        sample(usb + "online" to online, usb + "voltage_now" to voltage,
            usb + "current_now" to current, usb + "power_now" to power,
            battery + "status" to status, battery + "current_now" to ibat,
            battery + "voltage_now" to "4200000")

    @Test fun estimatesFromChargingBatteryWhenUsbTelemetryFails() {
        for (current in listOf("0", "3000", "", "bad")) {
            val data = charging(current)
            assertTrue(data.estimated)
            assertEquals("12.6", data.power)
            assertEquals("1.40 A", data.current)
            assertEquals("12.60 W（估算）", data.input.toMap()["输入功率"])
            assertEquals("1400 mA（估算）", data.input.toMap()["输入电流"])
        }
    }

    @Test fun xiaomi15ZeroUsbCurrentDuringHighVoltageCharging() {
        val ucsi = "/sys/class/power_supply/ucsi-source-psy-soc:qcom,pmic_glink:qcom,ucsi1/"
        val data = sample(usb + "online" to "1", usb + "voltage_now" to "17487000",
            usb + "current_now" to "0", usb + "current_max" to "5000000",
            battery + "status" to "Charging", battery + "voltage_now" to "4281000",
            battery + "current_now" to "-2676000", ucsi + "current_now" to "4420000",
            ucsi + "voltage_now" to "600000")
        assertTrue(data.estimated)
        assertEquals("17.49 V", data.voltage)
        assertEquals("11.5", data.power)
        assertEquals("0.66 A", data.current)
        assertEquals("11.46 W（估算）", data.input.toMap()["输入功率"])
    }

    @Test fun readsXiaomiPumpInMilliampsDuringPps() {
        fun snapshot(current: String, online: String = "1") = sample(
            usb + "online" to online, usb + "voltage_now" to "17987000",
            usb + "current_now" to current, battery + "status" to "Charging",
            battery + "current_now" to "-4164000", battery + "voltage_now" to "4386000",
            "/sys/class/xm_power/charger/chargerpump/ibus_total" to "1113")
        for (current in listOf("0", "3000")) {
            val data = snapshot(current)
            assertTrue(data.usingPump)
            assertFalse(data.estimated)
            assertEquals("1.11 A", data.current)
            assertEquals("20.0", data.power)
            assertEquals("1113 mA", data.input.toMap()["输入电流"])
        }
        assertEquals("—", snapshot("0", "0").power)
        assertEquals("2.00 A", snapshot("2000000").current)
    }

    @Test fun prefersUsbCurrentThenUsbPower() {
        val fallback = charging(power = "18000000")
        assertFalse(fallback.estimated)
        assertEquals("18.0", fallback.power)
        assertEquals("2.00 A", fallback.current)
        val direct = charging(current = "2500000", power = "18000000")
        assertFalse(direct.estimated)
        assertEquals("22.5", direct.power)
    }

    @Test fun avoidsFalseChargingEstimates() {
        assertEquals("—", charging(online = "0", power = "18000000").power)
        assertEquals("0.0", charging(ibat = "3000000").power)
        assertEquals("0.0", charging(status = "Full").power)
        assertEquals("0.0", charging(status = "Not charging").power)
        assertFalse(charging(voltage = "0").estimated)
        assertEquals("—", charging(voltage = "").power)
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
