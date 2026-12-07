# Instagram Publisher — correção do login e publicação do APK

**Data:** 2026-12-05
**Versão do app:** 1.1.0 (versionCode 2)
**Commit:** ver `git log -1` no `main`

---

## 1. Causa raiz do erro "App ID do Meta não configurado"

A mensagem que aparecia era:

> App ID do Meta não configurado. Compile com `-PmetaAppId=<seu App ID>`.
> O guia está em `instagram-publisher/README.md`.

Ela **não era um bug de configuração do usuário** — era um defeito de arquitetura.

O App ID do Meta era injetado em **tempo de compilação**:

```kotlin
// build.gradle.kts (ANTES)
val metaAppId = (project.findProperty("metaAppId") as String?) ?: ""
buildConfigField("String", "META_APP_ID", "\"$metaAppId\"")
```

O APK publicado em `storage/apps/instagram-publisher.apk` foi compilado **sem**
esse parâmetro. Resultado: `BuildConfig.META_APP_ID == ""`, `isConfigured()`
devolvia `false` e a tela travava antes de qualquer tentativa de login.

**Por que isso era um beco sem saída:** a única saída era recompilar o APK. Quem
já tinha instalado o app não tinha como resolver. E havia um segundo problema
escondido: a extensão do token para ~60 dias exige o **App Secret**, que não pode
ficar num APK — qualquer pessoa que descompilasse o app o extrairia.

---

## 2. A correção

O App ID e a troca do `code` saíram do binário e foram para o **servidor**.

### Antes

```
APK (App ID embutido) ──► Meta OAuth ──► APK troca code (precisa do secret)
```

### Depois

```
APK ──► GET /api/instagram/config ──► recebe App ID em runtime
APK ──► Meta OAuth (navegador) ──► recebe code
APK ──► POST /api/instagram/exchange ──► servidor troca code (secret fica lá)
```

**Consequências reais:**

| Antes | Depois |
|---|---|
| Trocar de app no Meta exigia recompilar | Basta salvar o App ID no painel |
| APK publicado não funcionava | Qualquer APK 1.1.0+ funciona com o App ID configurado |
| App Secret precisaria ir no APK | Secret só existe como `META_APP_SECRET` no servidor |
| `state=igpublisher` (literal fixo, sem CSRF) | `state` de 32 bytes aleatórios por tentativa |

---

## 3. Arquivos alterados

### Servidor (novos)

| Arquivo | Papel |
|---|---|
| `server/lib/instagram.js` | Configuração, OAuth, troca de token, verificação de sessão, tradução de erros do Meta |
| `server/routes/instagram.js` | Rotas públicas (`/api/instagram/*`) e administrativas (`/api/admin/instagram/*`) |

### Servidor (modificados)

| Arquivo | Mudança |
|---|---|
| `server/index.js` | Monta os dois routers |
| `server/routes/apps.js` | Devolve `history` no card do publicador |

### App Android

| Arquivo | Mudança |
|---|---|
| `auth/InstagramAuth.kt` | Reescrito: config remota, troca no servidor, `state` aleatório, verificação de sessão, refresh |
| `MainActivity.kt` | Validação do `state`, config remota, tratamento de erro de rede |
| `AppViewModel.kt` | `config`, `configError`, `checkingSession`, `revalidateSession()`, `refreshTokenIfNeeded()` |
| `data/Models.kt` | `IgSession.profilePictureUrl` |
| `data/SessionStore.kt` | Persiste a foto de perfil |
| `ui/PublisherScreen.kt` | Foto, @usuário, indicador de conexão, "Trocar", versão no rodapé, estados de config |
| `app/build.gradle.kts` | `versionCode 2`, `versionName 1.1.0`, `SERVER_URL`, Coil, sem `META_APP_SECRET` |

### Painel e build

| Arquivo | Mudança |
|---|---|
| `src/pages/AdminPage.tsx` | Campo de App ID, status do secret, histórico de versões |
| `.github/workflows/build-instagram-publisher.yml` | Sem `meta_app_id`; grava histórico append-only |
| `.gitignore` | Remove marcadores de conflito; ignora `instagram-config.json` |

