package run.velixir.reelsai.brain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import run.velixir.reelsai.data.ReelSettings
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente HTTP do cerebro de IA (API OpenAI Chat Completions).
 *
 * - Envia a arvore de acessibilidade, o objetivo, a etapa, a legenda, o
 *   historico recente e (quando disponivel) a captura de tela (visao).
 * - A chave fica apenas no aparelho (SharedPreferences) ou no BuildConfig
 *   local (nunca no repositorio) e nunca e registrada em log.
 * - Qualquer falha (sem chave, sem rede, 429, resposta invalida) retorna null
 *   e o cerebro local (ScreenBrain) assume.
 */
object AiClient {

    /** Ultimo diagnostico (sem segredos) para a tela de Configuracoes. */
    @Volatile
    var lastStatus: String = "nao consultado"

    suspend fun decide(
        s: ScreenSnapshot,
        ctx: BrainContext,
        stage: Stage,
        settings: ReelSettings,
        imageBase64: String? = null,
        history: List<String> = emptyList(),
    ): BrainAction? = withContext(Dispatchers.IO) {
        if (!settings.aiEnabled) { lastStatus = "IA desligada"; return@withContext null }
        if (settings.aiApiKey.isBlank()) { lastStatus = "sem chave"; return@withContext null }
        if (settings.aiEndpoint.isBlank()) { lastStatus = "sem endpoint"; return@withContext null }
        try {
            val body = AiBrain.buildMessages(s, ctx, stage, imageBase64, history)
                .replace("__MODEL__", settings.aiModel)
            val conn = (URL(settings.aiEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${settings.aiApiKey}")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            conn.disconnect()
            if (code !in 200..299) {
                lastStatus = "HTTP $code" + if (code == 429) " (sem creditos/limite)" else ""
                return@withContext null
            }
            val action = AiBrain.parseDecision(text, s, ctx)
            lastStatus = if (action != null) "ok: ${action.javaClass.simpleName}" else "resposta invalida"
            action
        } catch (e: Exception) {
            lastStatus = "erro de rede: ${e.javaClass.simpleName}"
            null
        }
    }
}
