# Social Bot PRO 1.2.2 — Integração com a nova conta Meta Developers

Data: 2026-12-17 · Branch: `main` · Produção: https://movieflix.velixir.run

## A. O que já estava funcionando (preservado)

- OAuth com callback HTTPS `https://movieflix.velixir.run/api/instagram/callback` e deep link `run.velixir.socialbotpro://oauth` (corrigido na 1.2.1).
- Webhook `GET/POST /api/socialbot/webhook/instagram`: verificação por `hub.verify_token` em tempo constante, HMAC-SHA256 sobre o corpo original, validação de `object === "instagram"` e do `entry.id` da conta conectada.
- Inscrição de comentários via `POST /{ig-user-id}/subscribed_apps` (`subscribed_fields=comments`), com `webhookSubscribed: true` só quando a Graph API confirma.
- Login próprio do Social Bot, fila de até 50 mídias, agendamentos, histórico, token cifrado em repouso (AES-256-GCM).
- APK 1.2.1 (versionCode 4) publicado em `storage/apps/socialbot-pro.apk`.

## B. O que foi corrigido nesta rodada

| Problema | Correção |
|---|---|
| `startTime`, `endTime`, `daysOfWeek`, `maxTasks` e `intervalSeconds` eram salvos mas nunca aplicados | `isWithinScheduleWindow()` em `socialbot-data.js`; o webhook só dispara dentro da janela, do dia permitido, respeitando limite diário e intervalo mínimo. Fuso `America/Sao_Paulo` via `Intl` (sem offset fixo). Janela que cruza a meia-noite é aceita. |
| Comentário do próprio perfil podia receber resposta automática | Comparação `from.username` com a conta conectada; ignorado. |
| Evento com falha ficava definitivamente bloqueado | Evento `FAILED` pode ser reprocessado até 3 tentativas (a Meta reenvia o webhook). |
| Evento `messages` era descartado em silêncio | Registrado no histórico como `UNSUPPORTED` — a API oficial de comentários não entrega mensagens diretas por este webhook. |

Arquivos alterados: `server/lib/socialbot-data.js`, `server/routes/socialbot-api.js`, `scripts/test-socialbot-api.mjs`.

## C. App ID antigo

O valor antigo aparece **apenas em documentos `.md`** (histórico). Nenhum arquivo de código, configuração, teste ou APK contém o App ID fixo: tudo é lido de `META_APP_ID` / `META_APP_SECRET` / `PUBLIC_BASE_URL` via `instagramConfig()`.

**Estado real da produção (verificado em 2026-12-17):** `GET /api/instagram/config` ainda devolve `appId: 1646084620598586` — o Velixir continua com o App ID antigo. Trocar as variáveis no Velixir é o que muda isso; não há alteração de código necessária.

## D. Permissões

`REQUIRED_SCOPES` em `server/lib/instagram.js`:

| Escopo | Para quê | Situação |
|---|---|---|
| `instagram_basic` | perfil, mídias | solicitado |
| `instagram_content_publish` | publicar Reels | solicitado |
| `instagram_manage_comments` | ler/responder comentários, assinar webhook | solicitado |
| `pages_show_list` | listar Páginas vinculadas | solicitado |
| `pages_read_engagement` | ler engajamento da Página | solicitado |
| `business_management` | contas Business | solicitado |

Nenhuma permissão foi declarada aprovada. Para uso com contas que não são testadoras do app, `instagram_content_publish` e `instagram_manage_comments` exigem Advanced Access (App Review). Em modo de desenvolvimento, funcionam para contas com papel de testador no app.

## E. Funcionalidades — classificação

| Funcionalidade | Classificação |
|---|---|
| Login próprio | IMPLEMENTADO · TESTADO AUTOMATICAMENTE |
| OAuth (start/callback/handoff, state, CSRF) | IMPLEMENTADO · TESTADO AUTOMATICAMENTE · BLOQUEADO POR CONFIGURAÇÃO EXTERNA (credenciais novas) |
| Webhook GET/POST, HMAC, deduplicação | IMPLEMENTADO · TESTADO AUTOMATICAMENTE |
| Automações: palavra-chave, janela, dias, limite, intervalo | IMPLEMENTADO · TESTADO AUTOMATICAMENTE |
| Resposta pública a comentário | IMPLEMENTADO · TESTADO AUTOMATICAMENTE (mock) · não testado com conta real |
| Resposta privada | IMPLEMENTADO · depende de permissão/janela da Meta |
| Fila de publicação (50 mídias), agendamentos, histórico | IMPLEMENTADO · TESTADO AUTOMATICAMENTE |
| Mensagens diretas automáticas | NÃO SUPORTADO pela API oficial usada — registrado como `UNSUPPORTED` |
| Seguidores / seguir / curtir | NÃO SUPORTADO pela API oficial — app oferece importação e ação manual |

## F. Testes executados (2026-12-17)

| Suíte | Resultado |
|---|---|
| `scripts/test-socialbot-api.mjs` | **30 aprovados, 0 reprovados** (10 novos) |
| `scripts/test-socialbot-login.mjs` | 10 passaram, 0 falharam |
| `scripts/test-instagram-oauth.mjs` | 40 passou, 0 falhou |
| `scripts/test-socialbot-ui-fixes.mjs` | 7 passaram, 0 falharam |
| `scripts/socialbot-selftest.mjs` | ok |

## G. Deploy

Alterações de backend ainda **não publicadas** — dependem do push/commit desta rodada e do deploy do Velixir. Produção verificada antes das alterações: `/api/health` 200, `/api/instagram/config` 200, webhook GET com token errado 403.

## H. APK

**Não precisa de atualização.** Nenhuma alteração no app Android nesta rodada. Permanece 1.2.1 / versionCode 4.

## I. Pendências do proprietário (em ordem)

1. **Velixir → variáveis de ambiente** (nunca envie segredos por chat):
   - `META_APP_ID` = App ID do novo app
   - `META_APP_SECRET` = App Secret do novo app
   - `META_WEBHOOK_VERIFY_TOKEN` = mesmo valor do Verify Token do Meta Developers
   - `PUBLIC_BASE_URL` = `https://movieflix.velixir.run`
2. **Meta Developers → novo app → Login do Instagram para Empresas**: cadastrar a URI de redirecionamento `https://movieflix.velixir.run/api/instagram/callback`.
3. **Meta Developers → Webhooks → Instagram**: URL `https://movieflix.velixir.run/api/socialbot/webhook/instagram`, Verify Token igual ao do Velixir, assinar o campo `comments`.
4. **Meta Developers → permissões**: solicitar os 6 escopos acima; para produção, pedir Advanced Access de `instagram_content_publish` e `instagram_manage_comments`.
5. **Conta Instagram**: precisa ser Business/Creator vinculada a uma Página do Facebook; adicionar a conta como testadora enquanto o app estiver em modo de desenvolvimento.
6. **Confirmar**: `GET /api/instagram/config` deve devolver o novo `appId`; conectar pelo app (Perfil → Conectar Instagram) e confirmar `webhookSubscribed: true`; comentar com a palavra-chave e ver a resposta.

## J. Próximo passo exato

Cadastrar as 4 variáveis no Velixir com as credenciais do novo app e, em seguida, abrir o app → Perfil → Conectar Instagram.
