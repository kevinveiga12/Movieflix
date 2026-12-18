package run.velixir.smartbotai

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import run.velixir.smartbotai.data.ContentDraft
import run.velixir.smartbotai.data.HistoryEntry
import run.velixir.smartbotai.data.MessageTemplate
import run.velixir.smartbotai.data.Store
import run.velixir.smartbotai.data.TaskConfig
import run.velixir.smartbotai.engine.ExecutionEngine
import run.velixir.smartbotai.engine.KnowledgeBase
import run.velixir.smartbotai.engine.RunStatus
import run.velixir.smartbotai.engine.TaskKind
import run.velixir.smartbotai.service.VisionBridge
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    val engine = ExecutionEngine(app, store, viewModelScope)

    private val _tasks = MutableStateFlow(store.tasks())
    val tasks: StateFlow<List<TaskConfig>> = _tasks.asStateFlow()

    private val _history = MutableStateFlow(store.history())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _kb = MutableStateFlow(store.knowledge())
    val kb: StateFlow<KnowledgeBase> = _kb.asStateFlow()

    private val _templates = MutableStateFlow(store.templates())
    val templates: StateFlow<List<MessageTemplate>> = _templates.asStateFlow()

    private val _drafts = MutableStateFlow(store.drafts())
    val drafts: StateFlow<List<ContentDraft>> = _drafts.asStateFlow()

    val status: StateFlow<RunStatus> = engine.status
    val screen = VisionBridge.screen
    val elements = VisionBridge.elements
    val connected = VisionBridge.connected
    val lastAction = VisionBridge.lastAction
    val eventCount = VisionBridge.eventCount

    fun addTask(kind: TaskKind, name: String, target: String, message: String, quantity: Int, interval: Int) {
        val t = TaskConfig(UUID.randomUUID().toString(), kind, name.ifBlank { kind.label }, target, message, quantity, interval)
        val list = _tasks.value + t
        _tasks.value = list
        store.saveTasks(list)
    }

    fun deleteTask(id: String) {
        val list = _tasks.value.filterNot { it.id == id }
        _tasks.value = list
        store.saveTasks(list)
    }

    fun startTask(t: TaskConfig) { engine.start(t) }
    fun pause() { engine.pause() }
    fun resume() { engine.resume() }
    fun stop() { engine.stop() }

    fun refreshHistory() { _history.value = store.history() }
    fun clearHistory() { store.clearHistory(); _history.value = emptyList() }

    fun saveKnowledge(k: KnowledgeBase) { store.saveKnowledge(k); _kb.value = k }

    fun addTemplate(name: String, body: String) {
        val list = _templates.value + MessageTemplate(UUID.randomUUID().toString(), name, body)
        _templates.value = list
        store.saveTemplates(list)
    }

    fun deleteTemplate(id: String) {
        val list = _templates.value.filterNot { it.id == id }
        _templates.value = list
        store.saveTemplates(list)
    }

    fun addDraft(title: String, caption: String, hashtags: String, videoUri: String) {
        val list = listOf(ContentDraft(UUID.randomUUID().toString(), title, caption, hashtags, videoUri)) + _drafts.value
        _drafts.value = list
        store.saveDrafts(list)
    }

    fun deleteDraft(id: String) {
        val list = _drafts.value.filterNot { it.id == id }
        _drafts.value = list
        store.saveDrafts(list)
    }

    fun accessibilityEnabled(): Boolean = VisionBridge.isEnabledInSettings(getApplication())
    fun instagramInstalled(): Boolean = VisionBridge.isInstagramInstalled(getApplication())
    fun openAccessibility() { VisionBridge.openAccessibilitySettings(getApplication()) }
    fun openInstagram() { VisionBridge.openInstagram(getApplication()) }
}
