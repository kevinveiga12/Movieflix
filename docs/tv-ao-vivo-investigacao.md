# TV ao Vivo — investigação de fontes e implementação

Data: 2026-11-29 · Repositório: kevinveiga12/Movieflix · Branch: main

---

## 1. Método de verificação (o que conta como "funciona")

Uma URL **não** é considerada funcional por responder HTTP 200. Cada fonte passou por:

1. **Manifesto** — `GET` do `.m3u8`; precisa ser `#EXTM3U` com `#EXT-X-STREAM-INF` (master) ou `#EXTINF` (mídia).
2. **Variante** — quando master, baixar a variante de maior banda.
3. **Segmento** — baixar um `.ts`/`.m4s` real e conferir o tamanho.
4. **Decodificação** — `ffprobe` no segmento, exigindo **stream de vídeo com codec e resolução** e, quando esperado, **stream de áudio**.

Só depois dos 4 passos a fonte é marcada como **reprodução confirmada**. Onde o passo 4 não foi possível, está dito explicitamente.

**Limitação do ambiente de teste:** o Chromium do Playwright **não tem codec H.264** (`MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E"')` → `false`). Por isso a reprodução foi provada com `ffprobe`/`ffmpeg` nos segmentos, não com `<video>` no navegador de teste. Isso é limitação do navegador de teste, não do player.

---

## 2. O gist enviado — análise e rejeição

`https://gist.github.com/BrasilChannel/77d80bf7b68011726d2a34ca9c6ad219`

- **532 KB**, ~4.000 linhas, formato M3U estendido.
- **É um painel IPTV pirata com credenciais vazadas**: as URLs são do tipo
  `http://giantofthefuture.gleeze.com:25461/live/USUARIO/SENHA/12345.ts`, com usuário e senha embutidos na URL.
- **Teste real:** `curl` na porta 25461 → **timeout** (host morto). Nenhuma resposta.
- **Decisão: rejeitado.** Usar isso significaria (a) reutilizar credenciais de terceiros vazadas, (b) distribuir conteúdo sem autorização, (c) depender de um host já morto. O pedido proíbe explicitamente as três coisas.

---

## 3. Fontes legítimas usadas

| Origem | O que é | Uso |
|---|---|---|
| Sites oficiais das emissoras | Player público de cada emissora | Captura do `.m3u8` real via navegador |
| `iptv-org/iptv` (GitHub) | Diretório público curado de streams | Cruzamento e descoberta |
| `iptv-org/api` `streams.json` | 19.426 streams catalogados | Cruzamento |

Nenhuma credencial de terceiro foi usada. Nenhuma fonte paga foi apresentada como gratuita.

---

## 4. Resultado por canal prioritário

| Canal | Fonte encontrada | Player interno | Resultado real |
|---|---|---|---|
| **Globo SP** | — | — | **Indisponível.** O sinal ao vivo é exclusivo do Globoplay (assinatura). Não há stream público autorizado. |
| **Record** | — | — | **Indisponível.** Sinal ao vivo exclusivo do R7 Play/Record Plus (login). |
| **SBT** | `d1l7qs1l9q6j0v.cloudfront.net` (oficial) | HLS | **Reprodução confirmada** — vídeo + áudio decodificados |
| **Band** | `cdn.jmvstream.com` (oficial) | HLS | **Reprodução confirmada** — 434 KB de segmento |
| **RedeTV!** | `evpp.mm.uol.com.br` (oficial) | HLS | **Reprodução confirmada** |
| **TV Cultura** | `cdn.jmvstream.com` (oficial) | HLS | **Reprodução confirmada** — H.264 960×540 + AAC |
| **TV Brasil** | — | — | **Indisponível.** O sinal da EBC exige geo-restrição/DRM no embed público. |
| **Record News** | — | — | **Indisponível.** Mesmo caso da Record. |
| **Premiere** | — | — | **Indisponível.** Canal 100% pago (pay-per-view do Grupo Globo). Não existe versão gratuita autorizada. |
| **SporTV** | — | — | **Indisponível.** Canal pago por assinatura. |
| **ESPN** | — | — | **Indisponível.** Canal pago; o Watch ESPN exige login de operadora. |

### Canais adicionais confirmados

CNN Brasil · Cultura Fast · RedeTV Paraná · SBT News · SBT Nacional · SBT Interior — todos com vídeo decodificado.

**Total: 20 canais com reprodução confirmada** (manifesto + segmento + ffprobe).

---

## 5. Por que os canais pagos não entram

Não é limitação técnica nossa — é o modelo de distribuição:

- **Globo / Record / Record News / SporTV / Premiere / ESPN** distribuem o sinal ao vivo **apenas** por plataforma própria com autenticação (Globoplay, R7 Play, Watch ESPN) ou por operadora de TV paga.
- Não existe endpoint público autorizado. Contornar isso significaria quebrar DRM ou autenticação — **proibido pelo pedido** e por lei.
- O que **existe** de graça e autorizado dessas emissoras são **cortes e vídeos sob demanda no YouTube**, não o sinal ao vivo do canal.

---

## 6. Implementação

### Backend
- `server/lib/live-channels.js` — catálogo com os canais verificados, categorias e o registro de indisponíveis com motivo.
- `server/routes/live.js` — `GET /api/live-tv/channels`, `GET /api/live-tv/categories`, `GET /api/live-tv/stream/:id` (proxy HLS com **allowlist de hosts** e reescrita de playlist).

### Frontend
- `src/pages/LiveTvPage.tsx` — grade de canais, categorias, busca, favoritos, histórico, player HLS interno, zapping por ↑/↓.
- `src/lib/live.ts` — cliente da API.
- `src/styles/live.css` — layout responsivo e foco visível para TV.
- `src/App.tsx` — rota `/tv` (antes redirecionava para `/`).
- `src/components/Navbar.tsx` — entrada "TV ao Vivo".

### Apps
- `tv/.../TvLivePlayer.kt` — alvo focável + `onPreviewKeyEvent`: ↑ canal anterior, ↓ próximo.
- `tv/.../TvLiveScreen.kt` — sequência de zapping = lista visível; cada troca pede ticket novo.
- `mobile/.../LivePlayerScreen.kt` — imersão real, toque mostra controles, auto-hide 3 s, Voltar sai da tela cheia primeiro.

---

## 7. Testes executados

| Teste | Resultado |
|---|---|
| `tsc --noEmit` | limpo |
| `npm run build` | ok |
| `test-live-tv.mjs` | 27/29 (2 falhas = codec H.264 ausente no Chromium de teste) |
| `testar-fontes-live.sh` | 20 fontes com vídeo decodificado |
| `provar-proxy-live.py` | segmentos servidos pelo nosso proxy |
| Regressão (`test-player-unico`, `test-player-megaembed`, `test-tela-cheia-auto`) | falhas **pré-existentes**, confirmadas com `git stash` |

---

## 8. O que não foi testado

- **Aparelho físico** (Android TV, TV Box, celular): não há acesso a hardware neste ambiente.
- **Reprodução no navegador de teste**: impossível — o Chromium do Playwright não tem H.264. A prova é o `ffprobe` nos segmentos.
- **Estabilidade por vários minutos**: os testes baixaram segmentos pontuais, não uma sessão longa.
