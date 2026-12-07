package run.velixir.igpublisher.publish

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import run.velixir.igpublisher.data.IgSession
import run.velixir.igpublisher.data.PublishQuota
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * ── CLIENTE DA API OFICIAL DE PUBLICAÇÃO DO INSTAGRAM ────────────────────────
 *
 * Publica UM Reel. A fila (PublishQueue) chama isto item por item.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O FLUXO OFICIAL — três passos, e nenhum deles é opcional
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   1. CRIAR O CONTAINER
 *      POST /{ig-user-id}/media
 *        media_type=REELS
 *        upload_type=resumable
 *        caption=<legenda>
 *      → devolve { id, uri }
 *
 *   2. ENVIAR OS BYTES
 *      POST {uri}   (rupload.facebook.com/ig-api-upload/...)
 *        Authorization: OAuth <token>
 *        offset: 0
 *        file_size: <bytes>
 *        corpo: o vídeo
 *
 *   3. ESPERAR O PROCESSAMENTO E PUBLICAR
 *      GET  /{container-id}?fields=status_code   → até FINISHED
 *      POST /{ig-user-id}/media_publish
 *        creation_id=<container-id>
 *      → devolve { id }  ← o media_id do post
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE O UPLOAD É "RESUMÍVEL" E NÃO `video_url`
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O caminho mais simples da API é passar `video_url` — mas ele exige que o
 * vídeo esteja num servidor PÚBLICO que o Meta consiga baixar. O app publica
 * vídeos da GALERIA DO CELULAR: não há URL pública, e subir para um servidor
 * nosso só para isso seria criar infraestrutura e expor o conteúdo.
 *
 * O upload resumível manda os bytes direto do aparelho para o Meta. É o fluxo
 * documentado para exatamente este caso.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE ESTE ARQUIVO NÃO FAZ — E NÃO PODE FAZER
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   • Não contorna DRM, paywall nem limite de publicação.
 *   • Não usa conta pessoal: a API de conteúdo exige conta PROFISSIONAL
 *     (Business ou Creator). O app avisa isso no login.
 *   • Não inventa token: sem OAuth concluído, não publica.
 *   • Não promete que o post saiu antes de `media_publish` devolver um id.
 */