### Testes

| Arquivo | Asserções |
|---|---|
| `scripts/test-instagram-oauth.mjs` | **27** |
| `scripts/test-instagram-download-access.mjs` | **14** |
| `scripts/test-instagram-queue.sh` (Kotlin/JVM) | **13** |

---

## 4. O que foi realmente testado

| Teste | Resultado |
|---|---|
| `test-instagram-oauth.mjs` | **27 passou, 0 falhou** |
| `test-instagram-download-access.mjs` | **14 passou, 0 falhou** |
| `test-instagram-queue.sh` (Kotlin puro, JVM) | **13 passou, 0 falhou** |
| `tsc --noEmit` | limpo |
| `npm run build` | sucesso |
| `test-live-tv.mjs` (regressão) | 30 passou |
| `test-live-tv-catalog.mjs` (regressão) | 20 passou |

O teste de OAuth sobe o **servidor real** (`server/index.js`) numa porta livre e
faz requisições HTTP reais. Ele prova, entre outras coisas:

- `GET /api/instagram/config` responde e **não vaza** o App Secret;
- sem App ID, `configured === false` (o app sabe que falta, em vez de fingir);
- `POST /exchange` sem App ID → **503** com mensagem acionável, e a mensagem
  **não** manda recompilar;
- com App ID mas sem secret → **503** nomeando `META_APP_SECRET`;
- **gravar o App ID em disco muda o que `/api/instagram/config` devolve** — a
  prova de que a configuração é de runtime;
- as rotas admin respondem **401** sem token;
- `session` com token inventado **nunca** devolve `valid: true`.

---

## 5. O que NÃO pôde ser testado

| Item | Motivo |
|---|---|
| **OAuth completo com o Meta** | Exige App ID e App Secret reais de um app Meta aprovado. Não existem neste ambiente. |
| **Publicação real de um Reel** | Exige conta Business/Creator real e token válido. |
| **Compilação do APK** | O sandbox não tem Android SDK. O build roda no GitHub Actions. |
| **Instalação em celular físico** | Sem aparelho. |
| **Foto de perfil carregando** | Depende de uma conta real com `profile_picture_url`. |

O código Kotlin do app **não foi compilado** aqui (sem Android SDK). O que foi
compilado e executado foi a lógica pura (`Models.kt` + `PublishQueue.kt`), que
passou nas 13 asserções. A compilação completa acontece no workflow.

---

## 6. Configuração necessária no Meta Developers

Para o login funcionar de verdade, o administrador precisa:

1. **Criar/escolher um app** em <https://developers.facebook.com/apps> do tipo
   **Business**.
2. Adicionar o produto **Instagram** e o caso de uso *"Publicar conteúdo"*.
3. Em **Configurações → Básico**, copiar o **App ID** (só números).
4. Em **Login do Facebook → Configurações**, adicionar como
   **URI de redirecionamento do OAuth válido**:
   ```
   run.velixir.igpublisher://oauth
   ```
5. Solicitar as permissões:
   - `instagram_basic`
   - `instagram_content_publish`
   - `pages_show_list`
   - `pages_read_engagement`
   - `business_management`
6. Em modo de desenvolvimento, adicionar a conta como **testadora** — assim
   funciona sem revisão do Meta.
7. **No painel do MovieFlix** (Admin → Aplicativos → Conexão com o Instagram):
   colar o App ID e salvar.
8. **No servidor**, definir a variável de ambiente:
   ```
   META_APP_SECRET=<App Secret do Meta>
   ```
   O secret **não** tem campo no painel de propósito: guardá-lo pelo painel
   significaria gravá-lo em disco e devolvê-lo em algum momento.

A conta do Instagram precisa ser **Business ou Creator** e estar **vinculada a
uma página do Facebook** (é dessa página que a API obtém o `ig-user-id`).

---

## 7. Limitações que continuam existindo

