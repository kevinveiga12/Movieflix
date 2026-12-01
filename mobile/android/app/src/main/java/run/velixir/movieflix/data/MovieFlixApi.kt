package run.velixir.movieflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Cliente HTTP do MovieFlix.
 *
 * Fala com a MESMA API do site (https://movieflix.velixir.run/api). Não existe
 * backend próprio do app: usuários, catálogo, favoritos, histórico e regras de
 * acesso são os do site, então o que muda no celular aparece na TV e no site.
 *
 * Nenhuma chave privada vive aqui. A única credencial é o token de sessão do
 * próprio usuário, guardado criptografado em SessionStore.
 */
class MovieFlixApi(
    private val baseUrl: String,
    private val session: SessionStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private suspend fun get(path: String, auth: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url("$baseUrl$path").get()
            if (auth) session.accessToken?.let { builder.header("Authorization", "Bearer $it") }
            client.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, body)
                body
            }
        }

    private suspend fun post(path: String, body: String, auth: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url("$baseUrl$path")
                .post(body.toRequestBody(jsonMedia))
            if (auth) session.accessToken?.let { builder.header("Authorization", "Bearer $it") }
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(resp.code, text)
                text
            }
        }

    // ── Catálogo ────────────────────────────────────────────────────────────

    suspend fun movies(limit: Int = 60, offset: Int = 0, genre: String? = null): CatalogResponse {
        val q = buildString {
            append("/api/catalog/movies?limit=$limit&offset=$offset")
            if (!genre.isNullOrBlank()) append("&genre=${enc(genre)}")
        }
        // `auth = true`: o servidor usa o token para saber se o perfil ativo é
        // infantil e, nesse caso, devolver só conteúdo infantil.
        return json.decodeFromString(get(q, auth = true))
    }

    suspend fun series(limit: Int = 60, offset: Int = 0, genre: String? = null): CatalogResponse {
        val q = buildString {
            append("/api/catalog/series?limit=$limit&offset=$offset")
            if (!genre.isNullOrBlank()) append("&genre=${enc(genre)}")
        }
        return json.decodeFromString(get(q, auth = true))
    }

    suspend fun search(term: String, limit: Int = 40): CatalogResponse {
        // A busca também respeita o perfil infantil.
        val movies = json.decodeFromString<CatalogResponse>(
            get("/api/catalog/movies?q=${enc(term)}&limit=$limit", auth = true),
        )
        val series = json.decodeFromString<CatalogResponse>(
            get("/api/catalog/series?q=${enc(term)}&limit=$limit", auth = true),
        )
        return CatalogResponse(movies.total + series.total, movies.items + series.items)
    }

    suspend fun genres(): GenresResponse = json.decodeFromString(get("/api/catalog/genres"))

    suspend fun seasons(tmdbId: Long): SeasonsResponse =
        json.decodeFromString(get("/api/db/series/$tmdbId/episodes"))

    // ── TV AO VIVO ────────────────────────────────────────────────────────────
    //
    // Fala com o módulo `/api/live-tv/*`, que já existia no servidor e é
    // PRIVADO por padrão (só o proprietário vê). Todas as chamadas levam o
    // token de sessão: sem ele o servidor responde 401/403 e a aba não abre.
    //
    // O catálogo tem mais de 2 mil canais, então a filtragem é feita no
    // SERVIDOR — o app nunca baixa a lista inteira.

    /** Acesso do usuário logado à TV ao vivo. */
    suspend fun liveAccess(): LiveAccessResponse =
        json.decodeFromString(get("/api/live-tv/access", auth = true))

    /**
     * Canais autorizados.
     *
     * O servidor devolve a lista completa (não pagina) porque o módulo foi
     * desenhado assim; o filtro por categoria e a busca são aplicados aqui,
     * sobre a lista já carregada. Com 2 mil itens isso é rápido e evita uma
     * ida ao servidor a cada tecla digitada.
     */
    suspend fun liveChannels(): LiveChannelsResponse =
        json.decodeFromString(get("/api/live-tv/channels", auth = true))

    /**
     * URL de reprodução de um canal, apontando para o proxy do servidor.
     *
     * O ExoPlayer busca o manifesto aqui; o servidor resolve a origem pelo
     * `id` e valida o host contra a allowlist do canal. É o que evita CORS e
     * Referer no aparelho — e o que impede o proxy de virar acesso aberto.
     *
     * O `ticket` é obrigatório: o ExoPlayer NÃO manda `Authorization` ao buscar
     * o manifesto, então sem `?t=` a rota respondia 401 e o canal não abria.
     * O ticket é pedido com a sessão em `liveTicket()` e vai na URL.
     */
    fun liveStreamUrl(channelId: String, ticket: String): String {
        val c = java.net.URLEncoder.encode(channelId, "UTF-8")
        val t = java.net.URLEncoder.encode(ticket, "UTF-8")
        return "$baseUrl/api/live-tv/stream/index.m3u8?c=$c&t=$t"
    }

    /**
     * Ticket de reprodução de um canal (curto, preso ao canal).
     *
     * Pedido com a sessão; o player usa o valor em `?t=`. Sem isso o vídeo não
     * abre, porque o player de mídia não envia cabeçalho de autorização.
     */
    suspend fun liveTicket(channelId: String): LiveTicketResponse =
        json.decodeFromString(
            get("/api/live-tv/ticket?c=${java.net.URLEncoder.encode(channelId, "UTF-8")}", auth = true),
        )

    /**
     * Títulos que o provedor realmente serve.
     *
     * O catálogo já chega filtrado pela API, mas Favoritos e Histórico são
     * lidos direto do Supabase e podem ter linhas de títulos que hoje não abrem.
     * Esta lista permite esconder esses cards sem apagar nada do banco.
     *
     * Devolve `null` quando a rota não responde — nesse caso o app NÃO filtra,
     * para não esconder tudo por causa de uma falha de rede.
     */
    suspend fun availability(): Availability? =
        runCatching { json.decodeFromString<Availability>(get("/api/catalog/availability")) }.getOrNull()

    // ── Autenticação ────────────────────────────────────────────────────────

    suspend fun login(email: String, password: String): LoginResponse {
        val body = """{"email":${str(email)},"password":${str(password)}}"""
        val resp = json.decodeFromString<LoginResponse>(post("/api/auth/login", body))
        resp.session?.let { session.save(it, resp.user?.email ?: email, resp.user?.id) }
        return resp
    }

    suspend fun signup(email: String, password: String, fullName: String): SignupResponse {
        val body = """{"email":${str(email)},"password":${str(password)},"fullName":${str(fullName)}}"""
        return json.decodeFromString(post("/api/auth/signup", body))
    }

    suspend fun requestRecoveryCode(email: String): String =
        post("/api/auth/request-code", """{"email":${str(email)}}""")

    suspend fun verifyRecoveryCode(email: String, code: String, newPassword: String): String =
        post(
            "/api/auth/verify-code",
            """{"email":${str(email)},"code":${str(code)},"newPassword":${str(newPassword)}}""",
        )

    suspend fun subscription(): SubscriptionResponse =
        json.decodeFromString(get("/api/subscription", auth = true))

    suspend fun plans(email: String?): PlansResponse {
        val q = if (email.isNullOrBlank()) "/api/plans" else "/api/plans?email=${enc(email)}"
        return json.decodeFromString(get(q))
    }

    /**
     * O Pix está disponível neste servidor?
     *
     * Depende de `MP_ACCESS_TOKEN` no backend. Quando não está, a tela de
     * planos mantém o botão do WhatsApp — melhor vender pelo caminho que
     * funciona do que mostrar um botão que dá erro.
     */
    suspend fun pixConfig(): PixConfig =
        json.decodeFromString(get("/api/payments/config"))

    /**
     * Cria a cobrança Pix.
     *
     * O VALOR NÃO É ENVIADO: o servidor resolve o preço do plano/período com a
     * mesma função que a tela de planos usa. Mandar o valor daqui permitiria
     * pedir Premium pagando Básico.
     */
    suspend fun createPix(planCode: String, period: String): PixCharge {
        val body = """{"plan_code":${str(planCode)},"period":${str(period)}}"""
        return json.decodeFromString(post("/api/payments/pix", body, auth = true))
    }

    /**
     * Tokeniza o cartão DIRETO no Mercado Pago.
     *
     * O número, o CVV e a validade vão desta função para `api.mercadopago.com`
     * com a chave PÚBLICA — nunca para o backend do MovieFlix. Volta um `token`
     * de uso único, que é a ÚNICA coisa enviada ao nosso servidor.
     */
    suspend fun tokenizeCard(
        publicKey: String,
        cardNumber: String,
        month: Int,
        year: Int,
        cvv: String,
        holderName: String,
    ): CardTokenResult = withContext(Dispatchers.IO) {
        val body = buildString {
            append("{")
            append("\"card_number\":").append(str(cardNumber))
            append(",\"expiration_month\":").append(month)
            append(",\"expiration_year\":").append(year)
            append(",\"security_code\":").append(str(cvv))
            append(",\"cardholder\":{\"name\":").append(str(holderName)).append("}")
            append("}")
        }
        val req = Request.Builder()
            .url("https://api.mercadopago.com/v1/card_tokens?public_key=${enc(publicKey)}")
            .post(body.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, "card_token_failed")
            val obj = json.parseToJsonElement(text).jsonObject
            CardTokenResult(
                token = obj["id"]?.jsonPrimitive?.contentOrNull
                    ?: throw ApiException(400, "no_token"),
                paymentMethodId = obj["payment_method"]
                    ?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull,
                issuerId = obj["issuer"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    /** Cobra o cartão pelo token — o corpo não tem nenhum dado de cartão. */
    suspend fun createCardCharge(
        planCode: String,
        period: String,
        token: String,
        paymentMethodId: String,
        issuerId: String?,
    ): CardCharge {
        val body = buildString {
            append("{")
            append("\"plan_code\":").append(str(planCode))
            append(",\"period\":").append(str(period))
            append(",\"token\":").append(str(token))
            append(",\"payment_method_id\":").append(str(paymentMethodId))
            if (!issuerId.isNullOrBlank()) append(",\"issuer_id\":").append(str(issuerId))
            append("}")
        }
        return json.decodeFromString(post("/api/payments/card", body, auth = true))
    }

    /**
     * Status do pagamento — a tela consulta em intervalos até aprovar.
     *
     * No servidor esta rota também reconcilia: se o webhook se perdeu, é esta
     * consulta que ativa. Mas ela só ativa com confirmação oficial do Mercado
     * Pago, nunca porque o app disse que pagou.
     */
    suspend fun pixStatus(paymentId: String): PixCharge =
        json.decodeFromString(get("/api/payments/${enc(paymentId)}/status", auth = true))

    /**
     * Números do painel administrativo.
     *
     * O servidor responde 403 para quem não é admin — o app não tem como
     * forjar isso, porque a checagem é feita em `profiles.is_admin` com a
     * Service Role, nunca com dado que o cliente envia.
     */
    suspend fun adminStats(): AdminStats =
        json.decodeFromString(get("/api/admin/stats", auth = true))

    // ── Reprodução ──────────────────────────────────────────────────────────

    /**
     * Pede autorização ao servidor. A decisão de liberar ou não é SEMPRE do
     * backend (app_metadata + created_at) — o app nunca decide sozinho.
     */
    suspend fun authorizePlayback(
        tmdbId: Long,
        season: Int? = null,
        episode: Int? = null,
    ): PlaybackResponse {
        val body = buildString {
            append("""{"tmdbId":$tmdbId""")
            if (season != null) append(""","season":$season""")
            if (episode != null) append(""","episode":$episode""")
            append("}")
        }
        val r = json.decodeFromString<PlaybackResponse>(post("/api/playback/authorize", body, auth = true))
        return r.copy(
            source = r.source?.let { it.copy(url = absolute(it.url)) },
            sources = r.sources.map { it.copy(url = absolute(it.url)) },
        )
    }

    /**
     * Ancora no host da API uma URL que veio como caminho relativo.
     *
     * O servidor devolve o proxy como `/api/stream.m3u8?u=...` porque no
     * navegador a origem da página já é a do site. No app NÃO existe origem:
     * `MediaItem.fromUri("/api/...")` produz uma URI sem esquema, o ExoPlayer
     * não consegue resolver e o player fica em 0:00 / 0:00 com a tela preta.
     */
    private fun absolute(url: String): String =
        if (url.startsWith("/")) "$baseUrl$url" else url

    // ── Favoritos e histórico ───────────────────────────────────────────────
    //
    // Vão DIRETO ao Supabase, exatamente como o site faz (src/lib/userData.ts),
    // usando as tabelas reais `favorites` e `watch_history`. A RLS do Supabase
    // garante que cada usuário só lê e escreve as próprias linhas — o app não
    // tem e não precisa de nenhum privilégio extra.
    //
    // Escolha deliberada: assim o app NÃO exige nenhuma rota nova no servidor
    // do site, e o site continua exatamente como está.

    private var supabaseUrl: String? = null
    private var supabaseAnon: String? = null

    /** Lê a configuração pública do site (URL + chave anon, ambas públicas). */
    private suspend fun ensureSupabase() {
        if (supabaseUrl != null && supabaseAnon != null) return
        val cfg = json.decodeFromString<PublicConfig>(get("/api/config"))
        supabaseUrl = cfg.supabaseUrl
        supabaseAnon = cfg.supabaseAnonKey
    }

    private suspend fun sbGet(path: String): String = withContext(Dispatchers.IO) {
        ensureSupabase()
        val token = session.accessToken ?: throw ApiException(401, "sem sessão")
        val req = Request.Builder()
            .url("${supabaseUrl}/rest/v1/$path")
            .header("apikey", supabaseAnon!!)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(req).execute().use { r ->
            val b = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, b)
            b
        }
    }

    private suspend fun sbWrite(
        method: String,
        path: String,
        body: String,
        prefer: String? = null,
    ): String = withContext(Dispatchers.IO) {
        ensureSupabase()
        val token = session.accessToken ?: throw ApiException(401, "sem sessão")
        val b = Request.Builder()
            .url("${supabaseUrl}/rest/v1/$path")
            .header("apikey", supabaseAnon!!)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .apply { prefer?.let { header("Prefer", it) } }
            .method(method, body.toRequestBody(jsonMedia))
            .build()
        client.newCall(b).execute().use { r ->
            val t = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, t)
            t
        }
    }

    suspend fun favorites(): List<FavoriteRow> {
        val uid = session.userId ?: return emptyList()
        return json.decodeFromString(
            sbGet("favorites?select=id,user_id,tmdb_id,media_type,title,created_at&user_id=eq.$uid&order=created_at.desc"),
        )
    }

    /** Devolve true se ficou favoritado, false se foi removido. */
    suspend fun toggleFavorite(t: Title, currentlyFavorite: Boolean): Boolean {
        val uid = session.userId ?: throw ApiException(401, "sem sessão")
        if (currentlyFavorite) {
            sbWrite("DELETE", "favorites?user_id=eq.$uid&tmdb_id=eq.${t.tmdbId}", "")
            return false
        }
        val body = """{"user_id":${str(uid)},"tmdb_id":${t.tmdbId},"media_type":${str(t.type)},"title":${str(t.title)}}"""
        sbWrite("POST", "favorites", body, prefer = "return=minimal")
        return true
    }

    suspend fun history(): List<HistoryRow> {
        val uid = session.userId ?: return emptyList()
        return json.decodeFromString(
            sbGet(
                "watch_history?select=id,user_id,tmdb_id,media_type,title,poster_url," +
                    "position_seconds,duration_seconds,progress,episode_id,updated_at" +
                    "&user_id=eq.$uid&order=updated_at.desc&limit=60",
            ),
        )
    }

    /**
     * Grava a posição de reprodução. É o que faz "continuar assistindo"
     * atravessar celular, TV e site: todos leem a mesma linha.
     */
    suspend fun saveProgress(
        t: Title,
        positionSeconds: Double,
        durationSeconds: Double,
        episodeId: String? = null,
    ) {
        val uid = session.userId ?: return
        val progress =
            if (durationSeconds > 0) (positionSeconds / durationSeconds).coerceIn(0.0, 1.0) else 0.0
        val body = buildString {
            append("""{"user_id":${str(uid)},"tmdb_id":${t.tmdbId}""")
            append(""","media_type":${str(t.type)},"title":${str(t.title)}""")
            append(""","poster_url":${str(t.posterUrl)}""")
            append(""","position_seconds":$positionSeconds,"duration_seconds":$durationSeconds""")
            append(""","progress":$progress""")
            if (episodeId != null) append(""","episode_id":${str(episodeId)}""")
            append(""","updated_at":${str(java.time.Instant.now().toString())}""")
            append("}")
        }
        // upsert: a tabela tem uma linha por (user_id, tmdb_id, episode_id).
        sbWrite(
            "POST",
            "watch_history?on_conflict=user_id,tmdb_id,episode_id",
            body,
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Escapa uma string para JSON sem depender de reflection. */
    private fun str(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }
}

class ApiException(val status: Int, val body: String) :
    Exception("HTTP $status: ${body.take(200)}")
