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
import run.velixir.socialbotpro.data.IgAccount
import run.velixir.socialbotpro.data.IgPost
import run.velixir.socialbotpro.data.RemoteAutomation
import run.velixir.socialbotpro.data.RemoteHistory
import run.velixir.socialbotpro.data.RemoteQueue
import run.velixir.socialbotpro.data.RemoteSchedule
import run.velixir.socialbotpro.data.SocialBotApi
import org.json.JSONArray
import org.json.JSONObject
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

    // ── Dados remotos (backend) ──────────────────────────────────────────────
    val igAccount: StateFlow<IgAccount?> = db.igAccount().active()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val igPosts: StateFlow<List<IgPost>> = db.igPosts().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val remoteAutomations: StateFlow<List<RemoteAutomation>> = db.remoteAutomations().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val remoteQueues: StateFlow<List<RemoteQueue>> = db.remoteQueues().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val remoteSchedules: StateFlow<List<RemoteSchedule>> = db.remoteSchedules().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val remoteHistory: StateFlow<List<RemoteHistory>> = db.remoteHistory().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _igBusy = MutableStateFlow(false)
    val igBusy: StateFlow<Boolean> = _igBusy.asStateFlow()

    /** Erro do fluxo OAuth (cancelamento, falha de rede, app Meta mal configurado). */
    private val _oauthError = MutableStateFlow<String?>(null)
    val oauthError: StateFlow<String?> = _oauthError.asStateFlow()

    /** True enquanto o app está conduzindo o usuário ao login do Instagram. */
    private val _oauthInProgress = MutableStateFlow(false)
    val oauthInProgress: StateFlow<Boolean> = _oauthInProgress.asStateFlow()

    /** Garante que o login automático aconteça uma única vez por sessão. */
    private var autoConnectTried = false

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
                autoConnectTried = false
                refreshAccount()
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
            autoConnectTried = false
            _oauthError.value = null
            _oauthInProgress.value = false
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

    // ── Instagram: perfil, posts, OAuth ──────────────────────────────────────

    private fun mapAccount(json: JSONObject): IgAccount = IgAccount(
        id = "active",
        igUserId = json.optString("igUserId"),
        username = json.optString("username"),
        name = json.optString("name").takeIf { it.isNotBlank() && it != "null" },
        profilePictureUrl = json.optString("profilePictureUrl").takeIf { it.isNotBlank() && it != "null" },
        followersCount = if (json.isNull("followersCount")) null else json.optInt("followersCount"),
        followsCount = if (json.isNull("followsCount")) null else json.optInt("followsCount"),
        mediaCount = if (json.isNull("mediaCount")) null else json.optInt("mediaCount"),
        connectedAt = json.optString("connectedAt"),
        expiresAt = json.optLong("expiresAt"),
        tokenStatus = json.optString("tokenStatus", "unknown"),
        lastSyncAt = json.optString("lastSyncAt").takeIf { it.isNotBlank() && it != "null" },
        lastSyncError = json.optString("lastSyncError").takeIf { it.isNotBlank() && it != "null" },
    )

    fun refreshAccount() {
        viewModelScope.launch {
            try {
                val acc = SocialBotApi.getAccount(getApplication())
                if (acc != null) db.igAccount().upsert(mapAccount(acc)) else db.igAccount().clear()
            } catch (_: Exception) {}
        }
    }

    fun syncInstagram() {
        viewModelScope.launch {
            _igBusy.value = true
            try {
                val acc = SocialBotApi.syncAccount(getApplication())
                db.igAccount().upsert(mapAccount(acc))
                setMessage("profile", "Perfil atualizado com dados reais do Instagram.")
            } catch (e: Exception) {
                setMessage("profile", "Falha ao atualizar: ${e.message}")
            } finally {
                _igBusy.value = false
            }
        }
    }

    fun disconnectInstagram() {
        viewModelScope.launch {
            try {
                SocialBotApi.disconnectAccount(getApplication())
                db.igAccount().clear()
                db.igPosts().clear()
                setMessage("profile", "Conta desconectada.")
            } catch (e: Exception) {
                setMessage("profile", "Falha ao desconectar: ${e.message}")
            }
        }
    }

    fun loadPosts() {
        viewModelScope.launch {
            _igBusy.value = true
            try {
                val json = SocialBotApi.getPosts(getApplication(), 25)
                val arr = json.optJSONArray("items") ?: JSONArray()
                val list = mutableListOf<IgPost>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        IgPost(
                            id = o.optString("id"),
                            caption = o.optString("caption").takeIf { it.isNotBlank() && it != "null" },
                            mediaType = o.optString("mediaType").takeIf { it.isNotBlank() && it != "null" },
                            mediaUrl = o.optString("mediaUrl").takeIf { it.isNotBlank() && it != "null" },
                            thumbnailUrl = o.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
                            permalink = o.optString("permalink").takeIf { it.isNotBlank() && it != "null" },
                            timestamp = o.optString("timestamp").takeIf { it.isNotBlank() && it != "null" },
                            likeCount = if (o.isNull("likeCount")) null else o.optInt("likeCount"),
                            commentsCount = if (o.isNull("commentsCount")) null else o.optInt("commentsCount"),
                        ),
                    )
                }
                db.igPosts().clear()
                db.igPosts().upsertAll(list)
                setMessage("posts", "Publicações atualizadas: ${list.size}.")
            } catch (e: Exception) {
                setMessage("posts", "Falha ao carregar publicações: ${e.message}")
            } finally {
                _igBusy.value = false
            }
        }
    }

    /**
     * Chamado logo depois do login próprio. Se já existe conta conectada e o
     * token está válido, não faz nada. Se o token expirou, tenta renovar pelo
     * endpoint oficial antes de pedir nova autorização. Se não há conta, abre
     * o OAuth oficial automaticamente (uma vez por sessão).
     */
    fun ensureInstagramConnected() {
        // O Instagram Local não usa OAuth da Meta: apenas atualiza o estado local.
        refreshAccount()
    }

    /** Mensagem de erro vinda do retorno do OAuth (deep link). */
    fun reportOAuthError(message: String) {
        _oauthInProgress.value = false
        _oauthError.value = message
    }

    fun clearOAuthError() {
        _oauthError.value = null
    }

    /**
     * Chamado quando a Activity volta ao primeiro plano. Se o usuário fechou o
     * navegador sem concluir (botão Voltar), o estado "Abrindo…" ficaria preso
     * e o botão de conectar continuaria desabilitado. O retorno real chega pelo
     * deep link e é tratado em MainActivity.
     */
    fun onReturnedToApp() {
        if (_oauthInProgress.value) _oauthInProgress.value = false
    }

    fun retryInstagramOAuth() {
        _oauthError.value = null
        startInstagramOAuth()
    }

    fun startInstagramOAuth() {
        // Abre o fluxo oficial no navegador do aparelho. O retorno chega pelo
        // deep link run.velixir.socialbotpro://oauth e é tratado em MainActivity.
        //
        // `client=socialbotpro` diz ao servidor para qual deep link devolver o
        // ticket. Sem isso o callback devolvia o link do Publicador de Reels
        // (run.velixir.igpublisher://oauth), que este app não escuta.
        val ctx = getApplication<Application>()
        _oauthError.value = null
        _oauthInProgress.value = true
        val state = run.velixir.socialbotpro.auth.SocialBotAuth.newOAuthState()
        run.velixir.socialbotpro.auth.SocialBotAuth.savePendingOAuthState(ctx, state)
        val url = run.velixir.socialbotpro.data.SocialBotMetaApi.authorizeUrl(state)
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (e: Exception) {
            _oauthInProgress.value = false
            _oauthError.value = "Não foi possível abrir o navegador: ${e.message}"
            setMessage("profile", "Não foi possível abrir o navegador: ${e.message}")
        }
    }

    // ── Automações remotas ───────────────────────────────────────────────────

    fun refreshRemoteAutomations() {
        viewModelScope.launch {
            try {
                val arr = SocialBotApi.listAutomations(getApplication())
                val list = mutableListOf<RemoteAutomation>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val kw = o.optJSONArray("keywords")
                    val kwStr = if (kw != null) (0 until kw.length()).joinToString(", ") { kw.getString(it) } else ""
                    list.add(
                        RemoteAutomation(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            type = o.optString("type"),
                            enabled = o.optBoolean("enabled"),
                            keywords = kwStr,
                            matchMode = o.optString("matchMode", "word"),
                            replyText = o.optString("replyText"),
                            privateReplyText = o.optString("privateReplyText"),
                            intervalSeconds = o.optInt("intervalSeconds", 60),
                            startTime = o.optString("startTime", "08:00"),
                            endTime = o.optString("endTime", "22:00"),
                            maxTasks = o.optInt("maxTasks", 20),
                            updatedAt = o.optString("updatedAt"),
                        ),
                    )
                }
                db.remoteAutomations().clear()
                db.remoteAutomations().upsertAll(list)
            } catch (_: Exception) {}
        }
    }

    fun saveRemoteAutomation(id: String?, name: String, type: String, keywords: String, reply: String, privateReply: String) {
        viewModelScope.launch {
            try {
                val body = JSONObject()
                    .put("name", name)
                    .put("type", type)
                    .put("keywords", JSONArray(keywords.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                    .put("replyText", reply)
                    .put("privateReplyText", privateReply)
                SocialBotApi.saveAutomation(getApplication(), id, body)
                setMessage("automations", "Automação salva.")
                refreshRemoteAutomations()
            } catch (e: Exception) {
                setMessage("automations", "Falha ao salvar: ${e.message}")
            }
        }
    }

    fun toggleRemoteAutomation(a: RemoteAutomation) {
        viewModelScope.launch {
            try {
                val body = JSONObject()
                    .put("name", a.name)
                    .put("type", a.type)
                    .put("enabled", !a.enabled)
                    .put("keywords", JSONArray(a.keywords.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                    .put("matchMode", a.matchMode)
                    .put("replyText", a.replyText)
                    .put("privateReplyText", a.privateReplyText)
                SocialBotApi.saveAutomation(getApplication(), a.id, body)
                refreshRemoteAutomations()
            } catch (e: Exception) {
                setMessage("automations", "Falha ao alterar: ${e.message}")
            }
        }
    }

    fun deleteRemoteAutomation(id: String) {
        viewModelScope.launch {
            try {
                SocialBotApi.deleteAutomation(getApplication(), id)
                refreshRemoteAutomations()
            } catch (e: Exception) {
                setMessage("automations", "Falha ao excluir: ${e.message}")
            }
        }
    }

    // ── Filas ────────────────────────────────────────────────────────────────

    fun refreshQueues() {
        viewModelScope.launch {
            try {
                val arr = SocialBotApi.listQueues(getApplication())
                val list = mutableListOf<RemoteQueue>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val bank = o.optJSONArray("captionBank")
                    val bankStr = if (bank != null) (0 until bank.length()).joinToString("\n") { bank.getString(it) } else ""
                    list.add(
                        RemoteQueue(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            captionMode = o.optString("captionMode", "single"),
                            singleCaption = o.optString("singleCaption"),
                            captionBank = bankStr,
                            status = o.optString("status", "PENDING"),
                            currentIndex = o.optInt("currentIndex", 0),
                            itemsJson = o.optJSONArray("items")?.toString() ?: "[]",
                            updatedAt = o.optString("updatedAt"),
                        ),
                    )
                }
                db.remoteQueues().clear()
                list.forEach { db.remoteQueues().upsert(it) }
            } catch (_: Exception) {}
        }
    }

    fun createQueue(name: String, mediaUrl: String, mediaType: String, captionMode: String, caption: String, bank: String) {
        viewModelScope.launch {
            try {
                val item = JSONObject()
                    .put("mediaUrl", mediaUrl)
                    .put("mediaType", mediaType)
                    .put("isVideo", mediaType == "REELS" || mediaType == "STORIES")
                    .put("caption", caption)
                val body = JSONObject()
                    .put("name", name)
                    .put("captionMode", captionMode)
                    .put("singleCaption", caption)
                    .put("captionBank", JSONArray(bank.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.take(10)))
                    .put("items", JSONArray().put(item))
                SocialBotApi.saveQueue(getApplication(), null, body)
                setMessage("queue", "Fila criada.")
                refreshQueues()
            } catch (e: Exception) {
                setMessage("queue", "Falha ao criar fila: ${e.message}")
            }
        }
    }

    fun queueAction(id: String, action: String) {
        viewModelScope.launch {
            try {
                SocialBotApi.queueAction(getApplication(), id, action)
                setMessage("queue", "Fila: $action.")
                refreshQueues()
            } catch (e: Exception) {
                setMessage("queue", "Falha: ${e.message}")
            }
        }
    }

    fun deleteQueue(id: String) {
        viewModelScope.launch {
            try {
                SocialBotApi.deleteQueue(getApplication(), id)
                db.remoteQueues().delete(id)
            } catch (e: Exception) {
                setMessage("queue", "Falha ao excluir: ${e.message}")
            }
        }
    }

    // ── Agendamentos ─────────────────────────────────────────────────────────

    fun refreshSchedules() {
        viewModelScope.launch {
            try {
                val arr = SocialBotApi.listSchedules(getApplication())
                val list = mutableListOf<RemoteSchedule>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        RemoteSchedule(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            automationId = o.optString("automationId").takeIf { it.isNotBlank() && it != "null" },
                            queueId = o.optString("queueId").takeIf { it.isNotBlank() && it != "null" },
                            mediaUrl = o.optString("mediaUrl").takeIf { it.isNotBlank() && it != "null" },
                            mediaType = o.optString("mediaType").takeIf { it.isNotBlank() && it != "null" },
                            caption = o.optString("caption").takeIf { it.isNotBlank() && it != "null" },
                            runAt = o.optLong("runAt"),
                            status = o.optString("status", "PENDING"),
                            updatedAt = o.optString("updatedAt"),
                        ),
                    )
                }
                db.remoteSchedules().clear()
                db.remoteSchedules().upsertAll(list)
            } catch (_: Exception) {}
        }
    }

    fun createSchedule(name: String, runAt: Long) {
        viewModelScope.launch {
            try {
                val body = JSONObject().put("name", name).put("runAt", runAt)
                SocialBotApi.saveSchedule(getApplication(), null, body)
                setMessage("schedules", "Agendamento criado.")
                refreshSchedules()
            } catch (e: Exception) {
                setMessage("schedules", "Falha ao agendar: ${e.message}")
            }
        }
    }

    fun deleteRemoteSchedule(id: String) {
        viewModelScope.launch {
            try {
                SocialBotApi.deleteSchedule(getApplication(), id)
                refreshSchedules()
            } catch (e: Exception) {
                setMessage("schedules", "Falha ao excluir: ${e.message}")
            }
        }
    }

    // ── Histórico remoto ─────────────────────────────────────────────────────

    fun refreshRemoteHistory() {
        viewModelScope.launch {
            try {
                val arr = SocialBotApi.listHistory(getApplication(), 200)
                val list = mutableListOf<RemoteHistory>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        RemoteHistory(
                            id = o.optString("id"),
                            timestamp = o.optString("timestamp"),
                            account = o.optString("account"),
                            operation = o.optString("operation"),
                            result = o.optString("result"),
                            status = o.optString("status").takeIf { it.isNotBlank() && it != "null" },
                            httpStatus = if (o.isNull("httpStatus")) null else o.optInt("httpStatus"),
                            metaCode = o.optString("metaCode").takeIf { it.isNotBlank() && it != "null" },
                            externalId = o.optString("externalId").takeIf { it.isNotBlank() && it != "null" },
                            error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
                            detail = o.optString("detail").takeIf { it.isNotBlank() && it != "null" },
                        ),
                    )
                }
                db.remoteHistory().clear()
                db.remoteHistory().upsertAll(list)
            } catch (_: Exception) {}
        }
    }

    // ── Modo INSTAGRAM LOCAL ────────────────────────────────────────────────

    val localTasks: StateFlow<List<run.velixir.socialbotpro.local.LocalTask>> = db.localTasks().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val localLogs: StateFlow<List<run.velixir.socialbotpro.local.LocalActionLog>> = db.localActionLog().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localRunning: StateFlow<Boolean> = run.velixir.socialbotpro.local.LocalRunner.running
    val localPaused: StateFlow<Boolean> = run.velixir.socialbotpro.local.LocalRunner.paused
    val localStatus: StateFlow<String> = run.velixir.socialbotpro.local.LocalRunner.status
    val localStepLog: StateFlow<List<String>> = run.velixir.socialbotpro.local.LocalRunner.stepLog
    val localScreen: StateFlow<run.velixir.socialbotpro.local.LocalScreen> = run.velixir.socialbotpro.local.LocalBridge.screen
    val localAccessibilityConnected: StateFlow<Boolean> = run.velixir.socialbotpro.local.LocalBridge.connected
    val localEventCount: StateFlow<Int> = run.velixir.socialbotpro.local.LocalBridge.eventCount
    val localLastEventAt: StateFlow<Long> = run.velixir.socialbotpro.local.LocalBridge.lastEventAt
    val localLastError: StateFlow<String?> = run.velixir.socialbotpro.local.LocalBridge.lastError

    /** Texto de diagnóstico copiável (para o usuário enviar os registros do aparelho). */
    fun diagnosticReport(): String {
        val app = getApplication<Application>()
        val bridge = run.velixir.socialbotpro.local.LocalBridge
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale("pt", "BR"))
        val lastAt = bridge.lastEventAt.value
        val sb = StringBuilder()
        sb.appendLine("MovieFlix Social Bot PRO — diagnóstico")
        sb.appendLine("Versão: ${run.velixir.socialbotpro.BuildConfig.VERSION_NAME} (${run.velixir.socialbotpro.BuildConfig.VERSION_CODE})")
        sb.appendLine("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        sb.appendLine("Instagram instalado: ${bridge.isInstagramInstalled(app)}")
        sb.appendLine("Serviço declarado no manifesto: sim (LocalInstagramService)")
        sb.appendLine("Acessibilidade ativada nas configurações: ${bridge.isEnabledInSettings(app)}")
        sb.appendLine("Serviço conectado (instância ativa): ${bridge.isConnected()}")
        sb.appendLine("Eventos recebidos: ${bridge.eventCount.value}")
        sb.appendLine("Último evento: ${if (lastAt > 0) fmt.format(java.util.Date(lastAt)) else "nenhum"}")
        sb.appendLine("Tela detectada: ${bridge.screen.value.name}")
        sb.appendLine("Textos visíveis lidos: ${bridge.visibleTexts.value.size}")
        sb.appendLine("Último erro: ${bridge.lastError.value ?: "nenhum"}")
        sb.appendLine("Motor: ${run.velixir.socialbotpro.local.AutomationRunner.state.value.name} · ${run.velixir.socialbotpro.local.AutomationRunner.status.value}")
        sb.appendLine("Automação em execução: ${run.velixir.socialbotpro.local.AutomationRunner.runningId.value ?: "nenhuma"}")
        sb.appendLine("Última ação: ${bridge.lastAction.value.ifBlank { "—" }}")
        return sb.toString()
    }

    fun addLocalTask(
        type: run.velixir.socialbotpro.local.LocalTaskType,
        targetUsername: String,
        message: String,
        requiresConfirmation: Boolean = true,
    ) {
        viewModelScope.launch {
            db.localTasks().upsert(
                run.velixir.socialbotpro.local.LocalTask(
                    type = type.name,
                    targetUsername = targetUsername.trim(),
                    message = message,
                    requiresConfirmation = requiresConfirmation,
                ),
            )
            setMessage("local", "Tarefa adicionada ao painel.")
        }
    }

    fun confirmLocalTask(id: Long) {
        run.velixir.socialbotpro.local.LocalRunner.confirm(getApplication(), id)
    }

    fun cancelLocalTask(id: Long) {
        run.velixir.socialbotpro.local.LocalRunner.cancelTask(getApplication(), id)
    }

    fun deleteLocalTask(id: Long) {
        viewModelScope.launch { db.localTasks().delete(id) }
    }

    fun startLocalRunner() {
        run.velixir.socialbotpro.local.LocalRunner.start(getApplication())
    }

    fun pauseLocalRunner() {
        run.velixir.socialbotpro.local.LocalRunner.pause()
    }

    fun resumeLocalRunner() {
        run.velixir.socialbotpro.local.LocalRunner.resume()
    }

    fun stopLocalRunner() {
        run.velixir.socialbotpro.local.LocalRunner.stop(getApplication())
    }

    fun clearLocalLogs() {
        viewModelScope.launch { db.localActionLog().clear() }
    }

    // ── Social Bot PRO 2.0: perfil, seguidores, mensagens, relatórios ──────

    val localProfile: StateFlow<run.velixir.socialbotpro.local.LocalProfile?> = db.localProfile().get()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val localSnapshots: StateFlow<List<run.velixir.socialbotpro.local.LocalFollowerSnapshot>> =
        db.localFollowerSnapshots().byKind("followers")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val localFollowingSnapshots: StateFlow<List<run.velixir.socialbotpro.local.LocalFollowerSnapshot>> =
        db.localFollowerSnapshots().byKind("following")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val localMessageLogs: StateFlow<List<run.velixir.socialbotpro.local.LocalMessageLog>> =
        db.localMessageLog().all()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Lê os textos visíveis da tela atual do Instagram e grava o perfil. */
    fun captureLocalProfile() {
        viewModelScope.launch {
            val texts = run.velixir.socialbotpro.local.LocalBridge.visibleTexts.value
            if (texts.isEmpty()) {
                setMessage("local", "Abra o seu perfil no Instagram e toque em atualizar novamente.")
                return@launch
            }
            val snap = run.velixir.socialbotpro.local.ProfileParser.parse(texts)
            if (snap.username == null && snap.followers == null && snap.following == null && snap.posts == null) {
                setMessage("local", "Nenhum dado de perfil visível na tela atual.")
                return@launch
            }
            db.localProfile().upsert(
                run.velixir.socialbotpro.local.LocalProfile(
                    username = snap.username,
                    fullName = snap.fullName,
                    followers = snap.followers,
                    following = snap.following,
                    posts = snap.posts,
                    bio = snap.bio,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            setMessage("local", "Perfil atualizado com os dados visíveis da tela.")
        }
    }

    /** Captura a lista de seguidores/seguindo visível e guarda um snapshot. */
    fun captureFollowerSnapshot(kind: String) {
        viewModelScope.launch {
            val texts = run.velixir.socialbotpro.local.LocalBridge.visibleTexts.value
            val users = run.velixir.socialbotpro.local.FollowerListParser.parse(texts)
            if (users.isEmpty()) {
                setMessage("followers", "Abra a lista de ${if (kind == "following") "seguindo" else "seguidores"} no Instagram e toque em capturar.")
                return@launch
            }
            db.localFollowerSnapshots().insert(
                run.velixir.socialbotpro.local.LocalFollowerSnapshot(
                    kind = kind,
                    usernamesJson = JSONArray(users).toString(),
                    count = users.size,
                ),
            )
            setMessage("followers", "Lista capturada: ${users.size} usuários.")
        }
    }

    /** Prepara uma mensagem individual e cria a tarefa local correspondente. */
    fun prepareLocalMessage(username: String, body: String) {
        val user = username.trim().removePrefix("@")
        if (user.isBlank() || body.isBlank()) {
            setMessage("messages", "Informe o usuário e a mensagem.")
            return
        }
        viewModelScope.launch {
            db.localMessageLog().insert(
                run.velixir.socialbotpro.local.LocalMessageLog(username = user, body = body),
            )
            db.localTasks().upsert(
                run.velixir.socialbotpro.local.LocalTask(
                    type = run.velixir.socialbotpro.local.LocalTaskType.SEND_DM.name,
                    targetUsername = user,
                    message = body,
                    requiresConfirmation = true,
                ),
            )
            setMessage("messages", "Mensagem preparada para @$user. Confirme na aba Local para enviar.")
        }
    }

    fun deleteLocalMessageLog(id: Long) {
        viewModelScope.launch { db.localMessageLog().clear() }
    }

    fun setLocalLimitsPreset(name: String) {
        run.velixir.socialbotpro.local.LocalRunner.limits =
            run.velixir.socialbotpro.local.LocalLimitsPresets.byName(name)
        setMessage("settings", "Limites: $name.")
    }

    // ── MOTOR DE AUTOMAÇÕES (2.1) ─────────────────────────────────────────────

    val automationConfigs: StateFlow<List<run.velixir.socialbotpro.local.AutomationConfigEntity>> =
        db.automationConfigs().all()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val automationEvents: StateFlow<List<run.velixir.socialbotpro.local.AutomationEventEntity>> =
        db.automationEvents().all()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val engineRunningId: StateFlow<Long?> = run.velixir.socialbotpro.local.AutomationRunner.runningId
    val engineState: StateFlow<run.velixir.socialbotpro.local.AutomationState> =
        run.velixir.socialbotpro.local.AutomationRunner.state
    val engineStatus: StateFlow<String> = run.velixir.socialbotpro.local.AutomationRunner.status
    val engineStepLog: StateFlow<List<String>> = run.velixir.socialbotpro.local.AutomationRunner.stepLog
    val engineCurrentItem: StateFlow<String?> = run.velixir.socialbotpro.local.AutomationRunner.currentItem

    fun automationItems(id: Long): StateFlow<List<run.velixir.socialbotpro.local.AutomationItemEntity>> =
        db.automationItems().byAutomation(id)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun createAutomation(
        name: String,
        type: run.velixir.socialbotpro.local.AutomationType,
        orderMode: String,
        maxItems: Int,
        intervalSeconds: Int,
        maxPerHour: Int,
        maxPerDay: Int,
        stopOnError: Boolean,
        messageTemplate: String,
    ) {
        if (name.isBlank()) {
            setMessage("automations", "Informe um nome para a automação.")
            return
        }
        viewModelScope.launch {
            db.automationConfigs().upsert(
                run.velixir.socialbotpro.local.AutomationConfigEntity(
                    name = name.trim(),
                    type = type.name,
                    orderMode = orderMode,
                    maxItems = maxItems,
                    intervalSeconds = intervalSeconds,
                    maxPerHour = maxPerHour,
                    maxPerDay = maxPerDay,
                    stopOnError = stopOnError,
                    messageTemplate = messageTemplate,
                ),
            )
            setMessage("automations", "Automação criada.")
        }
    }

    fun updateAutomation(config: run.velixir.socialbotpro.local.AutomationConfigEntity) {
        viewModelScope.launch {
            db.automationConfigs().upsert(config.copy(updatedAt = System.currentTimeMillis()))
            setMessage("automations", "Automação atualizada.")
        }
    }

    fun duplicateAutomation(config: run.velixir.socialbotpro.local.AutomationConfigEntity) {
        viewModelScope.launch {
            val newId = db.automationConfigs().upsert(
                config.copy(
                    id = 0,
                    name = config.name + " (cópia)",
                    state = run.velixir.socialbotpro.local.AutomationState.PARADA.name,
                    currentItemId = 0,
                    lastError = null,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            val items = db.automationItems().byAutomationOnce(config.id)
            if (items.isNotEmpty()) {
                db.automationItems().upsertAll(
                    items.map {
                        it.copy(
                            id = 0, automationId = newId,
                            status = run.velixir.socialbotpro.local.ItemStatus.PENDENTE.name,
                            result = null, error = null, attempts = 0, startedAt = 0, finishedAt = 0,
                        )
                    },
                )
            }
            setMessage("automations", "Automação duplicada.")
        }
    }

    fun deleteAutomationConfig(id: Long) {
        viewModelScope.launch {
            db.automationItems().deleteByAutomation(id)
            db.automationConfigs().delete(id)
            setMessage("automations", "Automação excluída.")
        }
    }

    fun addAutomationItem(
        automationId: Long,
        targetUsername: String,
        contentRef: String = "",
        message: String = "",
    ) {
        viewModelScope.launch {
            val existing = db.automationItems().byAutomationOnce(automationId)
            db.automationItems().upsert(
                run.velixir.socialbotpro.local.AutomationItemEntity(
                    automationId = automationId,
                    position = (existing.maxOfOrNull { it.position } ?: 0) + 1,
                    targetUsername = targetUsername.trim().removePrefix("@"),
                    contentRef = contentRef,
                    message = message,
                ),
            )
            setMessage("automations", "Item adicionado à fila.")
        }
    }

    fun addAutomationItemsBulk(automationId: Long, usernames: List<String>) {
        viewModelScope.launch {
            val existing = db.automationItems().byAutomationOnce(automationId)
            var pos = (existing.maxOfOrNull { it.position } ?: 0)
            val seen = existing.map { it.targetUsername.lowercase() }.toMutableSet()
            val toAdd = mutableListOf<run.velixir.socialbotpro.local.AutomationItemEntity>()
            for (u in usernames) {
                val clean = u.trim().removePrefix("@")
                if (clean.isBlank() || !seen.add(clean.lowercase())) continue
                pos++
                toAdd.add(
                    run.velixir.socialbotpro.local.AutomationItemEntity(
                        automationId = automationId, position = pos, targetUsername = clean,
                    ),
                )
            }
            if (toAdd.isNotEmpty()) db.automationItems().upsertAll(toAdd)
            setMessage("automations", "${toAdd.size} itens adicionados à fila.")
        }
    }

    fun removeAutomationItem(id: Long) {
        viewModelScope.launch { db.automationItems().delete(id) }
    }

    fun resetAutomationFailed(automationId: Long) {
        viewModelScope.launch {
            db.automationItems().resetFailed(automationId)
            setMessage("automations", "Itens com falha reenfileirados.")
        }
    }

    fun startAutomation(id: Long) {
        run.velixir.socialbotpro.local.AutomationRunner.start(getApplication(), id)
    }

    fun pauseAutomation() {
        run.velixir.socialbotpro.local.AutomationRunner.pause(getApplication())
    }

    fun resumeAutomation() {
        run.velixir.socialbotpro.local.AutomationRunner.resume(getApplication())
    }

    fun stopAutomation() {
        run.velixir.socialbotpro.local.AutomationRunner.stop(getApplication())
    }

    fun clearAutomationEvents() {
        viewModelScope.launch { db.automationEvents().clear() }
    }

    // ── Social Bot PRO 3.0 ──────────────────────────────────────────────────
    val v3Session: StateFlow<run.velixir.socialbotpro.v3.SessionSnapshot> =
        run.velixir.socialbotpro.v3.InstagramSessionManager.snapshot
    val v3Automations: StateFlow<List<run.velixir.socialbotpro.v3.AutomationV3Entity>> =
        db.v3Automations().all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val v3Events: StateFlow<List<run.velixir.socialbotpro.v3.AutomationEventV3Entity>> =
        db.v3Events().all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val v3Media: StateFlow<List<run.velixir.socialbotpro.v3.MediaItemEntity>> =
        db.v3Media().all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val v3Templates: StateFlow<List<run.velixir.socialbotpro.v3.MessageTemplateV3Entity>> =
        db.v3MessageTemplates().all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val v3Collections: StateFlow<List<run.velixir.socialbotpro.v3.ProfileCollectionEntity>> =
        db.v3ProfileCollections().all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val v3EngineRunningId: StateFlow<Long?> = run.velixir.socialbotpro.v3.AutomationEngineV3.runningId
    val v3EngineState: StateFlow<run.velixir.socialbotpro.v3.V3AutomationState> =
        run.velixir.socialbotpro.v3.AutomationEngineV3.state
    val v3EngineStatus: StateFlow<String> = run.velixir.socialbotpro.v3.AutomationEngineV3.status
    val v3EngineCurrent: StateFlow<String?> = run.velixir.socialbotpro.v3.AutomationEngineV3.currentTask
    val v3EngineLog: StateFlow<List<String>> = run.velixir.socialbotpro.v3.AutomationEngineV3.log

    fun v3Tasks(id: Long): StateFlow<List<run.velixir.socialbotpro.v3.AutomationTaskV3Entity>> =
        db.v3Tasks().byAutomation(id)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun v3CreateAutomation(
        name: String,
        description: String,
        kind: run.velixir.socialbotpro.v3.V3AutomationKind,
        settings: run.velixir.socialbotpro.v3.V3AutomationSettings,
    ) {
        if (name.isBlank()) { setMessage("v3", "Informe um nome para a automação."); return }
        viewModelScope.launch {
            db.v3Automations().upsert(
                run.velixir.socialbotpro.v3.AutomationV3Entity(
                    name = name.trim(), description = description.trim(), kind = kind.name,
                    category = kind.label,
                    settingsJson = run.velixir.socialbotpro.v3.AutomationEngineV3.settingsJson(settings),
                ),
            )
            setMessage("v3", "Automação criada.")
        }
    }

    fun v3UpdateAutomation(entity: run.velixir.socialbotpro.v3.AutomationV3Entity) {
        viewModelScope.launch {
            db.v3Automations().upsert(entity.copy(updatedAt = System.currentTimeMillis()))
            setMessage("v3", "Automação atualizada.")
        }
    }

    fun v3DeleteAutomation(id: Long) {
        viewModelScope.launch {
            db.v3Tasks().deleteByAutomation(id)
            db.v3Automations().delete(id)
            setMessage("v3", "Automação excluída.")
        }
    }

    fun v3AddTask(automationId: Long, title: String, target: String, payload: String = "") {
        viewModelScope.launch {
            val existing = db.v3Tasks().byAutomationOnce(automationId)
            db.v3Tasks().upsert(
                run.velixir.socialbotpro.v3.AutomationTaskV3Entity(
                    automationId = automationId,
                    position = (existing.maxOfOrNull { it.position } ?: 0) + 1,
                    title = title.trim(), target = target.trim().removePrefix("@"), payload = payload,
                ),
            )
            setMessage("v3", "Tarefa adicionada à fila.")
        }
    }

    fun v3AddTasksBulk(automationId: Long, targets: List<String>) {
        viewModelScope.launch {
            val existing = db.v3Tasks().byAutomationOnce(automationId)
            var pos = existing.maxOfOrNull { it.position } ?: 0
            val seen = existing.map { it.target.lowercase() }.toMutableSet()
            val toAdd = mutableListOf<run.velixir.socialbotpro.v3.AutomationTaskV3Entity>()
            for (t in targets) {
                val clean = t.trim().removePrefix("@")
                if (clean.isBlank() || !seen.add(clean.lowercase())) continue
                pos++
                toAdd.add(
                    run.velixir.socialbotpro.v3.AutomationTaskV3Entity(
                        automationId = automationId, position = pos, title = clean, target = clean,
                    ),
                )
            }
            if (toAdd.isNotEmpty()) db.v3Tasks().upsertAll(toAdd)
            setMessage("v3", "${toAdd.size} tarefas adicionadas.")
        }
    }

    fun v3RemoveTask(id: Long) { viewModelScope.launch { db.v3Tasks().delete(id) } }

    fun v3ConfirmTask(id: Long) {
        viewModelScope.launch {
            db.v3Tasks().setStatus(id, run.velixir.socialbotpro.v3.V3TaskStatus.PENDENTE.name, null, null, 0)
            setMessage("v3", "Tarefa confirmada.")
        }
    }

    fun v3Start(id: Long) { run.velixir.socialbotpro.v3.AutomationEngineV3.start(getApplication(), id) }
    fun v3Pause() { run.velixir.socialbotpro.v3.AutomationEngineV3.pause(getApplication()) }
    fun v3Resume() { run.velixir.socialbotpro.v3.AutomationEngineV3.resume(getApplication()) }
    fun v3Stop() { run.velixir.socialbotpro.v3.AutomationEngineV3.stop(getApplication()) }

    fun v3RefreshSession() { run.velixir.socialbotpro.v3.InstagramSessionManager.refresh(getApplication()) }
    fun v3CaptureProfile() { run.velixir.socialbotpro.v3.InstagramSessionManager.captureProfileFromPage() }
    fun v3LogoutInstagram() { run.velixir.socialbotpro.v3.InstagramSessionManager.logout(getApplication()) }

    fun v3AddMedia(items: List<run.velixir.socialbotpro.v3.MediaQueueItem>) {
        run.velixir.socialbotpro.v3.MediaQueueManager.addMedia(getApplication(), items)
    }
    fun v3UpdateMediaCaption(id: Long, caption: String, hashtags: String) {
        run.velixir.socialbotpro.v3.MediaQueueManager.updateCaption(getApplication(), id, caption, hashtags)
    }
    fun v3RemoveMedia(id: Long) { run.velixir.socialbotpro.v3.MediaQueueManager.remove(getApplication(), id) }
    fun v3ClearMedia() { run.velixir.socialbotpro.v3.MediaQueueManager.clear(getApplication()) }
    fun v3PrepareNextMedia() { run.velixir.socialbotpro.v3.MediaQueueManager.prepareNext(getApplication()) }
    fun v3ConfirmPublished(id: Long) { run.velixir.socialbotpro.v3.MediaQueueManager.confirmPublished(getApplication(), id) }
    fun v3MarkUnconfirmed(id: Long) { run.velixir.socialbotpro.v3.MediaQueueManager.markUnconfirmed(getApplication(), id) }

    fun v3SaveTemplate(name: String, body: String, category: String) {
        if (name.isBlank() || body.isBlank()) { setMessage("v3", "Informe nome e texto do modelo."); return }
        viewModelScope.launch {
            db.v3MessageTemplates().upsert(
                run.velixir.socialbotpro.v3.MessageTemplateV3Entity(name = name.trim(), body = body, category = category),
            )
            setMessage("v3", "Modelo salvo.")
        }
    }
    fun v3DeleteTemplate(id: Long) { viewModelScope.launch { db.v3MessageTemplates().delete(id) } }

    fun v3SaveCollection(name: String, usernames: List<String>, note: String) {
        if (name.isBlank()) { setMessage("v3", "Informe um nome para a lista."); return }
        viewModelScope.launch {
            db.v3ProfileCollections().upsert(
                run.velixir.socialbotpro.v3.ProfileCollectionEntity(
                    name = name.trim(),
                    usernamesJson = org.json.JSONArray(usernames.map { it.trim().removePrefix("@") }).toString(),
                    note = note,
                ),
            )
            setMessage("v3", "Lista salva.")
        }
    }
    fun v3DeleteCollection(id: Long) { viewModelScope.launch { db.v3ProfileCollections().delete(id) } }
}
