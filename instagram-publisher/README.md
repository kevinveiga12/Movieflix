# Publicador em Lote — Instagram

App Android que publica **vários Reels de uma vez** na conta do Instagram da
própria usuária. Distribuído **só pelo painel administrativo do MovieFlix** —
não aparece no site público e o APK não tem endereço estático.

---

## O que o app faz

1. **Login** na conta do Instagram pelo OAuth oficial do Meta (o app nunca vê a senha).
2. **Seleção múltipla** de vídeos da galeria do celular.
3. **Uma legenda única** aplicada a todos os posts.
4. **Publicação sequencial**: posta o primeiro, espera a confirmação, passa para o
   segundo, e assim por diante — na ordem em que os vídeos foram escolhidos.
5. **Progresso da fila**: quantos publicados, qual está enviando agora, quantos
   faltam, e o resultado de cada um.
6. **Falha não trava a fila**: registra o motivo, continua com o próximo, e
   permite tentar de novo **só os que falharam** — nunca reposta um publicado.
7. **Sessão salva** (cifrada no Android Keystore) e botão de sair.

---

## O que é preciso antes de compilar

### 1. Conta do Instagram profissional

A API de publicação **não aceita conta pessoal**. A conta precisa ser
**Business** ou **Creator** — a troca é grátis no próprio app do Instagram
(Configurações → Conta → Mudar tipo de conta).

Ela também precisa estar **vinculada a uma página do Facebook**. É dessa página
que a API obtém o `ig-user-id`.

### 2. App no Meta for Developers

1. Acesse <https://developers.facebook.com/apps> e crie um app do tipo
   **Business**.
2. Adicione o produto **Instagram** e o caso de uso
   *"Publicar conteúdo"* / *"Manage content"*.
3. Em **Configurações → Básico**, anote o **App ID**.
4. Em **Login do Facebook → Configurações**, adicione como
   **URI de redirecionamento do OAuth válido**:

   ```
   run.velixir.igpublisher://oauth
   ```

5. Peça as permissões `instagram_basic`, `instagram_content_publish`,
   `pages_show_list`, `pages_read_engagement` e `business_management`.
   Em modo de desenvolvimento, adicione sua conta como **testadora** — assim
   funciona sem revisão do Meta.

> **O App ID NÃO vai mais no build.** Ele é configurado no painel do MovieFlix
> (Admin → Aplicativos → Conexão com o Instagram) e o app o busca em tempo de
execução. Trocar de app no Meta não exige gerar um APK novo.

### 3. App Secret no servidor

O App Secret **nunca** entra no APK. Ele existe apenas como variável de
ambiente do servidor:

```
META_APP_SECRET=<App Secret do Meta>
```

É o servidor que troca o `code` do OAuth por um token — por isso o segredo não
precisa sair de lá. Sem essa variável, o login não conclui (e o app diz
exatamente isso, em vez de falhar com um erro genérico).

---

## Como gerar o APK

### Opção A — GitHub Actions (recomendado, sem instalar nada)

O workflow **"Build Instagram Publisher"** já está no repositório.

1. Vá em **Actions → Build Instagram Publisher → Run workflow**.
2. Rode. Ao terminar, o APK fica em **Artifacts → instagram-publisher-apk**.
3. O workflow também publica o arquivo em `storage/apps/instagram-publisher.apk`,
   atualiza o manifesto e o histórico de versões, e faz commit — então ele
   aparece automaticamente no painel administrativo.

> Não há mais campo `meta_app_id` no workflow. O único parâmetro opcional é
> `server_url` (padrão: produção).

### Opção B — na sua máquina

Precisa de **JDK 17** e **Android SDK** (API 35).

```bash
cd instagram-publisher/android

# O App ID não é mais necessário aqui — ele vem do servidor.
./gradlew assembleRelease

# O APK sai em:
# app/build/outputs/apk/release/app-release.apk
```

Sem keystore configurado, o APK de release sai **sem assinatura** e o Android
recusa instalar. Para assinar:

```bash
export MF_KEYSTORE=/caminho/para/sua-chave.keystore
export MF_KEYSTORE_PASSWORD=sua_senha
export MF_KEY_ALIAS=movieflix
export MF_KEY_PASSWORD=sua_senha
./gradlew assembleRelease
```

Ou use `assembleDebug` para testar — o debug é assinado automaticamente.

---

## Como o download restrito funciona

- O APK fica em `storage/apps/instagram-publisher.apk` — **fora de `public/`**,
  portanto fora do servidor estático.
- A única rota que o entrega é
  `GET /api/admin/apps/instagram/download`, atrás de `requireAdmin`.
- `requireAdmin` valida o Bearer token no Supabase e confere
  `profiles.is_admin` **no banco**. Sem token → **401**. Usuário comum → **403**.
- O painel (`/admin` → aba **Aplicativos**) mostra o card com versão, tamanho e
  o botão de download.

Teste automatizado: `node scripts/test-instagram-download-access.mjs` (14 asserções).

---

## Estrutura

```
instagram-publisher/android/
├── app/src/main/java/run/velixir/igpublisher/
│   ├── MainActivity.kt              Activity única + captura do retorno OAuth
│   ├── AppViewModel.kt              Estado da tela e orquestração da fila
│   ├── auth/InstagramAuth.kt        OAuth oficial + descoberta do ig-user-id
│   ├── data/Models.kt               Modelos (Kotlin puro)
│   ├── data/SessionStore.kt         Sessão cifrada (Android Keystore)
│   ├── gallery/GalleryReader.kt     Leitura da galeria (MediaStore)
│   ├── publish/PublishQueue.kt      ★ Regra da fila (pura, testada)
│   ├── publish/InstagramPublisher.kt Upload resumível + polling + publish
│   └── ui/PublisherScreen.kt        Tela (Compose)
└── ...
```

A regra da fila vive em `PublishQueue.kt` — Kotlin puro, sem Android, coberta
por `scripts/test-instagram-queue.kt` (13 asserções, roda na JVM).

---

## Limitações reais — sem promessas

| Item | Situação |
|---|---|
| Login com usuário e senha | **Não existe** na API. Só OAuth. |
| Conta pessoal | **Não publica** pela API. Precisa ser Business/Creator. |
| Publicação real no Instagram | **Não testada neste ambiente** — exige conta real e App ID. |
| Instalação em celular físico | **Não testada aqui** — o APK é gerado pelo workflow. |
| Reels acima de ~90 s | A API pode recusar; o app mostra o motivo real. |
| Limite diário de posts | Imposto pelo Instagram; o app reporta o erro 429. |

O app **não contorna** DRM, paywall, limite de publicação nem autenticação.

---

## Arquitetura do login (v1.1.0+)

```
APK ──► GET  /api/instagram/config    → App ID, redirect URI, escopos
APK ──► Meta OAuth (navegador)        → usuário autoriza, volta com `code`
APK ──► POST /api/instagram/exchange  → servidor troca code por token
APK ──► POST /api/instagram/session   → confirma se a sessão ainda vale
APK ──► POST /api/instagram/refresh   → estende o token por ~60 dias
```

O App Secret só existe no servidor. O `state` do OAuth é aleatório por
tentativa (32 bytes) e é conferido no retorno — um `code` com `state` errado é
descartado sem ser trocado.

Detalhes completos em [`docs/INSTAGRAM-LOGIN-CORRECAO.md`](../docs/INSTAGRAM-LOGIN-CORRECAO.md).
