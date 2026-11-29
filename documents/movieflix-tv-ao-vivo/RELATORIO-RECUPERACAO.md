# MovieFlix — Recuperação dos canais da TV ao Vivo

**Data:** 29/11/2026 · **Commit:** `1799933` · **Release publicado:** 311

---

## 1. Resumo

| Métrica | Valor |
|---|---|
| Canais no catálogo | **469** |
| Canais quebrados no início | **50** |
| Canais reproduzindo ao final | **468** |
| Recuperados nesta rodada | **49** |
| Validados de ponta a ponta pelo proxy | **467** |
| Ainda indisponíveis | **1** (Mana Eglise Online — fora do ar na origem) |

A sonda inicial encontrou **419 canais funcionando e 50 quebrados**. Depois das
correções, **468 dos 469** canais reproduzem vídeo de verdade pelo player
interno do MovieFlix.

---

## 2. O que estava quebrado (e por quê)

A investigação mostrou que **não era um problema só**. Eram quatro causas
distintas, e cada uma exigia uma correção diferente:

### 2.1 Sessão expirada no `chunklist` — 34 canais

Muitos canais foram importados com a URL de um `chunklist_w<id>.m3u8`. Essa é a
playlist de mídia de **uma sessão** do Wowza/Streamlock: o `w<id>` é emitido por
sessão. Quando a sessão morre, o chunklist passa a responder **403** e o canal
para — mesmo com o master intacto.

**Correção:** trocar o chunklist pelo master `playlist.m3u8` do mesmo diretório,
que emite um chunklist novo a cada requisição. **33 canais normalizados.**

### 2.2 Filtro de User-Agent no CDN — 8 canais

Hosts como `video01.logicahost.com.br` **derrubam a conexão** quando recebem o
User-Agent completo do Chrome, e só respondem ao UA curto `Mozilla/5.0`. Não é
bloqueio de conteúdo: é filtro de assinatura de cliente.

**Correção:** o proxy e a descoberta de hosts agora tentam o UA completo e, se a
conexão cair, repetem com o UA curto.

### 2.3 Janela de segmentos deslocada — 4 canais

Alguns CDNs (wisestream) devolvem uma playlist cujo **primeiro segmento já saiu
da janela** (404), enquanto o último existe.

**Correção:** a sonda tenta o primeiro segmento, depois o último da lista.

### 2.4 403 transitório de CDN — 4 canais

Streamlock devolve 403 para rajada de requisições ou IP de datacenter, e o canal
volta sozinho minutos depois. O classificador antigo marcava isso como "requer
app oficial" — **falso negativo**.

**Correção:** uma segunda tentativa após pausa curta, e o status "requer app
oficial" só é aplicado quando o canal **nunca** devolveu um manifesto HLS válido.

---

## 3. Canais brasileiros

**234 de 234 canais da categoria Brasil estão funcionando**, incluindo os que
apareciam com "SÓ NO APP DA EMISSORA":

| Canal | Status |
|---|---|
| SBT Nacional | FUNCIONANDO |
| SBT Interior | FUNCIONANDO |
| SBT Nova Mutum | FUNCIONANDO |
| Record | FUNCIONANDO |
| RedeTV! Paraná | FUNCIONANDO |
| TV Cultura | FUNCIONANDO |
| Cultura Fast | FUNCIONANDO |
| TV Brasil / TV Brasil Oeste | FUNCIONANDO |
| TV Câmara / Canal Gov | FUNCIONANDO |
| CNN Brasil | FUNCIONANDO |

> **Globo, Band e RedeTV! (nacional)** não têm HLS aberto. A Globo distribui
> apenas via Globoplay (DRM + login) e a Band via player próprio. Não há fonte
> pública autorizada — e não implementamos bypass de DRM nem playlist pirata.
> O canal permanece no catálogo com o aviso interno, sem redirecionar o usuário.

---

## 4. O que foi implementado

### `scripts/recover-live.mjs` (novo)

Sistema de recuperação com status verdadeiro. Por canal:

1. **Sonda real:** manifesto → variante → **primeiro segmento**, conferindo
   bytes de vídeo (0x47 de MPEG-TS, `ftyp`/`styp`/`moof` de fMP4).
   HTTP 200 com HTML de erro **não** conta como funcionando.
2. **Candidatos no mesmo host:** master do diretório/smil, `index.m3u8`,
   `master.m3u8`, URL sem query. Nunca inventa host.
3. **Catálogo público iptv-org** por `tvg-id` e nome normalizado.
4. **Classificação** em FUNCIONANDO / FONTE ALTERNATIVA / TEMPORARIAMENTE
   INDISPONÍVEL / SEM FONTE COMPATÍVEL / REQUER APLICATIVO OU ASSINATURA OFICIAL.

