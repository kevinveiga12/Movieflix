# Publicador de Reels em Lote — finalização

Data: 2026-12-07 · Branch: `main` · Produção: https://movieflix.velixir.run

---

## 1. O que foi corrigido

### 1.1 A fila morria quando o app fechava (defeito principal)

A fila rodava em `viewModelScope`. Isso sobrevive à rotação de tela, mas **não**
sobrevive ao que realmente acontece: apertar "voltar", bloquear o celular, ou o
Android recolher o app por falta de memória. Em qualquer um desses casos o
escopo é cancelado e a publicação para no meio — e o item que estava enviando
fica travado em `UPLOADING` para sempre, porque ninguém volta para marcá-lo.

O pedido é explícito: *"a fila deve continuar funcionando mesmo quando o
administrador fecha a página ou bloqueia o celular"*.

**Correção, em duas peças:**

| Peça | O que faz |
|---|---|
| `QueueEngine` (novo) | `object` com `CoroutineScope(SupervisorJob() + Dispatchers.IO)` próprio. Não pertence a nenhuma tela. Grava a fila em JSON a cada mudança de estado. |
| `PublishService` (novo) | Serviço em primeiro plano, tipo `dataSync`. Impede o Android de matar o processo; mostra progresso na notificação; `stopSelf()` ao terminar. |

**Recuperação após interrupção:** um item que estava `UPLOADING`/`PROCESSING`
quando o processo morreu não é retomável (o container do Instagram ficou órfão).
Ao restaurar, ele vira `FAILED` com motivo explícito — *"Interrompido quando o
app foi fechado. Toque em Repetir os que falharam"* — em vez de ficar travado.

### 1.2 Cota real da Meta

Antes não havia consulta de cota. Agora `fetchQuota()` chama
`GET /{ig-user-id}/content_publishing_limit` e a fila verifica **antes de
começar**. Se a conta já esgotou, para com mensagem clara em vez de bater num
429 no primeiro item.

Se a consulta falhar, `quota` fica `null` e a UI **não mostra número nenhum** —
melhor não mostrar do que mostrar um limite inventado.

### 1.3 Legenda por item

`QueueItem.caption`: `null` = usa a legenda do lote; string (mesmo vazia) =
legenda própria. Sem isso, publicar 20 Reels com textos diferentes exigiria
montar 20 filas de um item.

### 1.4 Permalink do post

`PublishResult.permalink` é buscado depois de `media_publish` e gravado no item.
É a prova visual: o administrador abre o Reel e confere, em vez de confiar no
relatório. Falha na consulta do permalink **não** marca o post como erro — o
post já saiu.

### 1.5 Dois erros de compilação que o CI pegou

O primeiro build falhou com `Unresolved reference 'PublishResult'` e
`'PublishQuota'`: a `data class PublishResult` nunca foi criada e o import de
`PublishQuota` faltava. O segundo falhou com `Argument type mismatch`: a
assinatura de `publishReel` ainda declarava `String` enquanto o corpo devolvia
`PublishResult`.

**Por que os testes locais não pegaram:** `test-instagram-queue.sh` compila
apenas `Models.kt` + `PublishQueue.kt`, que não referenciam nenhum dos dois.
Isso é uma lacuna real da suíte — ela valida a lógica da fila, não a integração
com o cliente da API.

---

## 2. Arquivos alterados

| Arquivo | Mudança |
|---|---|
| `publish/QueueEngine.kt` | **novo** — motor com escopo próprio + persistência |
| `publish/PublishService.kt` | **novo** — serviço em primeiro plano |
| `publish/InstagramPublisher.kt` | `PublishResult`, `fetchQuota()`, `fetchPermalink()` |
| `publish/PublishQueue.kt` | `setCaption`, `publishableCount`, permalink em `markPublished` |
| `data/Models.kt` | `caption`, `permalink`, `effectiveCaption()`, `PublishQuota` |
| `AppViewModel.kt` | delega ao motor; sobe o serviço; remove `viewModelScope` da fila |
| `ui/PublisherScreen.kt` | cota, legenda por item, link do post |
| `AndroidManifest.xml` | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `<service>` |
| `app/build.gradle.kts` | 1.1.0/2 → **1.2.0/3** |
| `scripts/test-instagram-queue.kt` | +10 testes (legenda, permalink, cota) |

---

## 3. Resultado dos testes

| Suíte | Resultado |
|---|---|
| `test-instagram-queue.sh` (Kotlin/JVM, real) | **23 passou, 0 falhou** |
| `test-instagram-oauth.mjs` | 27 passou, 0 falhou |
| `test-instagram-download-access.mjs` | 14 passou, 0 falhou |
| `test-plan-change.mjs` | 21 passou, 0 falhou |
| `test-access-state.mjs` | 9 passou, 0 falhou |
| `test-video-quality.mjs` | 96 passou, 0 falhou |
| `test-trial-codes.mjs` | 11 passou, 0 falhou |
| `tsc --noEmit` | limpo |
| `npm run build` | sucesso |
| **Build do APK (GitHub Actions)** | **success** — run `47881372199` |

`test-login-redirect.mjs` **não foi executado**: é teste de navegador e exige o
servidor em `:4173`, que não existe neste sandbox. Não é regressão.

---

## 4. Situação do GitHub

```
22acc14  chore(apk): publica o Publicador Instagram 2026-12-07T17:42Z
6c6ffbe  fix(instagram): publishReel devolve PublishResult, nao String
e23f167  fix(instagram): define PublishResult e importa PublishQuota
1615b00  fix(instagram): fila sobrevive ao fechamento do app + cota real + legenda por item
```

