# Social Bot PRO — Auditoria final (3.1.2)

Data: 2026-12-17 · Package `run.velixir.socialbotpro` · versionCode 18 · versionName 3.1.2

## 1. Estado inicial

- Commit base: `290ec9f` (APK 3.1.1 publicado), sobre `783a91d` (correções da rodada anterior).
- Backend em produção: `https://movieflix.velixir.run` — `/api/health` 200, `/api/socialbot/instagram/config` com `graphVersion: v24.0`, webhook com token errado devolve 403.
- Integração Meta do Social Bot PRO isolada em `/api/socialbot/instagram/*` e `/api/socialbot/meta/*`; OAuth do MovieFlix intacto.

## 2. Problemas encontrados e causas

| # | Problema | Causa | Severidade |
|---|---|---|---|
| 1 | Insights de conta e de mídia falhavam com erro da Meta | Métricas padrão `impressions` e `profile_views` foram descontinuadas pela Meta (erro em todas as versões desde 21/04/2025). A substituta é `views` | Alta — recurso quebrado |
| 2 | Erro de OAuth não tinha botão "Tentar novamente" | `OAuthErrorBanner` existia em `AppRoot.kt` mas nunca era chamado; `MetaIntegrationScreen` mostrava o erro sem ação | Média — usuário preso |
| 3 | Botão "Conectar Instagram" ficava desabilitado ("Abrindo…") se o usuário fechasse o navegador sem concluir | `_oauthInProgress` só era limpo no retorno do deep link ou em exceção ao abrir o navegador | Média — estado preso |
| 4 | `test-socialbot-auto-login.mjs` falhava 8/12 | Teste escrito para o fluxo 1.2.3 (auto-OAuth no login, rota `/api/instagram/authorize`), removido de propósito na 3.x (Instagram Local não usa OAuth da Meta) | Baixa — teste desatualizado |

## 3. Correções aplicadas

- `server/lib/socialbot-meta.js`: `DEFAULT_ACCOUNT_METRICS = 'reach,views'`, `DEFAULT_MEDIA_METRICS = 'reach,views,likes,comments,shares,saved'`; fallback automático para o padrão quando a Meta recusa uma métrica explícita (código 100).
- `socialbot-pro/.../ui/AppRoot.kt`: `OAuthErrorBanner` passa a ser renderizado no `MainShell` quando há `oauthError`, com "Tentar novamente" e "Fechar".
- `socialbot-pro/.../ui/MetaIntegrationScreen.kt`: card de erro ganha botões "Tentar novamente" e "Fechar".
- `socialbot-pro/.../AppViewModel.kt`: novo `onReturnedToApp()` limpa `_oauthInProgress` ao voltar ao app.
- `socialbot-pro/.../MainActivity.kt`: `onResume()` chama `vm.onReturnedToApp()` antes de `refreshAccount()`.
- `socialbot-pro/.../auth/SocialBotAuth.kt`: `hasPendingOAuthState()`.
- `socialbot-pro/.../v3/InstagramWebViewManager.kt`: User-Agent 3.1.2.
- `socialbot-pro/android/app/build.gradle.kts`: versionCode 18, versionName 3.1.2.
- `scripts/test-socialbot-auto-login.mjs`: reescrito para o fluxo 3.x (9 asserções).
- `scripts/test-socialbot-meta.mjs`: testes 24 e 25 (métricas de insights).

## 4. Testes executados

| Teste | Resultado | Tipo |
|---|---|---|
| `test-socialbot-meta.mjs` | 25/25 | automatizado local (mock de fetch) |
| `test-socialbot-meta-routes.mjs` | 14/14 | integração local (Express real + mock Meta) |
| `test-socialbot-api.mjs` | 30/30 | automatizado local |
| `test-socialbot-login.mjs` | 10/10 | automatizado local |
| `test-socialbot-ui-fixes.mjs` | 7/7 | estático (código-fonte) |
| `test-socialbot-auto-login.mjs` | 9/9 | estático (código-fonte) |
| `tsc --noEmit` | limpo | build |
| `npm run build` | concluído | build |
| Build Android (CI) | ver seção 6 | CI |
| Teste real com a Meta | **não executado** | sem conta autorizada/token no ambiente |

## 5. Funcionalidades

- **Aprovadas (código + teste local):** OAuth com state HMAC e ticket de uso único; callback exclusivo; troca de código no servidor; token cifrado em repouso; isolamento de conta por usuário; webhook GET/POST com assinatura; perfil, publicações, comentários, mensagens, publicação, insights, inscrição de webhook; diagnóstico.
- **Parcialmente aprovadas:** insights (corrigidos para métricas atuais, mas não validados contra a Meta real); fluxo Android de retorno OAuth (corrigido, não testado em aparelho).
- **Bloqueadas por fatores externos:** login real (Verify Token no painel Meta; App Review/Advanced Access para permissões fora de contas testadoras; modo do app).

## 6. Publicação

- Commit e deploy: ver saída da entrega.
- APK: gerado pelo workflow `Build Social Bot PRO` em `storage/apps/socialbot-pro.apk` (versão 3.1.2, versionCode 18).

## 7. Pendências manuais

1. Meta Developers → Webhooks → Instagram: Verify Token igual a `META_WEBHOOK_VERIFY_TOKEN`.
2. App Review / Advanced Access para `instagram_manage_insights`, `instagram_manage_comments`, `instagram_content_publish`, `instagram_manage_messages`.
3. Modo do app (Desenvolvimento/Live) e conta testadora.
4. Teste real de login no aparelho.

## 8. Estado do login

**2. CÓDIGO CORRIGIDO, MAS DEPENDENTE DE APROVAÇÃO OU CONFIGURAÇÃO DA META.**
