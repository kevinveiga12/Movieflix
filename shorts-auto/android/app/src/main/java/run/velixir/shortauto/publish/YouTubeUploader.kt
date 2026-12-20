package run.velixir.shortauto.publish

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import run.velixir.shortauto.auth.GoogleAuth
import run.velixir.shortauto.data.GoogleSession
import java.io.InputStream
import java.util.concurrent.TimeUnit

class PublishException(message: String) : Exception(message)

/**
 * Upload real de video para o YouTube via Data API v3 (resumable upload).
 *
 * Fluxo oficial:
 *   1. POST /upload/youtube/v3/videos?uploadType=resumable  -> Location (session URL)
 *   2. PUT  <session URL>  com os bytes do video            -> video resource (id)
 *
 * O video e lido em streaming do `content://` (nao carrega na RAM).
 */
class YouTubeUploader(
    private val context: Context,
    private val session: GoogleSession,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * Publica um video. Devolve o videoId do YouTube.
     * `onProgress` recebe 0..100.
     */
    suspend fun upload(
        videoUri: String,
        title: String,
        description: String,
        privacy: String,
        categoryId: String,
        onProgress: (Int) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val uri = Uri.parse(videoUri)
        val size = contentSize(uri)
        if (size <= 0L) throw PublishException("Nao foi possivel ler o video selecionado.")

        val metadata = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("title", title)
                put("description", description)
                put("categoryId", categoryId)
            })
            put("status", JSONObject().apply {
                put("privacyStatus", privacy)
                put("selfDeclaredMadeForKids", false)
            })
        }.toString()

        // 1. Inicia a sessao resumable
        val initReq = Request.Builder()
            .url("${GoogleAuth.UPLOAD_API}?uploadType=resumable&part=snippet,status")
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("X-Upload-Content-Length", size.toString())
            .header("X-Upload-Content-Type", "video/*")
            .post(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val sessionUrl = try {
            client.newCall(initReq).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw PublishException(GoogleAuth.parseError(text, res.code))
                }
                res.header("Location")
                    ?: throw PublishException("O YouTube nao devolveu a URL de upload.")
            }
        } catch (e: PublishException) {
            throw e
        } catch (e: Exception) {
            throw PublishException("Falha de conexao ao iniciar o upload (${e.javaClass.simpleName}).")
        }

        // 2. Envia os bytes
        val body = ProgressRequestBody(uri, size) { pct -> onProgress(pct) }
        val putReq = Request.Builder()
            .url(sessionUrl)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "video/*")
            .put(body)
            .build()

        try {
            client.newCall(putReq).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw PublishException(GoogleAuth.parseError(text, res.code))
                }
                val json = JSONObject(text)
                val id = json.optString("id")
                if (id.isBlank()) throw PublishException("O YouTube nao devolveu o ID do video.")
                onProgress(100)
                id
            }
        } catch (e: PublishException) {
            throw e
        } catch (e: Exception) {
            throw PublishException("Falha de conexao durante o envio (${e.javaClass.simpleName}).")
        }
    }

    private fun contentSize(uri: Uri): Long {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    /** RequestBody que le o `content://` em streaming e reporta progresso. */
    private inner class ProgressRequestBody(
        private val uri: Uri,
        private val length: Long,
        private val onProgress: (Int) -> Unit,
    ) : RequestBody() {
        override fun contentType() = "video/*".toMediaType()
        override fun contentLength(): Long = length

        override fun writeTo(sink: BufferedSink) {
            val input: InputStream = context.contentResolver.openInputStream(uri)
                ?: throw PublishException("Nao foi possivel abrir o video.")
            input.use { stream ->
                val buf = ByteArray(256 * 1024)
                var sent = 0L
                var lastPct = -1
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    sink.write(buf, 0, n)
                    sent += n
                    val pct = ((sent * 100) / length).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
                sink.flush()
            }
        }
    }
}
