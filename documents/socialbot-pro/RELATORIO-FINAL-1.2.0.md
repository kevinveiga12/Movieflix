# MovieFlix Social Bot PRO — Relatório final 1.2.0

Data: 2026-12-16 · Branch: `main` · Produção: https://movieflix.velixir.run

## 1. O que já estava pronto e foi preservado

- Login próprio do Social Bot (`/api/socialbot/login`, `/me`, `/logout`), sessões e hash scrypt.
- OAuth oficial da Meta com callback HTTPS `/api/instagram/callback`, ticket de uso único e deep link `run.velixir.socialbotpro://oauth`.
- API de dados: conta, posts, automações, filas (até 50 mídias), agendamentos, histórico.
- App Android (Room, WorkManager, telas, importação de seguidores) e APK 1.1.0 publicado no painel.
- Nada do site público, mobile, TV, player, catálogo, pagamentos ou assinaturas foi alterado.

## 2. O que foi corrigido

| Item | Antes | Depois |
|---|---|---|
| Verificação do webhook (GET) | Não existia — só o POST estava montado | `GET /api/socialbot/webhook/instagram` público, valida `hub.mode`, compara `hub.verify_token` em tempo constante (SHA-256 + `timingSafeEqual`), devolve o challenge em `text/plain`; 403 para token errado; 503 se `META_WEBHOOK_VERIFY_TOKEN` faltar |
| Validação do POST | Só HMAC | HMAC sobre `req.rawBody` + `object === "instagram"` + `entry.id` precisa ser a conta conectada; eventos de outras contas ignorados |
| Deduplicação | Checagem fora do `mutate` — dois webhooks simultâneos podiam passar | Reserva atômica dentro de um único `mutate` (serializado); estado `PROCESSING` / `REPLIED` / `FAILED` / `IGNORED` |
| Inscrição de comentários | `subscribeComments` existia mas nunca era chamada | Chamada no `/instagram/connect`; `webhookSubscribed: true` só quando a Graph API confirma; motivo da falha guardado; rota `POST /instagram/subscribe` para nova tentativa |
| Permissões | Faltava `instagram_manage_comments` | Adicionada a `REQUIRED_SCOPES` |

## 3. Testes executados

| Suíte | Resultado |
|---|---|
| `scripts/test-socialbot-api.mjs` | **20 aprovados, 0 reprovados** (5 novos: GET challenge 200, token errado 403, variável ausente 503, object inválido ignorado, duplicado concorrente processado uma vez) |
| `scripts/test-socialbot-login.mjs` | 10 / 0 |
| `scripts/test-socialbot-ui-fixes.mjs` | 7 / 0 |
| `scripts/test-socialbot-download-access.mjs` | 12 / 0 |
| `scripts/socialbot-selftest.mjs` | ok |
| `tsc --noEmit` | limpo |
| `npm run build` | concluído |

## 4. Commits

- `f12c62d` — fix(socialbot): webhook GET de verificação, HMAC/objeto/conta, deduplicação atômica e inscrição de comentários
- `a6832ca` — chore(socialbot): versão 1.2.0 (versionCode 3)
- `23cd4c0` — chore(apk): publica o Social Bot PRO 2026-12-16T00:27Z (gerado pelo workflow)

## 5. APK

- Nome: MovieFlix Social Bot PRO
- Package: `run.velixir.socialbotpro`
- Versão: **1.2.0** · versionCode **3**
- Arquivo: `storage/apps/socialbot-pro.apk`
- SHA-256: `8db2ce873254726c07e1f21898a4055e604a71991e462f80f783b36976d241dc`
- Build: GitHub Actions "Build Social Bot PRO" run `49683054370` — **success**
- Download: rota autenticada `/api/admin/apps/socialbot/download` (requireAdmin)

## 6. Produção

- `/api/health` → 200
- `GET /api/socialbot/webhook/instagram` → **503** `{"error":"Webhook não configurado (META_WEBHOOK_VERIFY_TOKEN ausente)."}` — a rota está montada e pública; falta a variável.
- `POST /api/socialbot/webhook/instagram` sem assinatura → 401

## 7. Pendências que dependem do proprietário

1. Cadastrar `META_WEBHOOK_VERIFY_TOKEN` no Velixir com o mesmo valor do Verify Token do Meta Developers (Webhooks → Instagram). Sem isso o GET responde 503 e a Meta não conclui a verificação.
2. No Meta Developers, assinar o campo `comments` para a conta profissional e confirmar que `instagram_manage_comments` está concedida (e aprovada para produção, se o app estiver fora do modo de desenvolvimento).
3. Testar com uma conta real: conectar, confirmar `webhookSubscribed: true`, comentar e ver a resposta automática.

## 8. O que não pôde ser verificado

- Chamadas reais à Graph API (sem token de conta real neste ambiente).
- Eventos reais enviados pela Meta.
- Instalação do APK em aparelho físico.
