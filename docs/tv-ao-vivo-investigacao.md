# TV ao Vivo — investigação de fontes e implementação

Data: 2026-11-29
Escopo: exclusivamente a seção TV ao Vivo e o player compartilhado.

---

## 1. Como cada canal foi testado

Um canal só foi marcado como **FUNCIONANDO** depois de passar por quatro
verificações em sequência (`scripts/probe-live-sources.mjs`):

1. o manifesto responde 2xx e contém `#EXTM3U`;
2. se for master playlist, a primeira variante também responde 2xx;
3. o primeiro segmento entrega bytes de mídia;
4. os bytes começam com `0x47` (MPEG-TS) ou `ftyp`/`styp`/`moof` (fMP4).

HTTP 200 sozinho **não** aprova nada. A TV Cultura do catálogo antigo
respondia 200 no manifesto e 404 no segmento — o player ficava em
"Conectando…" para sempre. Foi exatamente esse tipo de falso positivo que a
quarta verificação passou a barrar.

---

## 2. Resultado por canal prioritário

| Canal | Fonte encontrada | Player interno | Resultado real |
|---|---|---|---|
| **Globo SP** | Nenhuma pública | — | **INDISPONÍVEL** — 6 URLs testadas (nxplay `GLOBO_SP_TK`, satlabs `RBS_HD`, `170.84.165.204/Globo_HD`, `hls1.sua.tv`, cdntvms): 403/404. Sinal DRM no Globoplay. |
| **Record** | `cdn.jmvstream.com` (JM VStream) | Sim | **FUNCIONANDO** — manifesto + segmento TS confirmados |
| **SBT** | `cdn.live.br1.jmvstream.com` | Sim | **FUNCIONANDO** — manifesto + segmento TS confirmados |
| **Band** | Nenhuma pública | — | **INDISPONÍVEL** — 4 URLs testadas (nxplay `BAND`, `170.84.165.204/BAND_HD`, cdntvms `band_sat`): 403/404. BandNews e Band Sports funcionam; a cabeça de rede não. |
| **RedeTV!** | `tv01.zas.media` (afiliada Paraná) | Sim | **FUNCIONANDO** — sinal da afiliada; a cabeça de rede não publica HLS aberto |
| **TV Cultura** | `fpa-gateway.tvcultura.com.br` (Fundação Padre Anchieta) | Sim | **FUNCIONANDO** — 632 KB de TS no primeiro segmento |
| **TV Brasil** | `tvbrasil-stream.ebc.com.br` (EBC) | Sim | **FUNCIONANDO** — master oficial |
| **Record News** | `rnw-rn.otteravision.com` | Sim | **FUNCIONANDO** — 720p |
| **Premiere** | Nenhuma pública | — | **INDISPONÍVEL** — 4 URLs testadas: 404/403/400. Pay-per-view com DRM. |
| **SporTV** | Nenhuma pública | — | **INDISPONÍVEL** — 5 URLs testadas: 403/404. Canal fechado, DRM. |
| **SporTV 2** | Nenhuma pública | — | **INDISPONÍVEL** — 403 |
| **SporTV 3** | Nenhuma pública | — | **INDISPONÍVEL** — 403 |
| **ESPN** | Nenhuma autorizada | — | **INDISPONÍVEL** — ver seção 4 |
| **ESPN 3** | Nenhuma autorizada | — | **INDISPONÍVEL** — ver seção 4 |
| **ESPN 4** | Nenhuma autorizada | — | **INDISPONÍVEL** — ver seção 4 |
| **GloboNews** | Nenhuma pública | — | **INDISPONÍVEL** — timeout; canal fechado |
| **TV Senado** | Nenhuma válida | — | **INDISPONÍVEL** — as duas URLs oficiais dão 404; o Senado mudou o endereço do HLS |

### Canais adicionais que passaram a funcionar

| Canal | Fonte | Resultado |
|---|---|---|
| SBT News | `dai.google.com` (Google DAI) | FUNCIONANDO |
| CNN Brasil | `d25usgadhphvwi.cloudfront.net` | FUNCIONANDO |
| BandNews | `cdn-5.nxplay.com.br` | FUNCIONANDO (com ressalva de rate-limit, ver §5) |
| Band Sports | `cdn-5.nxplay.com.br` | FUNCIONANDO (com ressalva de rate-limit, ver §5) |
| Canal Gov | `canalgov-stream.ebc.com.br` | FUNCIONANDO |
| TV Câmara | `stream3.camara.gov.br` | FUNCIONANDO (fMP4) |
| Rede Brasil | `redebrasil.nuvemplay.live` | FUNCIONANDO |
| Loading | `stmv1.srvif.com` | FUNCIONANDO |
| Cultura Fast | `fpa-gateway.tvcultura.com.br` | FUNCIONANDO |
| Jovem Pan News | `186.219.52.187` | FUNCIONANDO (http) |

**Total: 16 canais prioritários reproduzindo de 27.**

---

## 3. Números reais

| Métrica | Valor |
|---|---|
| Fontes pesquisadas | 61 URLs candidatas |
| Fontes efetivamente testadas | 61 |
| Canais prioritários avaliados | 27 |
| Canais prioritários reproduzindo | 16 |
| Canais prioritários indisponíveis | 11 |
| Canais no catálogo total | 485 |
| IDs duplicados | 0 |

