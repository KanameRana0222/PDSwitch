package com.rana.xiaomipdswitch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

internal data class BatteryStatus(val capacity: String?, val temperature: String?, val voltage: String?)

@Composable
internal fun systemBattery(): BatteryStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(BatteryStatus(null, null, null)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
                status = BatteryStatus(
                    if (scale > 0 && level in 0..scale) "${100 * level / scale}%" else null,
                    intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                        .takeUnless { it == Int.MIN_VALUE }?.let { "%.1f °C".format(Locale.US, it / 10.0) },
                    intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
                        .takeIf { it > 0 }?.let { "%.2f V".format(Locale.US, it / 1000.0) }
                )
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return status
}
