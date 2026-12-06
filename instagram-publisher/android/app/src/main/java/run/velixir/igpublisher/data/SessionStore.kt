package run.velixir.igpublisher.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * ── PERSISTÊNCIA DA SESSÃO DO INSTAGRAM ──────────────────────────────────────
 *
 * O token de acesso é uma credencial: quem o tiver publica na conta. Por isso
 * ele NÃO vai para `SharedPreferences` comum (que fica em texto claro no
 * diretório do app, legível em aparelho com root).
 *
 * Usamos `EncryptedSharedPreferences` com uma chave do Android Keystore: o
 * arquivo em disco é cifrado com AES-256-GCM e a chave nunca sai do hardware
 * (quando há TEE/StrongBox). É a API oficial do AndroidX para exatamente isto.
 *
 * ── POR QUE NÃO HÁ FALLBACK PARA PREFERÊNCIA COMUM ───────────────────────────
 *
 * Se a criptografia falhar (aparelho sem Keystore funcional), gravar o token em
 * texto claro seria pior do que não gravar: o usuário logaria de novo a cada
 * uso, mas a credencial não ficaria exposta. Então a falha é silenciosa e a
 * sessão simplesmente não persiste — o app continua funcionando naquela sessão.
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "ig_session_encrypted",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        // Keystore indisponível: não persiste (ver comentário acima).
        null
    }

    fun load(): IgSession? {
        val p = prefs ?: return null
        val token = p.getString(KEY_TOKEN, null) ?: return null
        val igUserId = p.getString(KEY_IG_USER, null) ?: return null
        val username = p.getString(KEY_USERNAME, null) ?: ""
        val picture = p.getString(KEY_PICTURE, null)
        val expires = p.getLong(KEY_EXPIRES, 0L)
        val session = IgSession(token, igUserId, username, picture, expires)
        // Token vencido não serve para publicar: descarta em vez de deixar o
        // usuário descobrir com um 401 no meio de uma fila.
        if (session.isExpired()) {
            clear()
            return null
        }
        return session
    }

    fun save(session: IgSession) {
        val p = prefs ?: return
        p.edit()
            .putString(KEY_TOKEN, session.accessToken)
            .putString(KEY_IG_USER, session.igUserId)
            .putString(KEY_USERNAME, session.username)
            /*
              A foto é opcional: sem ela a tela desenha a inicial do usuário.
              Guardar separado do resto evita que uma sessão salva por uma
              versão anterior (sem este campo) quebre ao ser lida.
            */
            .putString(KEY_PICTURE, session.profilePictureUrl)
            .putLong(KEY_EXPIRES, session.expiresAtMs)
            .apply()
    }

    fun clear() {
        prefs?.edit()?.clear()?.apply()
    }

    private companion object {
        const val KEY_TOKEN = "access_token"
        const val KEY_IG_USER = "ig_user_id"
        const val KEY_USERNAME = "username"
        const val KEY_PICTURE = "profile_picture"
        const val KEY_EXPIRES = "expires_at"
    }
}