| Item | Situação |
|---|---|
| Login com usuário e senha | **Não existe** na API do Instagram. Só OAuth. |
| Conta pessoal | **Não publica** pela API. Precisa ser Business/Creator. |
| Reels acima de ~90 s | A API pode recusar; o app mostra o motivo real. |
| Limite diário de posts | Imposto pelo Instagram; o app reporta o erro 429. |

O app **não contorna** DRM, paywall, limite de publicação nem autenticação.

---

## 12. Correção do OAuth: do esquema customizado para o callback HTTPS (2026-12-07)

### 12.1 Causa raiz

O login pedia o `code` em `run.velixir.igpublisher://oauth`. A Meta recusa esse
endereço no diálogo web `dialog/oauth`, antes mesmo de olhar o código. Testado
contra a Graph API real:

```
redirect_uri = run.velixir.igpublisher://oauth
  → {"error":{"message":"Can't load URL: The domain of this URL isn't included
     in the app's domains...","type":"OAuthException","code":191}}

redirect_uri = https://movieflix.velixir.run/api/instagram/callback
  → {"error":{"message":"Invalid verification code format.","code":100}}
```

O segundo erro é a resposta **correta** para um código inventado: a URL foi
aceita, só o código foi recusado. O primeiro é recusa da própria URL.

Motivo estrutural: o esquema `app://` existe no fluxo do SDK nativo do Facebook
(`LoginManager`), não no diálogo web, que exige um domínio pertencente ao app.

### 12.2 Fluxo implementado

```
1. app  → GET  /api/instagram/authorize?state=<appState>       (navegador)
2. srv  → 302  facebook.com/v21.0/dialog/oauth
                redirect_uri = https://movieflix.velixir.run/api/instagram/callback
                state        = base64url(appState) + "." + HMAC-SHA256
3. Meta → GET  /api/instagram/callback?code=…&state=…
4. srv  → valida HMAC, troca o code, resolve a conta, cria TICKET de uso único
5. srv  → HTML que abre run.velixir.igpublisher://oauth?ticket=…&state=…
6. app  → POST /api/instagram/claim { ticket, state }  → sessão
```

**O token nunca entra numa URL.** O deep link leva só um ticket de uso único,
válido por 2 minutos, e resgatável apenas com o `appState` que existe na memória
do app.

### 12.3 Login usado e escopos

| Item | Valor |
|---|---|
| Produto Meta | **Facebook Login for Business** (diálogo `dialog/oauth`) |
| Redirect URI | `https://movieflix.velixir.run/api/instagram/callback` |
| Graph API | `v21.0` (configurável por `META_GRAPH_VERSION`) |
| Escopos | `instagram_basic`, `instagram_content_publish`, `pages_show_list`, `pages_read_engagement`, `business_management` |

A conta do Instagram precisa ser **Business ou Creator**. Com conta vinculada a
uma Página do Facebook, o `ig-user-id` vem de `me/accounts`; sem página, o
código tenta `me` como reserva.

### 12.4 Variáveis de ambiente

| Variável | Onde | Papel |
|---|---|---|
| `META_APP_ID` | servidor | App ID (público, também vai na URL de autorização) |
| `META_APP_SECRET` | **somente servidor** | assina o `state` e troca o `code`. Nunca entra no APK |
| `PUBLIC_BASE_URL` | servidor | define o callback: `${PUBLIC_BASE_URL}/api/instagram/callback` |
| `META_GRAPH_VERSION` | servidor (opcional) | padrão `v21.0` |
| `META_REDIRECT_URI` | servidor (opcional) | só é aceita se for `https://`; ignorada se não for |

`redirectUri` deixou de ser configurável pelo painel: é derivado de
`PUBLIC_BASE_URL`. Gravar um `app://` no painel era o que quebrava o login.

### 12.5 O que precisa estar no painel da Meta

1. **Configurações → Básico → Domínios do aplicativo:** `movieflix.velixir.run`
   (domínio, sem caminho).
2. **Login do Facebook → Configurações → URIs de redirecionamento do OAuth
   válidas:** `https://movieflix.velixir.run/api/instagram/callback`
3. Permissões solicitadas com acesso avançado, ou a conta adicionada como
   testadora (funciona em modo de desenvolvimento sem App Review).

