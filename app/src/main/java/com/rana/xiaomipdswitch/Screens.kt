package com.rana.xiaomipdswitch

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun Authorization(refresh: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("解锁充电监控与 PPS", style = MaterialTheme.typography.titleMedium)
            Text("查看 USB 输入功率和切换公版 PPS 需要 Root 权限。请在 KernelSU 的「超级用户」中为 PDSwitch 授权。",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = refresh) { Text("重新检测") }
        }
    }
}

@Composable
internal fun Overview(
    data: Charging, writing: Boolean, message: String?,
    details: () -> Unit, change: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.battery_android_bolt), null)
                Text(if (data.estimated) "估算输入功率" else "实时输入功率",
                    Modifier.weight(1f), style = type.titleMedium)
                Text(when (data.online) {
                    "1" -> data.adapter ?: "USB 已连接"
                    "0" -> "USB 未连接"
                    else -> "等待数据"
                }, style = type.labelLarge)
            }
            Row(Modifier.padding(vertical = 16.dp)) {
                Text(data.power, Modifier.alignByBaseline(), style = type.displayLarge,
                    fontWeight = FontWeight.Medium)
                Text(" W", Modifier.alignByBaseline(), style = type.headlineMedium)
            }
            HorizontalDivider(color = colors.onPrimaryContainer.copy(alpha = 0.2f))
            Row(Modifier.padding(top = 16.dp)) {
                Metric("输入电压", data.voltage)
                Metric(when {
                    data.usingPump -> "电荷泵输入电流"
                    data.estimated -> "估算输入电流"
                    else -> "输入电流"
                }, data.current)
            }
            if (data.estimated) {
                Text("按电池充入功率估算，未计入手机耗电和转换损耗。", Modifier.padding(top = 12.dp),
                    style = type.bodySmall)
            }
        }
    }
    val checked = data.enabled == true
    val available = data.path != null && !writing
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = if (checked) colors.secondaryContainer else colors.surfaceContainerHigh)
    ) {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, enabled = available, role = Role.Switch,
                onValueChange = change).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("公版 PPS", style = type.titleLarge)
                Text(when {
                    writing -> "正在写入并验证…"
                    checked -> "已启用"
                    available -> "默认模式"
                    else -> "未检测到可用节点"
                }, style = type.bodyMedium)
            }
            Switch(checked, onCheckedChange = null, enabled = available)
        }
        if (message != null) Text(message, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            style = type.bodyMedium, color = if (message.contains("失败")) colors.error else colors.primary)
    }
    BatteryCard(data.capacity, data.temperature, details)
}

@Composable
internal fun BatteryDetails(battery: BatteryStatus) {
    Section("系统电池数据", listOf(
        "电量" to (battery.capacity ?: "—"),
        "温度" to (battery.temperature ?: "—"),
        "电池电压" to (battery.voltage ?: "—")
    ))
}

@Composable
internal fun BatteryCard(capacity: String?, temperature: String?, details: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Card(shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("电池概况", Modifier.weight(1f), style = type.titleMedium)
                TextButton(onClick = details) { Text("查看详情") }
            }
            Row(Modifier.padding(vertical = 8.dp)) {
                Metric("剩余电量", capacity)
                Metric("电池温度", temperature)
            }
            capacity?.removeSuffix("%")?.toIntOrNull()?.let { percent ->
                LinearProgressIndicator(progress = { percent.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun RowScope.Metric(label: String, value: String?) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value ?: "—", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun Details(data: Charging) {
    Section(if (data.usingPump) "USB 输入（电荷泵）" else "USB 输入",
        listOf("输入电压" to data.voltage) + data.input.take(2))
    Section("协议与适配器", data.input.drop(2) + ("PPS 节点" to (data.path ?: "未检测到")))
    Section("电池", listOf("电量" to data.capacity, "温度" to data.temperature) + data.battery)
}

@Composable
private fun Section(title: String, rows: List<Pair<String, String>>) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium,
        color = colors.primary)
    Card(shape = MaterialTheme.shapes.large) {
        rows.forEachIndexed { index, (label, value) ->
            if (index != 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            ListItem(
                headlineContent = { Text(label) },
                trailingContent = {
                    Text(value, Modifier.widthIn(max = 190.dp), textAlign = TextAlign.End,
                        style = MaterialTheme.typography.bodyMedium)
                },
                colors = ListItemDefaults.colors(containerColor = colors.surfaceContainer)
            )
        }
    }
}

@Composable
internal fun History(history: List<String>) {
    if (history.isEmpty()) Text("暂无操作记录")
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { entry ->
                Card(shape = MaterialTheme.shapes.medium) {
                    ListItem(
                        overlineContent = { Text(entry.take(8), color = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(entry.drop(8).trim()) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    )
                }
            }
        }
    }
}
