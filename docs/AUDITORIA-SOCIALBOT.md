# Auditoria Técnica — MovieFlix Social Bot PRO

**Data:** 2026-12-15
**Repositório:** `kevinveiga12/Movieflix` (branch `main`, commit base `d9af318`)
**Servidor:** https://movieflix.velixir.run/
**Pacote Android:** `run.velixir.socialbotpro`
**Meta App ID:** `1646084620598586`

> Este documento é o diagnóstico da Etapa 1/2. As evidências vêm de leitura do código,
> chamadas HTTP reais ao servidor de produção e execução dos testes automatizados do
> repositório. O que não pôde ser verificado está marcado como **BLOQUEADA EXTERNAMENTE**
> ou **NÃO VERIFICADO**, com o motivo.

---

## 1. Escopo auditado

| Componente | Caminho | Linhas |
| --- | --- | --- |
| App Android (Kotlin + Compose) | `socialbot-pro/android/` | ~1.500 |
| Backend login próprio | `server/routes/socialbot.js`, `server/lib/socialbot-store.js` | 244 + 276 |
| Backend OAuth Instagram | `server/routes/instagram.js`, `server/lib/instagram.js` | 450 + 750 |
| Distribuição do APK | `server/routes/apps.js`, `.github/workflows/build-socialbot-pro.yml` | — |
| Painel admin | `src/pages/AdminPage.tsx` (`SocialBotCard`), `src/pages/SocialBotAccessPage.tsx` | — |

---

## 2. Diagnóstico por funcionalidade (classificação 1–7)

Legenda: **1** IMPLEMENTADA E TESTADA · **2** PARCIAL · **3** APENAS VISUAL ·
**4** SIMULADA · **5** QUEBRADA · **6** NÃO IMPLEMENTADA · **7** BLOQUEADA EXTERNAMENTE

### 2.1 Login próprio (usuário + senha)

| Item | Classe | Evidência |
| --- | --- | --- |
| `POST /api/socialbot/login` (scrypt, rate limit 20/15min) | **1** | `scripts/test-socialbot-login.mjs`: 10/10 OK |
| `GET /api/socialbot/me` / `POST /logout` | **1** | idem (token inválido → 401; logout invalida) |
| Sessão cifrada no Android (`EncryptedSharedPreferences`/Keystore) | **2** | Código presente em `SocialBotAuth.kt`; não executado em dispositivo (sem emulador) |
| Provisionamento via `SOCIALBOT_ADMIN_USER` + `..._PASSWORD_HASH` | **1** | `socialbot-selftest.mjs`: auth ok / wrong / other user |
| Persistência na Velixir (`setVelixirEnv`) | **7** | Depende de `MOVIEFLIX_VELIXIR_KEY`/`MOVIEFLIX_APP_ID` no servidor; não verificável daqui |

### 2.2 Integração Meta / Instagram

| Item | Classe | Evidência |
| --- | --- | --- |
| App ID `1646084620598586` em runtime | **1** | `GET /api/instagram/config` → `configured:true, appId:"1646084620598586"` |
| Callback `https://movieflix.velixir.run/api/instagram/callback` | **1** | `GET` responde 400 com página HTML de erro (rota existe e trata ausência de `code`) |
| `state` assinado por HMAC + proteção CSRF | **1** | `test-instagram-oauth.mjs`: state forjado → 400; sem state → 400 |
| Troca de `code` no servidor (App Secret nunca no APK) | **1** | `test-instagram-oauth.mjs`: sem secret → 503 nomeando `META_APP_SECRET`; secret não aparece em respostas |
| `META_APP_SECRET` presente em produção | **7** | Não há acesso ao painel Velixir; o teste de exchange real depende do proprietário |
| Permissões (`instagram_basic`, `instagram_content_publish`, `pages_show_list`, `pages_read_engagement`, `business_management`) | **7** | Declaradas em `REQUIRED_SCOPES`; aprovação/App Review é externa |
| OAuth real ponta a ponta (login Meta → token) | **7** | Exige conta Instagram profissional + autorização do proprietário |
| App Android iniciar OAuth | **6** | **Não existe** código de OAuth/Instagram no app Android (grep vazio em `socialbot-pro/android`) |