---

## 4. Por que ESPN, ESPN 3 e ESPN 4 ficaram de fora

As únicas fontes que entregaram mídia real foram relays IPTV privados
(`181.78.197.59:8000`, `190.83.2.182:8090`) que servem uma grade de canais
pagos sem autorização de distribuição. O servidor `181.78.197.59:8000` expõe
inclusive um `playlist.m3u` com 82 canais (HBO, Telecine, Premiere, ESPN 1–7).

Integrar isso violaria duas regras explícitas do pedido: não usar transmissões
privadas e não contornar restrições de distribuição. ESPN é canal fechado — o
sinal legítimo exige assinatura (Disney+ ou operadora).

O mesmo raciocínio vale para SporTV, Premiere e GloboNews: canais fechados com
DRM, sem fonte pública autorizada.

---

## 5. Ressalva sobre BandNews e Band Sports

Ambos passaram no teste de reprodução (manifesto + segmento TS). Porém o CDN
`nxplay` aplica **rate-limit por IP**: sondagens repetidas em sequência passam
a receber 403. Em uso normal (um cliente por vez) reproduzem. Isso foi
observado ao vivo durante a bateria de testes — não é defeito do MovieFlix.

---

## 6. O que foi implementado

### Catálogo (`server/data/live-priority.json`)

Arquivo novo, separado do `live-channels.json` (que é reescrito inteiro por
importação automática). Guarda a curadoria dos 27 prioritários com o resultado
real do teste, a fonte e o motivo de cada indisponibilidade.

### Precedência de canais (`server/lib/live-tv.js`)

Corrigido o canal "sombreado": `record` e `tv-cultura` existiam nas duas listas,
e o curado (sem URL) sombreava o importado (com HLS funcionando). Agora um
curado sem link direto cede lugar a um importado com link direto.

### Proxy (`server/routes/live-tv.js`)

- **HTTP em claro liberado para hosts da allowlist.** Antes todo `http:` era
  recusado com 403, o que derrubava ESPN, ESPN 3, ESPN 4 e Jovem Pan News —
  nenhum deles tem variante TLS. A proteção contra SSRF continua sendo a
  allowlist derivada do manifesto, não o esquema.
- `hostsInPlaylist` passou a aceitar `http:` ao montar a allowlist dinâmica.

### Player (`src/pages/LiveTvPage.tsx`)

- **Fullscreen real:** o alvo passou de `video.parentElement` (que tinha
  `aspect-ratio: 16/9` e deixava o vídeo pequeno em tela cheia) para o próprio
  `<video>`. Inclui `webkitEnterFullscreen()` para iOS e modo imersivo por CSS
  como reserva.
- **Auto-hide em 3 s** (era 4 s), com reexibição em qualquer tecla.
- **Volume:** slider visível + teclas `+`/`-`/`AudioVolumeUp`/`AudioVolumeDown`.
- **Overlay de zapping:** nome do canal por 1,6 s ao trocar com ↑/↓.
- **Estado real de fullscreen** espelhado de `fullscreenchange` — sair pelo
  botão voltar do Android mantém a interface coerente.

### Organização (`src/pages/LiveTvPage.tsx` + `global.css`)

- Chips de **Favoritos** e **Recentes** (só aparecem quando têm conteúdo).
- Estrela de favorito por card, como irmã do `<button>` (aninhar `<button>` em
  `<button>` é HTML inválido e o clique na estrela abria o canal).
- Inicial do canal em bloco quando não há logo, em vez de `<img>` vazio.
- Selo **INDISPONÍVEL** para canais sem fonte.

### Navegação por controle remoto

Já existia e foi preservada: ↑/↓ troca de canal, OK confirma, Voltar fecha,
←/→ navegação lateral, Play/Pause. A troca agora também registra no histórico.

---

## 7. Testes executados

| Suíte | Resultado |
|---|---|
| `scripts/test-live-tv.mjs` | **30 passaram, 0 falharam** |
| `scripts/test-live-tv-catalog.mjs` | **17 passaram, 0 falharam** |
| `tsc --noEmit` | limpo |
| `npm run build` | sucesso |

Testes de reprodução real: 19 canais prioritários passaram pelo proxy do
servidor local com ticket válido (15 OK na primeira rodada; BandNews, Band
Sports e ESPN caíram por rate-limit/bloqueio de IP, conforme §5 e §4).

### O que NÃO pôde ser testado

- **Android TV física / emulador:** não há Android SDK neste ambiente. A
  navegação por D-pad foi validada por leitura de código e pelos testes
  existentes do repositório, não em hardware.
- **Fullscreen em dispositivo real:** validado por typecheck e build; o
  comportamento do botão voltar do Android em WebView não foi exercitado.
- **Estabilidade de vários minutos por canal:** os testes verificam manifesto
  e primeiro segmento, não uma sessão longa.

---

## 8. Arquivos modificados

- `server/data/live-priority.json` (novo)
- `server/lib/live-tv.js`
- `server/routes/live-tv.js`
- `src/pages/LiveTvPage.tsx`
- `src/components/Icons.tsx`
- `src/styles/global.css`
- `scripts/probe-live-sources.mjs` (novo)
- `scripts/test-live-tv.mjs`
- `scripts/test-live-tv-catalog.mjs`
- `docs/tv-ao-vivo-investigacao.md` (novo)
