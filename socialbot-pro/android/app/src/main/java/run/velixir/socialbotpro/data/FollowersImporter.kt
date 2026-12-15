package run.velixir.socialbotpro.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * ── IMPORTAÇÃO DE SEGUIDORES ────────────────────────────────────────────────
 *
 * Aceita os formatos que o Instagram exporta:
 *
 *   • JSON  — `followers_1.json` / `followers.json`, com
 *             `[{"string_list_data":[{"value":"usuario", ...}]}]`
 *   • CSV   — uma coluna de usuários (com ou sem cabeçalho)
 *   • TXT   — um usuário por linha (com ou sem @)
 *
 * A importação NÃO significa autorização para mensagens automáticas: o contato
 * entra como "Novo contato" e só recebe mensagem se uma automação elegível o
 * selecionar e ele não estiver marcado como "Não contatar".
 *
 * Processa em lotes para suportar listas grandes (8.823 seguidores) sem
 * carregar tudo na memória de uma vez.
 */
object FollowersImporter {

    data class ImportResult(
        val total: Int,
        val inserted: Int,
        val duplicates: Int,
        val invalid: Int,
    )

    private const val BATCH = 500

    suspend fun import(context: Context, uri: Uri, sourceName: String): ImportResult =
        withContext(Dispatchers.IO) {
            val names = mutableListOf<String>()
            var invalid = 0

            context.contentResolver.openInputStream(uri)?.use { input ->
                val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                val text = reader.readText()
                val trimmed = text.trim()
                if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                    val parsed = parseJson(trimmed)
                    names.addAll(parsed.first)
                    invalid += parsed.second
                } else {
                    val parsed = parseLines(trimmed)
                    names.addAll(parsed.first)
                    invalid += parsed.second
                }
            } ?: return@withContext ImportResult(0, 0, 0, 0)

            val unique = names.map { it.trim().removePrefix("@").lowercase() }
                .filter { it.isNotEmpty() }
                .distinct()

            val dao = AppDatabase.get(context).contacts()
            val existing = dao.usernames().map { it.lowercase() }.toSet()

            var inserted = 0
            var duplicates = 0
            val now = System.currentTimeMillis()

            unique.chunked(BATCH).forEach { chunk ->
                val toInsert = mutableListOf<Contact>()
                chunk.forEach { username ->
                    if (existing.contains(username)) {
                        duplicates++
                    } else {
                        toInsert.add(
                            Contact(
                                username = username,
                                category = "Novo contato",
                                source = sourceName,
                                importedAt = now,
                                updatedAt = now,
                            ),
                        )
                    }
                }
                if (toInsert.isNotEmpty()) {
                    val ids = dao.insertAll(toInsert)
                    inserted += ids.count { it != -1L }
                    duplicates += ids.count { it == -1L }
                }
            }

            ImportResult(
                total = unique.size,
                inserted = inserted,
                duplicates = duplicates,
                invalid = invalid,
            )
        }

    /** JSON do Instagram: array de objetos com `string_list_data[].value`. */
    private fun parseJson(text: String): Pair<List<String>, Int> {
        val out = mutableListOf<String>()
        var invalid = 0
        try {
            val root = if (text.startsWith("{")) JSONObject(text) else null
            val arr: JSONArray = when {
                root != null -> root.optJSONArray("followers") ?: JSONArray()
                else -> JSONArray(text)
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val list = obj.optJSONArray("string_list_data")
                if (list != null) {
                    for (j in 0 until list.length()) {
                        val value = list.optJSONObject(j)?.optString("value")?.trim().orEmpty()
                        if (value.isNotEmpty()) out.add(value) else invalid++
                    }
                } else {
                    val value = obj.optString("username").ifBlank { obj.optString("value") }.trim()
                    if (value.isNotEmpty()) out.add(value) else invalid++
                }
            }
        } catch (_: Exception) {
            invalid++
        }
        return out to invalid
    }

    /** TXT/CSV: um usuário por linha; ignora cabeçalhos e linhas vazias. */
    private fun parseLines(text: String): Pair<List<String>, Int> {
        val out = mutableListOf<String>()
        var invalid = 0
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            val first = line.split(',', ';', '\t').firstOrNull()?.trim().orEmpty()
            val lower = first.lowercase()
            if (lower == "username" || lower == "usuario" || lower == "usuário" || lower == "user") {
                return@forEach
            }
            val cleaned = first.removePrefix("@").trim()
            if (cleaned.isNotEmpty() && cleaned.length <= 64) out.add(cleaned) else invalid++
        }
        return out to invalid
    }
}