### 2.3 Perfil, Posts, Seguidores

| Item | Classe | Evidência |
| --- | --- | --- |
| Tela de perfil (foto, nome, @, contagens) | **6** | `AccountsScreen` só lista `@username` e `igUserId` do Room |
| Aba Posts (publicações reais) | **6** | Não existe |
| Atualização real (refresh) de perfil/posts | **6** | Não existe |
| Importação de seguidores TXT/CSV/JSON | **2** | `FollowersImporter.kt` implementado (dedupe, lotes 500); não testado em dispositivo |
| Busca/filtros/categorias | **2** | `FollowersScreen` implementado; não testado em dispositivo |

### 2.4 Automações

| Item | Classe | Evidência |
| --- | --- | --- |
| CRUD de automações no Room | **2** | `AutomationsScreen` + `AutomationDao`; sem teste em dispositivo |
| Palavras-chave normalizadas | **6** | Campo de palavras-chave não existe no modelo `Automation` |
| Monitoramento de comentários via webhook | **6** | Não existe endpoint de webhook nem worker |
| Mensagens/boas-vindas via API oficial | **6** | Só modelo de texto local; nenhuma chamada à Graph API |
| Execução real das automações | **4** | `BotService.runLoop` apenas grava `HistoryEntry("Verificação de automações","SUCESSO")` a cada 30s — **comportamento demonstrativo** |

### 2.5 Fila de publicação (até 50 mídias)

| Item | Classe | Evidência |
| --- | --- | --- |
| Fila de mídias (Reels/imagem/Stories) | **6** | Não existe no app nem no backend |
| Legendas (única / banco de 10) | **6** | Não existe |
| Prevenção de duplicidade / retomada | **6** | Não existe |

### 2.6 Segundo plano / Agendamentos / Histórico

| Item | Classe | Evidência |
| --- | --- | --- |
| ForegroundService + notificação com PAUSAR/RETOMAR/ABRIR/ENCERRAR | **2** | `BotService.kt` implementado; ações reais no `BotRuntime`; não testado em dispositivo |
| WorkManager | **6** | Dependência declarada no Gradle, **nenhum Worker** no código |
| Agendamentos (data/horário/tipo/mídia/legenda) | **2** | `SchedulesScreen` só agenda "+1h" na primeira automação; sem execução agendada |
| Histórico persistente no Room | **2** | `HistoryEntry` + tela; porém alimentado pelo loop demonstrativo |
| Notificações de conclusão/falha | **2** | Tabela `notifications` existe; nada grava nela |

### 2.7 Interface

| Item | Classe | Evidência |
| --- | --- | --- |
| Navegação inferior com 9 abas | **2** | `AppRoot.kt`; rótulos longos ("Automações", "Histórico") podem quebrar em 10sp |
| Mensagem "Modelo salvo." em telas erradas | **5** | `_message` é global e exibido em Dashboard e Seguidores |
| Redundância "Status: PARADO · Parado" | **5** | `DashboardScreen`: `"Status: ... · $status"` com `status` default `"Parado"` |
| Botões sem resposta / feedback | **2** | Ações disparam coroutines; sem estado de carregamento |

### 2.8 Segurança

| Item | Classe | Evidência |
| --- | --- | --- |
| HTTPS obrigatório (`usesCleartextTraffic=false`) | **1** | `AndroidManifest.xml` |
| Token em Keystore | **2** | `EncryptedSharedPreferences`; não testado em dispositivo |
| Rotas admin protegidas (`requireAdmin`) | **1** | `test-socialbot-download-access.mjs`: 12/12 OK |
| App Secret fora do APK / respostas / logs | **1** | `test-instagram-oauth.mjs`: 38/38 OK |
| Senha do Instagram nunca solicitada | **1** | Não há campo de senha do Instagram no código |

