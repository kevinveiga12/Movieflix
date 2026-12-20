package run.velixir.reelsai.service

import kotlinx.coroutines.flow.MutableStateFlow
import run.velixir.reelsai.data.ReelItem
import run.velixir.reelsai.data.ReelSettings

/** Estado compartilhado entre UI, menu flutuante e servico de automacao. */
object AutomationState {
    val queue = MutableStateFlow<List<ReelItem>>(emptyList())
    val settings = MutableStateFlow(ReelSettings())
    val running = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val statusText = MutableStateFlow("Parado")
    val currentIndex = MutableStateFlow(-1)
    val log = MutableStateFlow<List<String>>(emptyList())

    fun addLog(msg: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        log.value = (listOf("$stamp  $msg") + log.value).take(80)
    }
}
