package com.rana.xiaomipdswitch

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


class MainActivity : ComponentActivity() {
    private val model by viewModels<PowerViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context)
                else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = scheme) { Dashboard(model) }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun Dashboard(model: PowerViewModel) {
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, model) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.refresh()
                delay(if (model.snapshot == null) 2000L else 1000L)
            }
        }
    }
    val snapshot = model.snapshot
    val initial = model.history.isEmpty()
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(snapshot?.path, snapshot?.enabled) {
        if (confirm != snapshot?.path || snapshot?.enabled != false) confirm = null
    }
    if (confirm != null && confirm == snapshot?.path && snapshot?.enabled == false) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("启用公版 PPS？") },
            text = { Text("将向以下节点写入 1 并读回验证。启用后可能影响小米澎湃秒充并增加发热。\n\n$confirm") },
            confirmButton = { TextButton(onClick = { confirm = null; model.toggle(true) }) { Text("启用") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } }
        )
    }
    val pages = listOf("概览" to R.drawable.battery_android_bolt, "充电详情" to R.drawable.stats, "操作日志" to R.drawable.history)
    var page by rememberSaveable { mutableIntStateOf(0) }
    val states = rememberSaveableStateHolder()
    BackHandler(page != 0) { page = 0 }
    val refresh: () -> Unit = { scope.launch { model.refresh(true) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (page == 0) "PDSwitch" else pages[page].first) },
                actions = {
                    Text(
                        when {
                            initial -> "检测中"
                            snapshot == null -> "未授权"
                            else -> "Root 已授权"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (initial || snapshot != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                    )
                    IconButton(onClick = refresh, enabled = !model.writing) {
                        Icon(painterResource(R.drawable.refresh), "重新检测 Root 并刷新")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                pages.forEachIndexed { index, (title, icon) ->
                    NavigationBarItem(
                        selected = index == page,
                        onClick = { page = index },
                        icon = { Icon(painterResource(icon), null) },
                        label = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            states.SaveableStateProvider(page) {
                Column(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (snapshot == null && page != 2) {
                        if (initial) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else {
                            val battery = systemBattery()
                            if (page == 0) BatteryCard(battery.capacity, battery.temperature) { page = 1 }
                            else BatteryDetails(battery)
                            Authorization(refresh)
                        }
                    }
                    when (page) {
                        0 -> if (snapshot != null) Overview(snapshot, model.writing, model.message, { page = 1 }) {
                            if (it) confirm = snapshot?.path else model.toggle(false)
                        }
                        1 -> if (snapshot != null) Details(snapshot)
                        2 -> History(model.history)
                    }
                }
            }
        }
    }
}