### 2.9 Versão do APK

| Item | Classe | Evidência |
| --- | --- | --- |
| `versionName`/`versionCode` do código | **1** | `build.gradle.kts`: `1.0.0` / `1` |
| Manifesto publicado | **1** | `storage/apps/socialbot-pro-version.json`: `1.0.0` / `1`, sha256 `0949ea52…`, 4.285.491 bytes |
| Correspondência APK ↔ código | **7** | APK é privado (exige Bearer admin) e não há `aapt`/Java no sandbox; não foi possível inspecionar o binário |
| Versão "v1.3.0 (code 4)" citada no pedido | **5** | **Não existe** no repositório: código, manifesto e histórico estão em `1.0.0 (code 1)`. O painel lê o mesmo manifesto, logo exibe `1.0.0`. Não foi alterado para "fazer coincidir" |

---

## 3. Testes executados nesta auditoria

| Script | Resultado |
| --- | --- |
| `node scripts/test-socialbot-login.mjs` | **10 passaram, 0 falharam** |
| `node scripts/test-socialbot-download-access.mjs` | **12 passaram, 0 falharam** |
| `node scripts/test-instagram-oauth.mjs` | **38 passaram, 0 falharam** |
| `node scripts/socialbot-selftest.mjs` | auth ok / wrong / other user (3/3) |

Chamadas reais de produção (não destrutivas):
- `GET /api/instagram/config` → 200, App ID e callback corretos.
- `GET /api/instagram/callback` (sem `code`) → 400 com página de erro amigável.
- `GET /api/socialbot/me` sem token → 401.
- `GET /api/admin/apps/socialbot` sem token → 401.

---

## 4. Defeitos confirmados a corrigir

1. **Mensagem global vaza entre telas** — `_message` exibido em Dashboard e Seguidores mostra "Modelo salvo.".
2. **Redundância de status** — "Status: PARADO · Parado".
3. **Loop demonstrativo no `BotService`** — grava "SUCESSO" sem executar nada; deve registrar estado real e não inventar sucesso.
4. **Sem WorkManager** — agendamentos não executam.
5. **Sem palavras-chave nas automações** — modelo não tem campo.
6. **Sem OAuth/Instagram no app** — tela de contas não conecta.
7. **Sem fila de publicação**.
8. **Sem aba Posts / perfil real**.

Os itens 1–3 são corrigíveis e testáveis neste ambiente; 4–8 exigem build Android (bloqueado no sandbox) e/ou credenciais Meta.

---

## 4.1 Correções aplicadas nesta rodada

| Defeito | Arquivo | Correção | Teste |
| --- | --- | --- | --- |
| Mensagem global vazando entre telas | `AppViewModel.kt`, `ui/Screens.kt` | `messageTag` por tela; Dashboard/Seguidores só exibem a própria mensagem | `test-socialbot-ui-fixes.mjs` (7/7) |
| "Status: PARADO · Parado" | `ui/Screens.kt` | suprime o detalhe quando igual ao rótulo de estado | idem |
| Loop demonstrativo gravando "SUCESSO" | `service/BotService.kt` | não grava histórico sem automação ativa; status real | idem |

Regressão: `test-socialbot-login.mjs` 10/10, `test-instagram-oauth.mjs` 38/38,
`test-socialbot-download-access.mjs` 12/12.

## 5. Bloqueios externos

- **Build do APK:** o sandbox não tem Java/Android SDK e a política do ambiente bloqueia a
  geração de pacotes Android. O APK precisa ser recompilado pelo workflow
  `Build Social Bot PRO` no GitHub Actions após o push.
- **Meta:** App Secret, permissões avançadas, App Review e OAuth real dependem do
  proprietário do app no painel Meta for Developers.
- **Velixir:** variáveis de ambiente e persistência dependem de credenciais do proprietário.
- **Dispositivo real:** instalação, Keystore, ForegroundService e notificações não podem ser
  testados sem aparelho/emulador.