### 12.6 Estado de verificação

| Item | Estado |
|---|---|
| Callback aceito pela Meta (sem erro 191) | **TESTADO EM PRODUÇÃO** |
| Redirecionamento de `/authorize` com `state` assinado | **TESTADO EM PRODUÇÃO** |
| Callback recusa cancelamento, code ausente, state forjado | **TESTADO EM PRODUÇÃO** |
| Claim recusa ticket inválido | **TESTADO EM PRODUÇÃO** |
| Troca real do `code` por token | **BLOQUEADO POR CONFIGURAÇÃO EXTERNA** — exige consentimento real de uma conta |
| Publicação real de Reel | **BLOQUEADO POR CONFIGURAÇÃO EXTERNA** — depende do item acima |
| Build do APK 1.3.0 | **TESTADO AUTOMATICAMENTE** — GitHub Actions |
| App instalado em aparelho | **NÃO TESTADO** — sem hardware |

### 12.7 Evidência do teste em produção (2026-12-07 18:45 UTC)

Release **371** (commit `6f2c4b4`) compilou `Succeeded` e foi ativada em produção
via `POST /api/v1/apps/{id}/deployments`. Antes disso, produção servia o release
370 com o código antigo — o push sozinho **não** publicou.

**1. `/api/instagram/config` agora entrega o callback correto:**

```json
{"configured":true,"appId":"1646084620598586",
 "redirectUri":"https://movieflix.velixir.run/api/instagram/callback",
 "scopes":["instagram_basic","instagram_content_publish","pages_show_list",
           "pages_read_engagement","business_management"],
 "graphVersion":"v21.0","flow":"server_callback","serverExchange":true}
```

Antes: `"redirectUri":"run.velixir.igpublisher://oauth"`.

**2. `/api/instagram/authorize` devolve 302 para o Meta com `state` assinado:**

```
HTTP/2 302
location: https://www.facebook.com/v21.0/dialog/oauth?client_id=1646084620598586
  &redirect_uri=https%3A%2F%2Fmovieflix.velixir.run%2Fapi%2Finstagram%2Fcallback
  &response_type=code
  &scope=instagram_basic%2Cinstagram_content_publish%2Cpages_show_list
         %2Cpages_read_engagement%2Cbusiness_management
  &state=MTIzNDU2Nzg5MGFiY2RlZmdoaWo.m_FZuhi8Q_JxWqp_zORsz7EIyzkmE-ATmgjoD_UM5Uk
```

O `state` mostra `payload.mac`: não é o valor cru do app, é assinado.

**3. O Meta ACEITA a URL.** Seguindo o redirecionamento, a resposta final é a
página de login do Facebook com o pedido preservado:

```
HTTP 200 → https://www.facebook.com/login.php?...&next=<dialog/oauth com o
           nosso redirect_uri>&cancel_url=<callback?error=access_denied…>
<title>Log into Facebook</title>
```

Isto é a prova que faltava: com o esquema customizado a Meta abortava com erro
191 **antes** de qualquer login. Agora ela apresenta o login com o nosso callback
como destino — ou seja, a URL de retorno é válida e está registrada.

**4. Tratamento de erro, em produção:**

| Chamada | Resposta |
|---|---|
| `/callback?state=abc.def` (sem code) | `400` |
| `/callback?error=access_denied` | `400` + “Autorização cancelada” |
| `POST /claim` com ticket falso | `400` + “expirou ou já foi usado” |

### 12.8 O que ainda falta — e por quê

O fluxo está completo até o ponto em que a Meta exige **uma conta real** com
consentimento humano. Não há como avançar daqui sem alguém autenticado:

1. Um login real no Facebook com conta admin do app ou testadora.
2. Autorizar a conta profissional do Instagram da página.
3. A partir daí: quota real, publicação de Reel, Media ID e permalink.

Isso não é limitação do código, é o desenho do OAuth: o `code` só existe depois
que uma pessoa clica "Continuar". Fabricar esse passo produziria exatamente o
"sucesso falso" que o pedido proíbe.