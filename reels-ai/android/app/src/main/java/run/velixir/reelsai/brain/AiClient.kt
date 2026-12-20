package run.velixir.reelsai.brain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import run.velixir.reelsai.data.ReelSettings
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente HTTP do cerebro de IA (endpoint compativel com OpenAI Chat Completions).
 * A chave fica apenas no aparelho (SharedPreferences) e nunca e registrada em log.
 * Qualquer falha retorna null e o cerebro local (ScreenBrain) assume.
 */
object AiClient {

    suspend fun decide(
        s: ScreenSnapshot,
        ctx: BrainContext,
        stage: Stage,
        settings: ReelSettings,
    ): BrainAction? = withContext(Dispatchers.IO) {
        if (!settings.aiEnabled || settings.aiApiKey.isBlank() || settings.aiEndpoint.isBlank()) return@withContext null
        try {
            val body = AiBrain.buildMessages(s, ctx, stage).replace("__MODEL__", settings.aiModel)
            val conn = (URL(settings.aiEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${settings.aiApiKey}")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            conn.disconnect()
            if (code !in 200..299) return@withContext null
            AiBrain.parseDecision(text, s, ctx)
        } catch (_: Exception) {
            null
        }
    }
}
