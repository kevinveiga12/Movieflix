package run.velixir.socialbotpro.local

/**
 * ── LÓGICA PURA DE PERFIL, SEGUIDORES, MENSAGENS E RELATÓRIOS ──────────────
 *
 * Kotlin puro (sem Android) para ser testado em JVM por
 * `scripts/test-socialbot-local.sh`. Tudo aqui trabalha apenas com os textos
 * VISÍVEIS da tela do Instagram ou com dados já gravados no Room do aparelho.
 * Nada é inventado: quando um número não aparece na tela, o resultado é null.
 */

data class ProfileSnapshot(
    val username: String? = null,
    val fullName: String? = null,
    val followers: Int? = null,
    val following: Int? = null,
    val posts: Int? = null,
    val bio: String? = null,
)

object ProfileParser {

    /** Converte "1.234", "1,2 mil", "12,5K", "3M" em inteiro. */
    fun parseCount(raw: String): Int? {
        val s = raw.trim().lowercase().replace("\u00a0", " ")
        if (s.isEmpty()) return null
        val m = Regex("^([0-9][0-9.,]*)\\s*(mil|k|m|mi|milh(?:ao|oes|ão|ões))?$").find(s) ?: return null
        val num = m.groupValues[1]
        val suffix = m.groupValues[2]
        val mult = when {
            suffix == "mil" || suffix == "k" -> 1_000.0
            suffix == "m" || suffix == "mi" || suffix.startsWith("milh") -> 1_000_000.0
            else -> 1.0
        }
        // "1.234" (milhar pt-BR) vs "1.2" (decimal en) vs "1,2" (decimal pt-BR)
        val normalized = when {
            num.contains(',') && num.contains('.') -> num.replace(".", "").replace(",", ".")
            num.contains(',') -> num.replace(",", ".")
            num.contains('.') -> {
                val parts = num.split('.')
                if (parts.last().length == 3 && parts.first().length <= 3) num.replace(".", "")
                else num
            }
            else -> num
        }
        val v = normalized.toDoubleOrNull() ?: return null
        return (v * mult).toLong().toInt()
    }

    private fun countAfterLabel(texts: List<String>, labels: List<String>): Int? {
        for (i in texts.indices) {
            val t = LocalText.norm(texts[i])
            if (labels.any { t == it || t.startsWith("$it ") || t.endsWith(" $it") }) {
                // O número pode estar no mesmo nó ("1.234 seguidores") ou no nó anterior.
                val inline = Regex("([0-9][0-9.,]*\\s*(?:mil|k|m)?)\\s*(" + labels.joinToString("|") { Regex.escape(it) } + ")")
                    .find(t)
                if (inline != null) parseCount(inline.groupValues[1])?.let { return it }
                if (i > 0) parseCount(texts[i - 1])?.let { return it }
            }
        }
        return null
    }

    /**
     * Extrai o perfil a partir dos textos visíveis da tela de perfil.
     * Retorna null nos campos que não aparecem — nunca chuta valores.
     */
    fun parse(texts: List<String>): ProfileSnapshot {
        val followers = countAfterLabel(texts, listOf("seguidores", "followers"))
        val following = countAfterLabel(texts, listOf("seguindo", "following"))
        val posts = countAfterLabel(texts, listOf("publicacoes", "publicações", "posts"))
        val username = texts.firstOrNull { it.startsWith("@") && it.length > 1 }
            ?.trim()?.removePrefix("@")?.takeIf { it.matches(Regex("[A-Za-z0-9._]+")) }
        val fullName = texts.firstOrNull { t ->
            val n = LocalText.norm(t)
            t.length in 2..60 && !t.startsWith("@") && !n.contains("seguidor") &&
                !n.contains("seguindo") && !n.contains("publicac") && !n.contains("editar perfil") &&
                !n.contains("compartilhar") && !n.contains("adicionar") && !n.contains("mensagem") &&
                !n.contains("seguir") && !n.contains("following") && !n.contains("followers") &&
                !n.contains("posts") && !n.contains("story") && !n.contains("reels") &&
                !n.contains("explorar") && !n.contains("pesquisar") && !n.contains("inicio") &&
                !n.contains("notificac") && !n.contains("configura")
        }
        val bio = texts.firstOrNull { t ->
            val n = LocalText.norm(t)
            t.length in 8..160 && !t.startsWith("@") &&
                !n.contains("seguidor") && !n.contains("seguindo") && !n.contains("publicac") &&
                !n.contains("editar perfil") && !n.contains("compartilhar") && !n.contains("adicionar") &&
                !n.contains("mensagem") && !n.contains("seguir") && !n.contains("following") &&
                !n.contains("followers") && !n.contains("posts") && !n.contains("story") &&
                !n.contains("reels") && !n.contains("explorar") && !n.contains("pesquisar") &&
                !n.contains("inicio") && !n.contains("notificac") && !n.contains("configura") &&
                !n.contains("curtir") && !n.contains("comentar") && !n.contains("compartilhar") &&
                t != fullName
        }
        return ProfileSnapshot(
            username = username,
            fullName = fullName,
            followers = followers,
            following = following,
            posts = posts,
            bio = bio,
        )
    }
}

