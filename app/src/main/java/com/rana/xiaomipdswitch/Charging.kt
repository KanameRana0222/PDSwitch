package com.rana.xiaomipdswitch

import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BAT = "/sys/class/power_supply/battery/"
private const val USB = "/sys/class/power_supply/usb/"
private const val UCSI = "/sys/class/power_supply/ucsi-source-psy-soc:qcom,pmic_glink:qcom,ucsi1/"
private const val QCOM = "/sys/class/qcom-battery/"
private const val PD = "/sys/class/usb_power_delivery/"
internal val switches = listOf(
    QCOM + "pd_verifed",
    "/sys/class/Charging_Adapter/pd_adapter/usbpd_verifed",
    "/sys/class/subpmic-battery/pd_verifed"
)

private fun paths(base: String, names: String) = names.split(" ").map { base + it }

private val nodes = switches +
    paths(BAT, "status capacity voltage_now current_now temp cycle_count") +
    paths(USB, "online voltage_now current_now voltage_max current_max type") +
    paths(UCSI, "usb_type voltage_min voltage_max current_max") +
    paths(QCOM, "real_type usb_real_type power_max quick_charge_type authentic soc_decimal tx_adapter soh") +
    paths(PD, "pd0/revision pd1/revision")

private val readCommand = nodes.joinToString("", "id -u; ", "printf '\\n@@END\\n'") {
    "printf '\\n@@$it\\n'; cat '$it' 2>/dev/null; "
}

internal fun parseSnapshot(output: String): Charging {
    val parts = output.trim().split("\n@@")
    check(parts.first().trim() == "0" && parts.last() == "END") {
        output.lineSequence().firstOrNull()?.take(120).orEmpty().ifBlank { "未获得 Root" }
    }
    val data = buildMap {
        for (part in parts) {
            val path = part.substringBefore('\n')
            val value = part.substringAfter('\n', "").trim()
            if (path in nodes && value.isNotEmpty()) put(path, value)
        }
    }
    return Charging(data)
}

private fun Double?.fmt(pattern: String) = this?.let { String.format(Locale.US, pattern, it) } ?: "—"
private operator fun Double?.times(other: Double?) =
    if (this != null && other != null) this * other else null

internal class Charging(private val data: Map<String, String>) {
    private fun micro(path: String) = data[path]?.toLongOrNull()?.div(1e6)
    private fun field(path: String, suffix: String = "") = data[path]?.plus(suffix) ?: "—"

    val path = switches.firstOrNull { data[it] in listOf("0", "1") }
    val enabled = path?.let { data[it] == "1" }
    val online = data[USB + "online"]
    private val volts = micro(USB + "voltage_now").takeIf { online == "1" }
    private val amps = micro(USB + "current_now").takeIf { online == "1" }
    private val watts = volts * amps
    val power = watts.fmt("%.1f")
    val voltage = volts.fmt("%.2f V")
    val current = amps.fmt("%.2f A")
    val capacity = field(BAT + "capacity", "%")
    val temperature = data[BAT + "temp"]?.toIntOrNull()?.div(10.0).fmt("%.1f °C")
    private val vmax = micro(USB + "voltage_max")
    private val imax = micro(USB + "current_max")
    private val revision = data[PD + "pd0/revision"] ?: data[PD + "pd1/revision"]
    private val vbat = micro(BAT + "voltage_now")
    private val ibat = micro(BAT + "current_now")

    val input = listOf(
        "输入功率" to watts.fmt("%.2f W"),
        "输入电流" to amps?.times(1000).fmt("%.0f mA"),
        "协议档位" to (data[UCSI + "usb_type"] ?: field(USB + "type")),
        "PD 版本" to (revision ?: "—"),
        "合同上限" to "${vmax.fmt("%.2f V")} / ${imax.fmt("%.2f A")} · ${(vmax * imax).fmt("%.1f W")}",
        "UCSI 范围" to (micro(UCSI + "voltage_min").fmt("%.1f") + "–" +
            micro(UCSI + "voltage_max").fmt("%.1f V") + " / " + micro(UCSI + "current_max").fmt("%.2f A")),
        "QCOM 类型" to (field(QCOM + "real_type") + " / " + field(QCOM + "usb_real_type")),
        "最大功率" to field(QCOM + "power_max", " W"),
        "快充类型" to field(QCOM + "quick_charge_type"),
        "适配器 · TX" to field(QCOM + "tx_adapter")
    )
    val battery = listOf(
        "电池状态" to field(BAT + "status"),
        "电压" to vbat.fmt("%.2f V"),
        "电流" to when {
            ibat == null -> "—"
            ibat < 0 -> abs(ibat).fmt("%.2f A · 充入")
            ibat > 0 -> ibat.fmt("%.2f A · 放出")
            else -> "0.00 A"
        },
        "电池侧功率" to (vbat * ibat?.let { abs(it) }).fmt("%.2f W"),
        "健康度 · SOH" to field(QCOM + "soh", "%"),
        "循环次数" to field(BAT + "cycle_count"),
        "authentic" to field(QCOM + "authentic"),
        "soc_decimal" to field(QCOM + "soc_decimal")
    )
}

internal object Charger {
    suspend fun read() = parseSnapshot(runSu(readCommand, 8))

    suspend fun set(path: String, enabled: Boolean) {
        require(path in switches)
        val value = if (enabled) "1" else "0"
        val result = runSu("echo $value > '$path' && cat '$path'", 15)
        check(result == value) { "预期 $value，读回 ${result.ifEmpty { "空值" }}" }
    }

    private suspend fun runSu(command: String, seconds: Long) = withContext(Dispatchers.IO) {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        try {
            check(process.waitFor(seconds, TimeUnit.SECONDS)) { "su 执行超时" }
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            check(process.exitValue() == 0) { output.take(160).ifBlank { "su 返回 ${process.exitValue()}" } }
            output
        } finally {
            process.destroyForcibly()
        }
    }
}
