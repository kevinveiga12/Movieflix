package run.velixir.igpublisher.gallery

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import run.velixir.igpublisher.data.VideoItem

/**
 * ── LEITURA DA GALERIA ───────────────────────────────────────────────────────
 *
 * Lista os vídeos do aparelho pelo MediaStore — a API oficial. Não varremos o
 * sistema de arquivos: no Android 10+ o acesso direto a caminho é bloqueado, e
 * o MediaStore é o que dá `content://` estável e permissão correta.
 *
 * ── POR QUE `content://` E NÃO CAMINHO ───────────────────────────────────────
 *
 * O app nunca copia o vídeo para o próprio diretório. Ele guarda o `content://`
 * e lê os bytes na hora do upload, em streaming. Copiar um Reel de 200 MB
 * encheria o armazenamento e dobraria o tempo de cada publicação.
 */
object GalleryReader {

    /**
     * Vídeos do aparelho, mais recentes primeiro.
     *
     * `limit` evita carregar milhares de itens de uma vez num aparelho com
     * galeria grande — a lista é paginada pela UI.
     */
    suspend fun listVideos(context: Context, limit: Int = 500): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }

            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DURATION,
            )

            val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"

            val out = ArrayList<VideoItem>()
            context.contentResolver.query(collection, projection, null, null, sort)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (cursor.moveToNext() && out.size < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    out.add(
                        VideoItem(
                            uri = uri.toString(),
                            displayName = cursor.getString(nameCol) ?: "vídeo",
                            sizeBytes = cursor.getLong(sizeCol),
                            durationMs = cursor.getLong(durCol),
                        ),
                    )
                }
            }
            out
        }
}