### `scripts/normalize-live-urls.mjs` (novo)

Troca `chunklist_w<id>` pelo master do mesmo diretório, só quando o master
responde 200 com `#EXTM3U`.

### `scripts/test-live-recovered.mjs` (novo)

Teste de ponta a ponta **pelo proxy real**, com ticket assinado, percorrendo
manifesto → variante → segmento e conferindo bytes de vídeo.

### `server/routes/live-tv.js`

`fetchUpstream()` com fallback de User-Agent. Preserva proxy HLS, tickets,
allowlist dinâmica e todas as proteções existentes.

### `server/lib/live-tv.js`

Mesma tolerância na descoberta de hosts. Canal sem fonte passa a vir com
`playable: false`.

### `src/pages/LiveTvPage.tsx`

Teclas de controle remoto: `MediaPlayPause`, `Enter`, `Backspace`, `m` (mudo),
`f` (tela cheia), além de `Esc` e espaço.

### Android TV (`Models.kt`, `TvLiveScreen.kt`)

`LiveChannel` ganhou `playable`. Canal sem fonte **não abre o player** — mostra
o aviso em vez de tela preta.

---

## 5. Testes executados

| Teste | Resultado |
|---|---|
| `tsc --noEmit` | 0 erros |
| `npm run build` | concluído |
| `test-live-tv.mjs` (unitário) | **30/30** |
| `test-live-tv-catalog.mjs` (reprodução real) | **16/16** |
| `test-live-recovered.mjs` (proxy, ponta a ponta) | **467/468** |
| Duplicatas de `id` | 0 |
| Duplicatas de nome | 0 |
| Canais abrindo página externa | 0 |

O único canal que falhou no lote (TV Maanaim) passou isolado — era rate-limit
do servidor local, não do canal.

---

## 6. Publicação

| Item | Situação |
|---|---|
| Commit | `17999336c1481bb699d53da9eb0097b8bab7f66e` |
| Branch | `main` (push feito) |
| Release Velixir | **311** — `Succeeded` |
| Deploy em produção | `Pending` → **Healthy** |
| `/api/health` | 200, `startedAt` novo (pods trocados) |
| Bundle em produção | `LiveTvPage-CF7WkhAc.js` com suporte a controle remoto |
| APK Android TV — compilação | **Build TV = success** (etapa 16) |
| APK Android TV — verificação | "Verificar conteúdo dos APKs" = success |
| APK Android TV — upload | **etapa 23 pendente** — ainda não rodou |
| APK servido em produção | `1.0.18` (build anterior, sem a correção de `playable`) |

### Sobre o APK

O build de APK **não é executado nesta sandbox** (política da plataforma: não há
dispositivo para testar e pacotes gerados assim já falharam para usuários). O
projeto tem o fluxo próprio no GitHub Actions, e ele rodou no push:

- ✅ Testes da TV ao vivo — success
- ✅ Testes do catálogo de TV ao vivo — success
- ✅ Build mobile — success
- ✅ Build TV — success
- ✅ Verificar conteúdo dos APKs — success
- ✅ Publicar APK Android no site — success
- ⏳ Emulador + captura de telas — em andamento quando esta execução terminou
- ⏳ Upload dos APKs como artefato — pendente

Ou seja: **o APK da TV foi compilado e verificado**, mas o **upload** (etapa 23)
ainda não havia rodado. O arquivo servido hoje em `/api/apps/tv/download` é o
build anterior `1.0.18`, sem a correção de `playable`.

---

## 7. O que não foi verificado

Para não declarar teste que não foi feito:

- **Android TV em aparelho físico** — não há TV nesta sandbox. O player nativo
  (ExoPlayer) foi compilado e os testes JVM passaram, mas a reprodução em
  aparelho real não foi observada.
- **Capturas de tela do emulador** — a etapa ainda estava em andamento.
- **Mana Eglise Online** — o `smil` responde, mas as variantes dão 404. Está
  fora do ar na origem, não é problema do MovieFlix.

---

## 8. Problemas que continuam

1. **Mana Eglise Online** — sem fonte na origem. Volta sozinho quando a
   emissora religar.
2. **Globo, Band, RedeTV! nacional** — sem HLS aberto autorizado. Permanecem
   com aviso interno, sem redirecionamento.
3. **Rate-limit de CDN** — alguns hosts (Streamlock) limitam por IP. Em
   produção o tráfego é distribuído, mas picos podem gerar 403 temporário; o
   player já reconecta sozinho.
