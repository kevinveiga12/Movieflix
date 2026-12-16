# MovieFlix Social Bot PRO — 1.2.1

## 1. Auditoria

- Repositório `kevinveiga12/Movieflix`, branch `main`, HEAD anterior `7c6e496`.
- Backend: Express, rotas `/api/socialbot/*` (login próprio, conta, automações, filas, agendamentos, histórico, webhook) e `/api/instagram/*` (OAuth por callback HTTPS + ticket de uso único).
- App Android: `socialbot-pro/`, package `run.velixir.socialbotpro`, versão anterior 1.2.0 / versionCode 3.
- App ID antigo `1646084620598586` aparece **apenas em documentos `.md`** — o código lê tudo de `instagramConfig()` (variáveis `META_APP_ID`, `META_APP_SECRET`, `PUBLIC_BASE_URL`). Trocar de app no Meta não exige mudança de código.
- Webhook: `GET /api/socialbot/webhook/instagram` público (valida `hub.verify_token` em tempo constante, devolve o challenge; 403 token errado; 503 variável ausente). `POST` com HMAC-SHA256 sobre o corpo original, `object === "instagram"`, conta conectada, deduplicação atômica.
- Produção: `/api/instagram/config` → `configured:true`, `redirectUri: https://movieflix.velixir.run/api/instagram/callback`. `GET` do webhook → 503 (falta `META_WEBHOOK_VERIFY_TOKEN`).

## 2. Causa raiz encontrada

O callback OAuth devolvia **sempre** o deep link do Publicador de Reels:

```
run.velixir.igpublisher://oauth?ticket=…&state=…
```

O Social Bot PRO escuta `run.velixir.socialbotpro://oauth`. Resultado: o login concluía no servidor, mas o retorno nunca chegava ao app — nenhum app instalado escutava o esquema devolvido.

## 3. Correção

**Servidor** (`server/lib/instagram.js`, `server/routes/instagram.js`):
- `signState(appState, client)` — o `client` vai **dentro do payload assinado** (HMAC), então não pode ser trocado por quem forja a URL.
- `readState()` devolve `{ appState, client }`; payload antigo (só o appState) continua aceito.
- `CLIENT_DEEP_LINKS` + `deepLinkFor(client)` — allowlist: `igpublisher` → `run.velixir.igpublisher://oauth`, `socialbotpro` → `run.velixir.socialbotpro://oauth`; valor desconhecido cai no Publicador de Reels.
- `GET /api/instagram/authorize?state=…&client=socialbotpro` repassa o client ao state assinado.
- `callbackPage` usa `deepLinkFor(client)` e a mensagem certa por app.

**Android** (`socialbot-pro/`):
- `AppViewModel.startInstagramOAuth()` envia `client=socialbotpro` e gera o `state` com `SecureRandom` (24 bytes, base64url).
- `SocialBotAuth`: `newOAuthState()`, `savePendingOAuthState()`, `consumePendingOAuthState()` — o state é guardado no aparelho e conferido no retorno; divergente é descartado sem trocar o ticket.
- `MainActivity.handleOAuthIntent()` valida o state antes de chamar `/api/instagram/claim`.
- `build.gradle.kts`: versionCode 3 → **4**, versionName 1.2.0 → **1.2.1**.

**Testes** (`scripts/test-instagram-oauth.mjs`): 2 casos novos — allowlist de deep links e `client=socialbotpro` no app.

## 4. Testes

| Suíte | Resultado |
|---|---|
| `test-instagram-oauth.mjs` | **40 passou, 0 falhou** |
| `test-socialbot-api.mjs` | **20 aprovados, 0 reprovados** |
| `test-socialbot-login.mjs` | **10 passaram, 0 falharam** |
| `socialbot-selftest.mjs` | ok |
| `tsc --noEmit` | limpo |
| `npm run build` | concluído |

Não executados: teste real contra a Graph API da Meta (sem conta conectada / credenciais), instalação do APK em aparelho físico.

## 5. Commits

- `c683f87` — `fix(socialbot): deep link OAuth do Social Bot PRO + 1.2.1` (push em `main` confirmado).
- Build do APK: workflow `Build Social Bot PRO` disparado pelo push (run `49777445200`).

## 6. O que depende de você

1. **Cadastrar no Velixir** (nunca envie o secret por chat): `META_APP_ID`, `META_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, `PUBLIC_BASE_URL=https://movieflix.velixir.run`.
2. **No Meta Developers** (app novo): colar o callback `https://movieflix.velixir.run/api/instagram/callback` em Login do Facebook → URIs de redirecionamento; colar o webhook `https://movieflix.velixir.run/api/socialbot/webhook/instagram` e o mesmo Verify Token; assinar o campo `comments`; conceder `instagram_basic`, `instagram_content_publish`, `instagram_manage_comments`, `pages_show_list`, `pages_read_engagement`, `business_management`.
3. **Conectar a conta** no app (Perfil → Conectar Instagram) e autorizar todas as permissões.
4. **Confirmar**: `GET https://movieflix.velixir.run/api/instagram/config` deve devolver `configured:true` com o novo App ID; `GET` do webhook com o token certo deve devolver o challenge.
5. **APK**: baixar a versão 1.2.1 no painel administrativo (Admin → Aplicativos → Social Bot PRO) depois que o build do Actions terminar.

## 7. Deploy e APK (verificado)

- Deploy automático da Velixir no push de `c683f87`. Confirmado em produção:
  `GET /api/instagram/authorize?state=…&client=socialbotpro` → 302 para o diálogo Meta,
  com `state` assinado cujo payload decodifica para `{"s":"…","c":"socialbotpro"}`.
- `/api/health` → 200. `/api/instagram/callback?error=access_denied` → 400 com a página de retorno.
  `/api/instagram/authorize` sem state → 400.
- **APK 1.2.1** compilado pelo workflow `Build Social Bot PRO` (run `49778042755`, success),
  commit `3035e28`: version 1.2.1, versionCode 4, 4.351.031 bytes,
  SHA-256 `b2193f7aac9ca92fee04c31b3b3fe52d705c9d47ce40dd763e875339677a6f70`.
  Publicado em `storage/apps/socialbot-pro.apk`, manifesto e histórico atualizados
  (versões 1.2.1/4, 1.2.0/3, 1.1.0/2 preservadas).
- O primeiro run (`49777445200`) compilou o APK mas o push automático foi rejeitado
  porque o commit do relatório chegou antes; um re-disparo manual resolveu.
- Produção ainda responde `appId: 1646084620598586` (App ID antigo) — depende de
  cadastrar `META_APP_ID` do novo app no Velixir.