object FollowerListParser {

    private val USERNAME = Regex("^@?([A-Za-z0-9._]{2,30})$")

    /** Extrai nomes de usuário plausíveis de uma lista de textos visíveis. */
    fun parse(texts: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (t in texts) {
            val s = t.trim()
            val m = USERNAME.matchEntire(s) ?: continue
            val u = m.groupValues[1].lowercase()
            if (u in RESERVED) continue
            if (u.all { it.isDigit() }) continue
            out.add(u)
        }
        return out.toList()
    }

    private val RESERVED = setOf(
        "seguir", "seguindo", "seguidores", "follow", "following", "followers",
        "mensagem", "message", "enviar", "send", "curtir", "like", "comentar",
        "comment", "compartilhar", "share", "salvar", "save", "mais", "more",
        "voltar", "back", "inicio", "home", "reels", "explorar", "explore",
        "pesquisar", "search", "perfil", "profile", "posts", "publicacoes",
        "story", "stories", "notificacoes", "notifications", "configuracoes",
        "settings", "editar", "edit", "remover", "remove", "bloquear", "block",
        "denunciar", "report", "ver", "see", "todos", "all", "eu", "me",
    )
}

data class FollowerDiff(
    val newFollowers: List<String>,
    val lostFollowers: List<String>,
    val notFollowingBack: List<String>,
    val mutual: List<String>,
)

object FollowerDiffCalculator {

    /** Compara a lista atual de seguidores com a anterior e com a de seguindo. */
    fun diff(
        previousFollowers: List<String>,
        currentFollowers: List<String>,
        following: List<String>,
    ): FollowerDiff {
        val prev = previousFollowers.map { it.lowercase() }.toSet()
        val cur = currentFollowers.map { it.lowercase() }.toSet()
        val fol = following.map { it.lowercase() }.toSet()
        return FollowerDiff(
            newFollowers = cur.filter { it !in prev }.sorted(),
            lostFollowers = prev.filter { it !in cur }.sorted(),
            notFollowingBack = cur.filter { it !in fol }.sorted(),
            mutual = cur.filter { it in fol }.sorted(),
        )
    }
}

object MessageTemplateRenderer {

    /**
     * Substitui variáveis {nome} e {usuario}. Sem valor disponível, remove a
     * variável em vez de inventar um nome.
     */
    fun render(template: String, displayName: String?, username: String?): String {
        var out = template
        val name = displayName?.trim().orEmpty()
        val user = username?.trim()?.removePrefix("@").orEmpty()
        out = out.replace("{nome}", name).replace("{name}", name)
        out = out.replace("{usuario}", user).replace("{username}", user)
        out = out.replace("{@usuario}", if (user.isEmpty()) "" else "@$user")
        return out.replace(Regex("[ ]{2,}"), " ").trim()
    }

    /** Lista as variáveis suportadas (para a interface). */
    val variables: List<String> = listOf("{nome}", "{usuario}", "{@usuario}")
}

data class ReportStats(
    val total: Int,
    val success: Int,
    val failures: Int,
    val successRate: Int,
    val byAction: Map<String, Int>,
)

object ReportCalculator {

    data class LogRow(val timestamp: Long, val action: String, val result: String)

    /** Estatísticas de um período [fromMs, toMs]. */
    fun stats(rows: List<LogRow>, fromMs: Long, toMs: Long): ReportStats {
        val inRange = rows.filter { it.timestamp in fromMs..toMs }
        val success = inRange.count { it.result == "SUCESSO" }
        val failures = inRange.count { it.result == "ERRO" || it.result == "FALHA" }
        val total = inRange.size
        val rate = if (total == 0) 0 else (success * 100) / total
        val byAction = inRange.groupingBy { it.action }.eachCount()
        return ReportStats(total, success, failures, rate, byAction)
    }

    /** Série diária (últimos N dias) de sucessos e falhas, para o gráfico. */
    fun dailySeries(rows: List<LogRow>, nowMs: Long, days: Int = 7): List<Pair<Long, ReportStats>> {
        val dayMs = 86_400_000L
        val out = ArrayList<Pair<Long, ReportStats>>()
        for (i in days - 1 downTo 0) {
            val end = nowMs - i * dayMs
            val start = end - dayMs + 1
            out.add(end to stats(rows, start, end))
        }
        return out
    }
}

object LocalLimitsPresets {
    val conservative = LocalLimits(minIntervalMs = 15_000L, maxPerHour = 10, maxPerDay = 40, pauseBetweenTasksMs = 8_000L)
    val standard = LocalLimits(minIntervalMs = 8_000L, maxPerHour = 20, maxPerDay = 60, pauseBetweenTasksMs = 5_000L)
    val relaxed = LocalLimits(minIntervalMs = 5_000L, maxPerHour = 30, maxPerDay = 100, pauseBetweenTasksMs = 3_000L)

    fun byName(name: String): LocalLimits = when (name) {
        "conservador" -> conservative
        "relaxado" -> relaxed
        else -> standard
    }
}
