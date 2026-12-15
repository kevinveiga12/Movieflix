package run.velixir.socialbotpro

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import run.velixir.socialbotpro.auth.BotUser
import run.velixir.socialbotpro.auth.SocialBotAuth
import run.velixir.socialbotpro.data.Account
import run.velixir.socialbotpro.data.AppDatabase
import run.velixir.socialbotpro.data.Automation
import run.velixir.socialbotpro.data.Contact
import run.velixir.socialbotpro.data.FollowersImporter
import run.velixir.socialbotpro.data.HistoryEntry
import run.velixir.socialbotpro.data.MessageTemplate
import run.velixir.socialbotpro.data.Schedule
import run.velixir.socialbotpro.service.BotRuntime
import run.velixir.socialbotpro.service.BotService

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val db = AppDatabase.get(app)

    // ── Sessão do login próprio ──────────────────────────────────────────────
    private val _user = MutableStateFlow<BotUser?>(SocialBotAuth.savedUser(app))
    val user: StateFlow<BotUser?> = _user.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    val rememberedUser: String? = SocialBotAuth.rememberedUsername(app)

    // ── Dados reais do Room ──────────────────────────────────────────────────
    val contacts: StateFlow<List<Contact>> = db.contacts().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val contactCount: StateFlow<Int> = db.contacts().count()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val templates: StateFlow<List<MessageTemplate>> = db.templates().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val automations: StateFlow<List<Automation>> = db.automations().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeAutomations: StateFlow<Int> = db.automations().activeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val schedules: StateFlow<List<Schedule>> = db.schedules().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingSchedules: StateFlow<Int> = db.schedules().pendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val history: StateFlow<List<HistoryEntry>> = db.history().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val successCount: StateFlow<Int> = db.history().successCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val errorCount: StateFlow<Int> = db.history().errorCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val notifications: StateFlow<List<run.velixir.socialbotpro.data.AppNotification>> = db.notifications().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val accounts: StateFlow<List<Account>> = db.accounts().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeAccount: StateFlow<Account?> = db.accounts().activeAccount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val running: StateFlow<Boolean> = BotRuntime.running
    val paused: StateFlow<Boolean> = BotRuntime.paused
    val status: StateFlow<String> = BotRuntime.status

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Tela dona da mensagem atual. Evita que "Modelo salvo." apareça em Seguidores/Dashboard. */
    private val _messageTag = MutableStateFlow<String?>(null)
    val messageTag: StateFlow<String?> = _messageTag.asStateFlow()

    private fun setMessage(tag: String, text: String) {
        _messageTag.value = tag
        _message.value = text
    }

    fun clearMessage() {
        _message.value = null
        _messageTag.value = null
    }

    // ── Login / logout ───────────────────────────────────────────────────────
    fun login(username: String, password: String, remember: Boolean) {
        if (username.isBlank() || password.isBlank()) {
            _authError.value = "Informe usuário e senha."
            return
        }
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            try {
                val u = SocialBotAuth.login(getApplication(), username, password, remember)
                _user.value = u
            } catch (e: Exception) {
                _authError.value = e.message ?: "Não foi possível entrar."
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            SocialBotAuth.logout(getApplication())
            _user.value = null
        }
    }

    // ── Importação de seguidores ─────────────────────────────────────────────
    fun importFollowers(uri: Uri, name: String) {
        viewModelScope.launch {
            try {
                val r = FollowersImporter.import(getApplication(), uri, name)
                setMessage(
                    "followers",
                    "Importação concluída: ${r.inserted} novos, ${r.duplicates} duplicados, ${r.invalid} inválidos.",
                )
            } catch (e: Exception) {
                setMessage("followers", "Falha na importação: ${e.message}")
            }
        }
    }

    fun updateContact(contact: Contact) {
        viewModelScope.launch { db.contacts().update(contact) }
    }

    fun clearContacts() {
        viewModelScope.launch { db.contacts().clear() }
    }

    // ── Modelos de mensagem ──────────────────────────────────────────────────
    fun saveTemplate(name: String, body: String) {
        viewModelScope.launch {
            db.templates().upsert(MessageTemplate(name = name, body = body))
            setMessage("messages", "Modelo salvo.")
        }
    }

    fun deleteTemplate(id: Long) {
        viewModelScope.launch { db.templates().delete(id) }
    }

    // ── Automações ───────────────────────────────────────────────────────────
    fun saveAutomation(a: Automation) {
        viewModelScope.launch {
            db.automations().upsert(a)
            setMessage("automations", "Automação salva.")
        }
    }

    fun toggleAutomation(a: Automation) {
        viewModelScope.launch { db.automations().upsert(a.copy(enabled = !a.enabled)) }
    }

    fun deleteAutomation(id: Long) {
        viewModelScope.launch { db.automations().delete(id) }
    }

    // ── Agendamentos ─────────────────────────────────────────────────────────
    fun addSchedule(automationId: Long, runAt: Long) {
        viewModelScope.launch {
            db.schedules().insert(Schedule(automationId = automationId, runAt = runAt))
            setMessage("schedules", "Agendamento criado.")
        }
    }

    fun deleteSchedule(id: Long) {
        viewModelScope.launch { db.schedules().delete(id) }
    }

    // ── Execução ─────────────────────────────────────────────────────────────
    fun startBot() {
        BotRuntime.start()
        BotService.start(getApplication())
    }

    fun pauseBot() { BotRuntime.pause() }
    fun resumeBot() { BotRuntime.resume() }

    fun stopBot() {
        BotRuntime.stop()
        BotService.stop(getApplication())
    }

    fun clearHistory() {
        viewModelScope.launch { db.history().clear() }
    }
}
