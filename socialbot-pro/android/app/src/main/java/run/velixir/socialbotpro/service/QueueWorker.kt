package run.velixir.socialbotpro.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import run.velixir.socialbotpro.data.SocialBotApi
import org.json.JSONObject

/**
 * ── WORKER DA FILA DE PUBLICAÇÃO ─────────────────────────────────────────────
 *
 * Executa em segundo plano (WorkManager) o processamento de UM item da fila.
 * O backend é idempotente: item já concluído nunca é publicado de novo. Se a
 * fila continuar RUNNING, o worker se reagenda para o próximo item.
 */
class QueueWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val queueId = inputData.getString("queueId") ?: return Result.failure()
        return try {
            val json = SocialBotApi.processNext(applicationContext, queueId)
            val queue = json.optJSONObject("queue")
            val status = queue?.optString("status") ?: ""
            val done = json.optBoolean("done", false)
            if (!done && status == "RUNNING") {
                // Reagenda o próximo item.
                val next = androidx.work.OneTimeWorkRequestBuilder<QueueWorker>()
                    .setInputData(androidx.work.workDataOf("queueId" to queueId))
                    .build()
                androidx.work.WorkManager.getInstance(applicationContext).enqueue(next)
            }
            Result.success()
        } catch (e: Exception) {
            // Falha definitiva: o backend já marcou o item e pausou a fila.
            Result.success()
        }
    }
}
