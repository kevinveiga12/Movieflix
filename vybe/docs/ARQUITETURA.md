# VYBE — Arquitetura

## Visão geral
- **Backend:** Node.js 20 + Express 4 + SQLite (better-sqlite3, WAL). API REST em `/api`.
- **Frontend:** React 18 + Vite, SPA mobile-first, tema claro/escuro persistido.
- **Android:** Kotlin, WebView híbrido com splash, ícone adaptativo, tratamento de erro offline.
- **CI:** GitHub Actions — testes do backend + build web; build do APK e Release.

## Modelo de dados (SQLite)
`users`, `sessions`, `email_tokens`, `phone_codes`, `likes`, `matches`, `blocks`, `conversations`, `messages`, `groups`, `group_members`, `events`, `event_attendees`, `posts`, `post_likes`, `reports`, `notifications`, `admin_logs`, `subscriptions`.

## Separação Teen/Adult (defesa em profundidade)
1. **Cadastro:** `ageFromBirthDate()` calcula a idade; `environmentForAge()` define `teen` (14–17) ou `adult` (18+). Menores de 14 são recusados.
2. **Sessão:** o JWT carrega `env`, mas toda rota relê o usuário do banco e usa `req.user.environment`.
3. **Descoberta:** `WHERE environment = ?` sempre.
4. **Likes/Matches:** `sameEnvironment()` obrigatório; erro 403 caso contrário.
5. **Chat:** conversa só é criada entre usuários do mesmo ambiente e após match; envio e leitura revalidam o ambiente do outro participante.
6. **Grupos/Eventos/Feed:** filtrados por `environment`; entrar em grupo/evento de outro ambiente retorna 403.
7. **Radar:** exclusivo Adult; Teen recebe 403 e não pode gravar lat/lng (PATCH /me retorna 403).
8. **Localização:** distância arredondada para km e mínimo de 1 km; nunca coordenadas exatas.

## Autenticação
- E-mail/senha com bcrypt (10 rounds), JWT HS256 com `jti` único, sessões revogáveis no banco.
- Recuperação de senha: token aleatório de 32 bytes, hash SHA-256 no banco, expira em 1h, invalida todas as sessões.
- Verificação de e-mail: token de 24h.
- Google: validação do ID token via `oauth2.googleapis.com/tokeninfo` (requer `GOOGLE_CLIENT_ID`).
- Telefone: códigos com hash, expiração de 5 min, limite de 3 envios/10 min e 5 tentativas (requer `SMS_PROVIDER_URL`; nunca simula envio).

## Segurança
- Senhas nunca em texto puro; tokens de sessão apenas como hash.
- Rate limit de likes (50/dia no gratuito), códigos SMS.
- Admin: papel no banco, bootstrap protegido por token, log de ações em `admin_logs`.
- CORS habilitado; validação server-side em todas as rotas.
