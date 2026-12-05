# Publicador em Lote do Instagram — Relatório de Entrega

**Data:** 2026-12-05
**Release:** v362 · deployment `41d46573-3f58-4ba4-8821-5d33a86457d4` · **Healthy**
**Commit final:** `7affa0b` (APK) · `a1fd69a` (R8) · `2757be6` (gradle.properties) · `bb3d0cf` (feature)

---

## 1. O que foi criado

### App Android (`instagram-publisher/android/`)

| Arquivo | Função |
|---|---|
| `MainActivity.kt` | Activity única; abre o OAuth e captura o retorno pelo deep link |
| `AppViewModel.kt` | Estado da tela + orquestração da fila em `viewModelScope` |
| `auth/InstagramAuth.kt` | OAuth oficial do Meta; descobre o `ig-user-id` |
| `data/Models.kt` | Modelos Kotlin puros (testáveis na JVM) |
| `data/SessionStore.kt` | Sessão cifrada com chave do Android Keystore |
| `gallery/GalleryReader.kt` | Leitura da galeria via MediaStore |
| `publish/PublishQueue.kt` | **Regra da fila** — pura, sem Android |
| `publish/InstagramPublisher.kt` | Upload resumível + polling + `media_publish` |
| `ui/PublisherScreen.kt` | Tela em Compose |

### Servidor

- `GET /api/admin/apps/instagram` — metadados, atrás de `requireAdmin`
- `GET /api/admin/apps/instagram/download` — entrega o APK, atrás de `requireAdmin`
- APK em `storage/apps/` — **fora de `public/`**, sem endereço estático

### Painel

Card "📸 Publicador em Lote — Instagram" na aba **Aplicativos** do `/admin`, com versão, tamanho, data e botão de download.

---

## 2. Como funciona a fila

```
[seleção] → build() → todos PENDING
                ↓
        nextPendingIndex()  ← primeiro PENDING
                ↓
        markUploading → markProgress(0..100)
                ↓
        upload resumível (streaming, 64 KB por bloco)
                ↓
        markProcessing → polling status_code até FINISHED
                ↓
        media_publish → markPublished(mediaId)
                ↓
        volta para nextPendingIndex()
```

**Falha:** `markFailed(motivo)` → o item fica `FAILED` → `nextPendingIndex()` **pula** para o próximo `PENDING`. A fila não para.

**Retry:** `retryFailed()` devolve **só** os `FAILED` para `PENDING`. Os `PUBLISHED` não são tocados — `nextPendingIndex()` nunca os devolve. **Não há repostagem.**

---

## 3. Controle de acesso ao download

| Caso | Resultado em produção |
|---|---|
| Sem token | **401** `{"error":"Token ausente."}` |
| Token inválido | **401** `{"error":"Sessão inválida."}` |
| Usuário comum | **403** (validado no teste automatizado) |
| Administradora | **200** com o APK |
| `/storage/apps/instagram-publisher.apk` | **200 com HTML** — é o fallback da SPA, não o APK |

O arquivo não tem endereço estático. A única rota que o entrega valida `profiles.is_admin` **no banco**.

---

## 4. Testes executados

| Teste | Resultado |
|---|---|
| `tsc --noEmit` | **limpo** |
| `npm run build` | **ok** |
| `test-instagram-queue` (Kotlin/JVM) | **13/13** |
| `test-instagram-download-access` (HTTP real) | **14/14** |
| `test-access-state` | **PASS** |
| `test-video-quality` | **PASS** |
| `test-plan-change` | **PASS** |
| `test-pix` | **PASS** |
| Build do APK no CI | **success** (1m54s) |

### Os dois erros de build que o CI pegou

1. **`checkReleaseAarMetadata`** — faltava `android.useAndroidX=true`. Corrigido com `gradle.properties`.
2. **`minifyReleaseWithR8`** — `Missing class com.google.errorprone.annotations.*`. O `security-crypto` usa Tink, anotado com Error Prone (anotações de compilação ausentes no runtime). Corrigido com `-dontwarn` + `-keep` do Tink.

---

## 5. APK gerado

```
version=1.0.0  versionCode=1
sha256=6533226c0e6572018c85bdadeef78561af7a0ef8fed95b9d6e8126d74ed0e54d
tamanho=1.762.780 bytes (1,7 MB)
```

Publicado em `storage/apps/instagram-publisher.apk` pelo workflow, commit `7affa0b`.

---

## 6. Produção verificada

`/` **200** · `/login` **200** · `/baixar-app` **200** · `/tv` **200** · `/api/health` **200**

- Bundle: **`index-CViz3GaI.js`** — idêntico ao local
- Chunk do painel: **`AdminPage-Bpb85Rts.js`** — SHA-256 idêntico ao local, contém o card
- Pods novos: uptime 24 s
- Catálogo preservado: **12.793 filmes · 1.965 séries · 4.312 temporadas · 50.423 episódios**

---

## 7. O que NÃO foi validado — e por quê

| Item | Situação |
|---|---|
| **Publicação real no Instagram** | **Não testada.** Exige conta profissional real + App ID do Meta + autorização. Não há como simular sem violar os termos. |
| **Instalação em celular físico** | **Não testada.** O APK foi compilado e assinado no CI, mas não há aparelho neste ambiente. |
| **Login OAuth de ponta a ponta** | **Não testado.** Precisa do App ID real da usuária. |
| **Download do APK como admin** | **Não testado com token real.** O teste automatizado prova o gate com um stub; em produção confirmei 401 sem token e 401 com token inválido. O caminho 200 exige uma sessão de admin real. |

### O que a usuária precisa fazer uma vez

1. Ter conta do Instagram **Business ou Creator** vinculada a uma página do Facebook.
2. Criar um app em `developers.facebook.com`, adicionar o produto Instagram.
3. Cadastrar `run.velixir.igpublisher://oauth` como URI de redirecionamento.
4. Rodar o workflow **"Build Instagram Publisher"** com o App ID no campo `meta_app_id`.

O guia completo está em `instagram-publisher/README.md`.

---

## 8. Segurança

`grep` no projeto: **nenhuma ocorrência** da chave Velixir nem do token GitHub em código, workflow ou commit. Nenhum `.env` real. Ambos usados só como variável de ambiente/header inline, com redação nas saídas.

Ressalva honesta: apareceram no texto dos comandos do terminal desta sessão — não foram persistidos em disco nem no repositório.