class InstagramPublisher(
    private val context: Context,
    private val session: IgSession,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        // Upload de vídeo grande em rede móvel: o write timeout precisa ser
        // generoso, senão um Reel de 60 s falha no meio do envio.
        .writeTimeout(10, TimeUnit.MINUTES)
        .readTimeout(2, TimeUnit.MINUTES)
        .build()

    private val graphBase = "https://graph.facebook.com/v21.0"

    /**
     * Publica um vídeo e devolve o `media_id`.
     *
     * `onProgress` recebe 0..100 durante o envio dos bytes. Lança
     * [PublishException] com mensagem legível em qualquer falha — a fila grava
     * essa mensagem no item e segue para o próximo.
     */
    suspend fun publishReel(
        videoUri: String,
        caption: String,
        onProgress: (Int) -> Unit,
    ): PublishResult = withContext(Dispatchers.IO) {
        val size = contentSize(videoUri)
        if (size <= 0L) throw PublishException("Não foi possível ler o vídeo da galeria.")

        // ── 1. Container ────────────────────────────────────────────────────
        val container = createContainer(caption)
        val containerId = container.optString("id")
        val uploadUri = container.optString("uri")
        if (containerId.isBlank() || uploadUri.isBlank()) {
            throw PublishException("O Instagram não devolveu o container de upload.")
        }

        // ── 2. Bytes ────────────────────────────────────────────────────────
        uploadBytes(uploadUri, videoUri, size, onProgress)

        // ── 3. Processamento + publicação ───────────────────────────────────
        waitForProcessing(containerId)
        val mediaId = publishContainer(containerId)

        /*
          O permalink é buscado DEPOIS de publicar e é opcional: se a consulta
          falhar, o post já saiu e não faz sentido marcar como erro. Devolver
          `null` aqui só significa "não consegui o endereço", nunca "não publiquei".
        */
        PublishResult(mediaId = mediaId, permalink = fetchPermalink(mediaId))
    }

    /**
     * Consulta a cota real de publicação da conta.
     *
     * `GET /{ig-user-id}/content_publishing_limit` devolve, na janela móvel de
     * 24 h, quantos posts já foram usados e qual o teto. É a única forma
     * honesta de saber quanto ainda cabe — o limite varia por conta.
     *
     * Se a consulta falhar, devolvemos `null` em vez de inventar um número: a
     * fila então tenta publicar e trata o 429 quando (e se) ele vier.
     */
    suspend fun fetchQuota(): PublishQuota? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(
                    "$graphBase/${session.igUserId}/content_publishing_limit" +
                        "?fields=quota_usage,config&access_token=${session.accessToken}",
                )
                .get()
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val text = res.body?.string().orEmpty()
                val data = JSONObject(text).optJSONArray("data") ?: return@withContext null
                if (data.length() == 0) return@withContext null
                val first = data.optJSONObject(0) ?: return@withContext null
                val used = first.optInt("quota_usage", -1)
                val total = first.optJSONObject("config")?.optInt("quota_total", -1) ?: -1
                if (used < 0 || total <= 0) return@withContext null
                PublishQuota(used = used, total = total)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Endereço público do post. Falha silenciosa: o post já foi publicado. */
    private fun fetchPermalink(mediaId: String): String? = try {
        val req = Request.Builder()
            .url("$graphBase/$mediaId?fields=permalink&access_token=${session.accessToken}")
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            JSONObject(res.body?.string().orEmpty()).optString("permalink").ifBlank { null }
        }
    } catch (_: Exception) {
        null
    }

    private fun createContainer(caption: String): JSONObject {
        val body = okhttp3.FormBody.Builder()
            .add("media_type", "REELS")
            .add("upload_type", "resumable")
            .add("caption", caption)
            .add("share_to_feed", "true")
            .add("access_token", session.accessToken)
            .build()

        val req = Request.Builder()
            .url("$graphBase/${session.igUserId}/media")
            .post(body)
            .build()

        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw PublishException(explain(text, res.code, "criar o container"))
            return JSONObject(text)
        }
    }

    /**
     * Envia os bytes em STREAMING.
     *
     * `RequestBody` customizado: o OkHttp lê o `content://` em blocos de 64 KB
     * e escreve direto no socket. Carregar um vídeo de 200 MB em memória
     * derrubaria o app num celular comum — por isso não usamos `toByteArray()`.
     */
    private fun uploadBytes(
        uploadUri: String,
        videoUri: String,
        size: Long,
        onProgress: (Int) -> Unit,
    ) {
        val body = object : RequestBody() {
            override fun contentType() = "video/mp4".toMediaType()
            override fun contentLength() = size

            override fun writeTo(sink: BufferedSink) {
                val input = context.contentResolver.openInputStream(Uri.parse(videoUri))
                    ?: throw PublishException("Não foi possível abrir o vídeo.")
                input.use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    var lastPct = -1
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        sent += read
                        val pct = ((sent * 100) / size).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }

        val req = Request.Builder()
            .url(uploadUri)
            .header("Authorization", "OAuth ${session.accessToken}")
            .header("offset", "0")
            .header("file_size", size.toString())
            .post(body)
            .build()

        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw PublishException(explain(text, res.code, "enviar o vídeo"))
        }
    }

    /**
     * Espera o Instagram terminar de processar.
     *
     * `status_code` passa por IN_PROGRESS até FINISHED. Se virar ERROR, o
     * motivo vem em `status` — devolvemos isso em vez de um "falhou" genérico.
     *
     * Limite de ~5 minutos: um Reel curto processa em segundos; se passar
     * disso, algo está errado e é melhor falhar com mensagem do que travar a
     * fila para sempre.
     */
    private suspend fun waitForProcessing(containerId: String) {
        val deadline = System.currentTimeMillis() + 5 * 60_000
        while (System.currentTimeMillis() < deadline) {
            val req = Request.Builder()
                .url("$graphBase/$containerId?fields=status_code,status&access_token=${session.accessToken}")
                .get()
                .build()

            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw PublishException(explain(text, res.code, "consultar o processamento"))
                val json = JSONObject(text)
                when (json.optString("status_code")) {
                    "FINISHED" -> return
                    "ERROR", "EXPIRED" -> {
                        val detail = json.optString("status").ifBlank { "o Instagram recusou o vídeo" }
                        throw PublishException("Processamento falhou: $detail")
                    }
                    else -> Unit // IN_PROGRESS
                }
            }
            delay(3_000)
        }
        throw PublishException("O Instagram não terminou de processar o vídeo em 5 minutos.")
    }

    private fun publishContainer(containerId: String): String {
        val body = okhttp3.FormBody.Builder()
            .add("creation_id", containerId)
            .add("access_token", session.accessToken)
            .build()

        val req = Request.Builder()
            .url("$graphBase/${session.igUserId}/media_publish")
            .post(body)
            .build()

        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw PublishException(explain(text, res.code, "publicar"))
            val id = JSONObject(text).optString("id")
            if (id.isBlank()) throw PublishException("O Instagram não devolveu o id do post publicado.")
            return id
        }
    }

    private fun contentSize(uri: String): Long = try {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { it.length } ?: 0L
    } catch (_: IOException) {
        0L
    }

    /**
     * Traduz o erro da API para algo que a usuária entenda.
     *
     * A API devolve `{"error":{"message":"...","code":N,"error_subcode":M}}`.
     * Mostrar o JSON cru não ajuda; mostrar "erro 400" também não. Extraímos a
     * mensagem e, quando o código é conhecido, dizemos o que fazer.
     */
    private fun explain(raw: String, httpCode: Int, action: String): String {
        val msg = try {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }
        val base = msg.ifBlank { "HTTP $httpCode" }
        return when {
            httpCode == 401 -> "Sessão do Instagram expirada. Saia e entre de novo."
            httpCode == 403 -> "A conta não tem permissão para publicar. Use uma conta profissional (Business ou Creator)."
            httpCode == 429 -> "Limite de publicações do Instagram atingido. Tente mais tarde."
            else -> "Falha ao $action: $base"
        }
    }
}

/** Erro de publicação com mensagem já pronta para a tela. */
class PublishException(message: String) : Exception(message)

/**
 * O que uma publicação bem-sucedida devolve.
 *
 * `mediaId` é a prova de que o Instagram aceitou o post — é o que a fila grava
 * e o que o relatório mostra. `permalink` é conveniência para conferir.
 */
data class PublishResult(
    val mediaId: String,
    val permalink: String? = null,
)
