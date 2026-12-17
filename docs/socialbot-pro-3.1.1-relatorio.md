# Social Bot PRO 3.1.1 — auditoria da integração oficial Meta/Instagram

Data: 2026-12-17 · Branch: `main` · Produção: https://movieflix.velixir.run

## 1. Estado inicial (auditado)

- Commit base `4ad037a` (APK 3.1.0, versionCode 16). Integração Meta em
  `server/lib/socialbot-meta.js`, `server/routes/socialbot-meta.js`,
  `SocialBotMetaApi.kt`, `MetaIntegrationScreen.kt`.
- Produção responde: `/api/socialbot/instagram/config` → `configured:true`,
  `appId:1646084620598586`, `hasAppSecret:true`, `hasWebhookVerifyToken:true`,
  `graphVersion:v21.0`.
- Webhook GET em produção: token errado → **403** (rota ativa e comparando).
  O "Invalid verification token" da Meta é o valor cadastrado no painel Meta
  diferente de `META_WEBHOOK_VERIFY_TOKEN` do servidor — configuração externa.
- Testes existentes: `test-socialbot-meta.mjs` 23/23, `test-socialbot-meta-routes.mjs` 11/11,
  `test-socialbot-api.mjs` 30/30, `test-socialbot-login.mjs` 10/10.

## 2. Problemas encontrados e corrigidos

| # | Problema | Correção |
|---|---|---|
| 1 | Graph API fixa em **v21.0**, que a Meta remove em 21/01/2027; versão expirada cai silenciosamente na mais antiga suportada | `DEFAULT_GRAPH_VERSION = 'v24.0'` em `socialbot-meta.js` e `socialbot-graph.js`; continua sobrescrevível por `META_GRAPH_VERSION` |
| 2 | Insights chamados com permissão `instagram_basic`; a Meta exige `instagram_manage_insights` | Escopo `instagram_manage_insights` adicionado a `SOCIALBOT_SCOPES` e `PERMISSION_FEATURES`; rotas `/meta/insights/*` passam a exigir essa permissão |
| 3 | Conta do Instagram era global: qualquer usuário do Social Bot via/desconectava a conta de outro | `owner` gravado no connect; `activeAccount(data, owner)` filtra por usuário (contas antigas sem `owner` seguem visíveis); disconnect remove só a conta do próprio usuário |
| 4 | Webhook POST só processava eventos da conta mais recente | Procura a conta pelo `entry.id` entre todas as contas conectadas |
| 5 | Callback de erro não devolvia o app ao Android (só mostrava HTML) | Página de erro também redireciona para `run.velixir.socialbotpro://oauth?error=…`; o app já trata `error` |
| 6 | App não reconsultava a conta ao voltar do navegador | `MainActivity.onResume()` chama `vm.refreshAccount()` |
| 7 | User-Agent da WebView preso em 3.0.2 | Atualizado para 3.1.1; versão 3.1.1 / versionCode 17 |

## 3. Testes executados

- `test-socialbot-meta.mjs` — 23/23
- `test-socialbot-meta-routes.mjs` — **14/14** (3 novos: versão da Graph API,
  escopo de insights, isolamento de conta entre usuários)
- `test-socialbot-api.mjs` — 30/30
- `test-socialbot-login.mjs` — 10/10
- `test-socialbot-ui-fixes.mjs` — 7/7
- `tsc --noEmit` — limpo; `npm run build` — concluído
- `test-socialbot-auto-login.mjs` — 4/8 **já falhava antes desta rodada**
  (teste procura `ensureInstagramConnected()` no login, removido em versão
  anterior); não alterado por não pertencer à integração Meta.

## 4. Pendências externas (não verificáveis daqui)

1. **Verify Token**: cadastrar no Meta Developers → Webhooks → Instagram o
   mesmo valor de `META_WEBHOOK_VERIFY_TOKEN` do servidor. É a causa do
   "Invalid verification token".
2. **App Review / Advanced Access** para `instagram_manage_insights`,
   `instagram_manage_comments`, `instagram_content_publish`,
   `instagram_manage_messages` fora de contas testadoras.
3. **Modo do app** (Desenvolvimento/Live) e papel de testadora da conta.
4. **Teste real com a Meta** (login → token → conta) não executado: exige
   conta autorizada e aprovação; não há credencial no ambiente.
5. **APK 3.1.1**: compilado pelo workflow `Build Social Bot PRO` no push.

## 5. Classificação do login

**2. CÓDIGO CORRIGIDO, MAS DEPENDENTE DE APROVAÇÃO OU CONFIGURAÇÃO DA META.**
