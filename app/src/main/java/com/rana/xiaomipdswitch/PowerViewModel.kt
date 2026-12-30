package com.rana.xiaomipdswitch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PowerViewModel : ViewModel() {
    private val lock = Mutex()
    var snapshot by mutableStateOf<Charging?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var writing by mutableStateOf(false)
        private set
    var history by mutableStateOf(emptyList<String>())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private fun log(text: String) {
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        history = (listOf("$time  $text") + history).take(40)
    }

    suspend fun refresh(manual: Boolean = false) {
        if (!lock.tryLock()) return
        try {
            read(manual)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun read(manual: Boolean) {
        checking = true
        try {
            val next = Charger.read()
            if (manual || snapshot == null) log("Root 已授权")
            snapshot = next
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (manual || snapshot != null || history.isEmpty()) log("读取失败 · ${error.message}")
            snapshot = null
        } finally {
            checking = false
        }
    }

    fun toggle(enable: Boolean) {
        val path = snapshot?.path ?: return
        if (writing || snapshot?.enabled == enable) return
        writing = true
        viewModelScope.launch {
            try {
                lock.withLock {
                    if (snapshot?.path != path || snapshot?.enabled == enable) return@withLock
                    val value = if (enable) 1 else 0
                    log("写入 $path = $value")
                    message = try {
                        Charger.set(path, enable)
                        "写入成功，读回 $value"
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        "写入或验证失败 · ${error.message}"
                    }
                    log(message.orEmpty())
                    read(false)
                }
            } finally {
                writing = false
            }
        }
    }
}