Push confirmado em `main`. O commit `e4c7c9e` citado no pedido **não existe** no
repositório — o publicador já estava em `main` via `bb3d0cf`, e o patch
`0001-feat-instagram-publicador...patch` também não existe. Nada foi aplicado
duas vezes.

---

## 5. Situação do deploy

`/api/health` → `status: ok`, `startedAt: 2026-12-07T17:43:10Z` (após o último
commit). Bundle `AdminPage-DTdrKtug.js` servido em produção contém "Salvar App
ID", "Histórico de versões", "Conexão com o Instagram" e "META_APP_SECRET".

---

## 6. Situação das variáveis de ambiente

| Variável | Estado |
|---|---|
| `META_APP_ID` | **configurada** — `/api/instagram/config` devolve `configured: true`, `appId: 1646084620598586` |
| `META_APP_SECRET` | **configurada** — o endpoint de exchange chegou ao Meta e recebeu resposta (não 503) |
| `PUBLIC_BASE_URL` | configurada (produção responde) |
| `IG_MEDIA_SECRET` | **não existe e não é usada** — `grep` em todo o código não encontra nenhuma referência |

**Sobre `IG_MEDIA_SECRET`:** o pedido assume que essa variável é necessária. Ela
não é. A arquitetura atual não assina URLs de mídia por HMAC — o upload vai
direto do app para o `rupload.facebook.com` do Instagram, com o token do
usuário. Criar a variável não teria efeito nenhum. **Não gerei uma chave para
uma variável que nada lê**, porque isso criaria a impressão de configuração
concluída sem mudar comportamento.

---

## 7. Situação da integração Meta — **bloqueio real encontrado**

Teste em produção, com `code` inválido, para ver até onde o fluxo chega:

```
POST /api/instagram/exchange  {"code":"fake_code_123"}
→ {"error":"Nie można załadować adresu URL: Domena tego adresu URL nie jest
   uwzględniona w domenach aplikacji..."}
```

Traduzindo: **"Não é possível carregar o endereço URL: o domínio deste endereço
não está incluído nos domínios do aplicativo."**

Isso é resposta **do Meta**, não do MovieFlix. Significa que o app
"Instpublisher" não tem o domínio de callback cadastrado em
**Configurações → Básico → Domínios do aplicativo**.

O servidor está correto: recebeu o `code`, tentou trocar, e o Meta recusou por
configuração do app. **Nenhum código do MovieFlix resolve isso** — é ação no
painel do Meta.

### O que falta do seu lado

1. **developers.facebook.com** → app **Instpublisher** → Configurações → Básico
2. Em **Domínios do aplicativo**, adicionar o domínio usado no callback
3. Em **Login do Facebook → Configurações**, cadastrar a URI de redirecionamento
   `run.velixir.igpublisher://oauth`
4. Confirmar que a conta **MovieFlix Play BR** é Business/Creator e está
   vinculada a uma Página do Facebook
5. Verificar se `instagram_content_publish` exige App Review para esta conta

---

## 8. Resultado do teste real de publicação

**Não executado.** Não há como publicar um Reel sem OAuth concluído, e o OAuth
está bloqueado pelo item 7. Não simulei sucesso nem marquei nada como publicado.

O que **foi** verificado em produção:

| Verificação | Resultado |
|---|---|
| `/api/instagram/config` | 200, `configured: true`, App ID real |
| `/api/instagram/exchange` sem code | 400 com mensagem em português |
| `/api/instagram/exchange` com code inválido | erro do Meta (domínio não cadastrado) |
| `/api/instagram/session` com token falso | `{"valid":false}` — nunca devolve `valid:true` |
| `/api/admin/apps/instagram/download` sem auth | **401** |
| APK em `storage/apps/` | 1.923.463 bytes, SHA-256 confere com o manifesto |

---

## 9. APK 1.2.0 — verificação do binário

| Item | Valor |
|---|---|
| Versão | **1.2.0** |
| versionCode | **3** |
| applicationId | `run.velixir.igpublisher` |
| Tamanho | 1.923.463 bytes |
| SHA-256 | `1f746a728b162c392c19f9ec1207c3a2eaca705e18129bc6e7123bbb901f1423` |
| Assinatura | `APK Sig Block 42` presente (release) |
| `PublishService` no manifesto | **presente** |
| `FOREGROUND_SERVICE` | **presente** |
| `POST_NOTIFICATIONS` | **presente** |
| `versionName 1.2.0` | **presente** |

Verificado lendo o `AndroidManifest.xml` binário (AXML, UTF-16) dentro do APK
publicado — não o arquivo-fonte.

---

## 10. Pendências que dependem de você

1. **Cadastrar o domínio no Meta** (item 7) — sem isso o login não conclui.
2. **Testar o OAuth completo** no aparelho, depois do item 1.
3. **Publicar um Reel de teste** e confirmar o Media ID.
4. **Instalar o APK 1.2.0** e confirmar que a fila continua com o app fechado.

## 11. O que não pude testar

| Item | Motivo |
|---|---|
| OAuth completo | Bloqueado pelo domínio no Meta |
| Publicação real de Reel | Depende do OAuth |
| Fila sobrevivendo ao fechamento em aparelho | Sem Android físico/emulador aqui |
| Notificação do serviço em primeiro plano | Idem |
| Instalação sobre a versão anterior | Idem |

O `PublishService` e o `QueueEngine` **compilam** (build do CI passou) e a lógica
pura da fila tem 23 testes verdes, mas o comportamento em aparelho real —
serviço em primeiro plano, notificação, restauração após o Android matar o
processo — **não foi exercitado em hardware**.
