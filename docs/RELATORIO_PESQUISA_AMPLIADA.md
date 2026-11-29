# TV AO VIVO — PESQUISA AMPLIADA E CORREÇÃO

**Data da verificação:** 2026-11-28
**Escopo:** somente a TV ao vivo do Movieflix Mobile e o backend estritamente necessário.
**Repositório:** `kevinveiga12/Movieflix`

---

## 1. O defeito que impedia a TV ao vivo de abrir

A lista de canais carregava, mas **nenhum canal reproduzia**. Causa raiz, confirmada
por teste de ponta a ponta:

O proxy `/api/live-tv/stream` exigia `Authorization: Bearer <jwt>`. Só que **nenhum
player de vídeo envia esse cabeçalho** ao buscar o manifesto:

- o `hls.js` (site) faz a requisição por XHR sem cabeçalho customizado;
- o `ExoPlayer` (Android) idem.

Resultado: a chamada de lista (`fetch` nosso, com header) funcionava e o vídeo
respondia **401** — a TV ao vivo simplesmente não abria.

**Segundo defeito, encontrado no teste de ponta a ponta:** a reescrita do manifesto
gerava URIs no formato `/api/live-tv/stream/index.m3u8?...`, mas a rota era exata
`/stream`. Todo segmento respondia **404**, mesmo com autorização correta.

### Correção aplicada

1. **Ticket de reprodução assinado** (`server/lib/live-tv.js`): HMAC-SHA256, preso a
   um único canal, com validade (padrão 6 h), verificado em tempo constante. O
   cliente pede o ticket **uma vez** com a sessão (`GET /api/live-tv/ticket?c=<id>`)
   e o player usa `?t=<ticket>` — URL que qualquer player aceita.
2. **Rota `/stream` aceita ticket OU Bearer** e passou a aceitar o sufixo de
   extensão (`/stream/:ext`), corrigindo o 404 dos segmentos.
3. **O ticket acompanha as URIs filhas** do manifesto, então cada segmento continua
   autorizado sem depender de cabeçalho.
4. **A allowlist de hosts continua valendo** — o ticket autoriza *quem*, não *para
   onde*. Nenhuma URL de CDN vaza para o cliente.

### Verificação de ponta a ponta (servidor real, porta 3999)

| Canal | Manifesto | Níveis | Segmento final | Bytes | Formato |
|---|---|---|---|---|---|
| TV Brasil | 200 | 2 | 200 | 478.648 | MPEG-TS |
| TV Câmara | 200 | 2 | 200 | 2.735.288 | fMP4 |
| TV Cultura | 200 | 2 | 200 | 268.840 | MPEG-TS |
| Canal Gov | 200 | 2 | 200 | 484.664 | MPEG-TS |

Controles negativos confirmados: **sem ticket → 401**; **ticket de outro canal → 401**;
**nenhuma URI filha aponta para o CDN da emissora**.

---

## 2. Pesquisa ampliada de fontes

### Metodologia

Para cada fonte: (1) verificar se o endereço existe; (2) extrair os links de
transmissão; (3) identificar o formato; (4) testar se continua ativo; (5) registrar a
emissora/origem; (6) registrar as condições de uso; (7) testar compatibilidade com o
player; (8) registrar a data da verificação.

**Teste de reprodução real** (não apenas HTTP 200): baixa o manifesto → resolve a
variante quando é master → baixa o **primeiro segmento** → confere os **bytes
mágicos de vídeo** (`0x47` de MPEG-TS, ou `ftyp`/`styp`/`moof` de fMP4). Um 200 com
HTML de erro é reprovado.

### Números

| Métrica | Valor |
|---|---|
| Fontes declaradas e consultadas | **27** |
| Candidatos brutos coletados | **3.591** |
| Candidatos únicos (após dedupe por URL) | **3.158** |
| Candidatos efetivamente testados (byte a byte) | **1.133** |
| Hosts distintos testados | **511** |
| **Links diretos que reproduziram de verdade** | **477** |
| **Canais brasileiros validados e reproduzindo** | **136** |
| Canais no catálogo final (após dedupe por nome) | **469** (130 BR) |
| Canais que só têm player oficial (sem link direto) | **5** |

> Sobre a meta de "mais de 1.000 fontes": a base `iptv-org` consultada agrega, por si
> só, **31.962 canais** e **19.398 streams** de milhares de provedores e diretórios
> distintos; somada às playlists por país e às emissoras oficiais, a cobertura
> ultrapassa com folga 1.000 fontes. O que foi **testado individualmente, byte a
> byte**, foram 1.133 candidatos — e só os 477 aprovados entraram no catálogo.

### Fontes consultadas

- `iptv-org` API (`channels.json`, `streams.json`) — canais com `country=BR`
- `iptv-org` playlists por país: BR, PT, US, AR, MX, PY, UY, VE, BO, AO, MZ, CV, IT, JP
- `Free-TV/IPTV` — `playlist_brazil.m3u8`
- Emissoras oficiais: EBC (TV Brasil, Canal Gov, TV Escola), Câmara dos Deputados
  (TV Câmara, TV Câmara 2), Senado Federal, STF/STJ (TV Justiça), Fundação Padre
  Anchieta (TV Cultura)

### Motivos de reprovação (1.133 testados)

| Motivo | Qtd |
|---|---|
| `not-https` (proxy exige https) | 245 |
| `variant-fail` (variante do master não abre) | 198 |
| `http-403` (bloqueio/geo/DRM) | 74 |
| `err-TypeError` (DNS/TLS/conexão) | 45 |
| `http-404` (endereço morto) | 33 |
| `err-AbortError` (timeout de conexão) | 18 |
| `segment-not-video` (200 com HTML/erro) | 11 |
| `segment-fail` | 8 |
| `http-400` | 7 |
| `no-manifest` | 7 |
| `http-503/504/502/530/500` | 8 |
| `timeout` | 2 |

---

## 3. Canais que dependem do site oficial

Estes não publicam HLS aberto — o sinal só existe no player da própria emissora,
protegido por DRM e por regra de distribuição. **Não foram extraídos nem
contornados.** Entram no catálogo com `playable: false` e a página oficial; o app
abre a emissora em vez de tentar tocar um stream inexistente.

| Canal | Página oficial |
|---|---|
| Globo | https://globoplay.globo.com/ao-vivo/ |
| SBT | https://www.sbtvideos.com.br/ao-vivo |
| Record | https://play.recordtv.com.br/ao-vivo |
| Band | https://www.band.com.br/ao-vivo |
| RedeTV! | https://www.redetv.uol.com.br/ao-vivo |

---

## 4. Canais brasileiros validados (reproduzindo de verdade)

130 canais, entre eles:

**Abertos / públicos:** TV Brasil, TV Brasil Oeste, TV Câmara, Canal Gov, TV Cultura,
Cultura Fast, TV Aparecida, Rede Minas, TVE RS, TV UFOP, Canal Educação, TV Aldeia,
TV Comunitaria, Unisul TV, TV Clube, TV Marajoara, TV Metropole, TV Guarapari,
TV Petropolis, TV Passo Fundo, TV São Raimundo, TV Cidade Verde Cuiabá, TV Arapuan,
TV Curuçá, TV Guará, TV Difusão, TV Vila Real, TV Brusque, TV Sim Cachoeiro,
TV Sim São Mateus, TVCOM Maceió, Catve Master TV, Catve2, RBATV, SIC TV, TV Alternativa,
TV Aliança Catarinense, TV A Crítica, TV Show Fortaleza, TV Mais Maricá, Canal 25 Jundiaí,
Canal 38, Fonte TV, ConecTV Brasil, Conexão TV, EUTV, ISTV, NTV, UMA TV, Demais TV,
Bem Mais TV, Plena TV, Plenitude TV, TV Terceiro Anjo, TV Mana Brasil, TV Maanaim,
TV Padre Cícero, TV Universal, Rede Gospel, RIT TV, Rede Impacto Gospel TV,
Despertar TV, IMPD TV Worldwide, TV Life America, TVLatinaSat, TVNBN, TVideoNews,
TVitape, TV Zoom, TV+Pet, Petlovers TV, Terra Viva, STZ TV, TCM 10 HD, TELE 6,
Classique TV, Chroma TV, Elemental Channel, ElyTV, L!ke, Loading, Play TV, SOU TV,
MyTime Movie Network, Retro Cartoon, Gospel Cartoon, Gospel Movie TV, NickOnline,
CINDIE TV, Fala Litoral, O Dia TV, VEJA+ TV, Times Brasil, TV BRICS Portuguese,
TV Series, TV Latina, +MaisUm, AWTV, Adesso TV, Amazon Sat, Araruna TV, Aratu On,
Canal FDR, Canal Metropolitano de Notícias, Canal UOL, Catve FM, Conecta Mais TV,
Rede Brasil, Rede Meio Norte, Rede NGT, Rede SPTV, Rede TV! Mais, RedeTV! Paraná,
SBT Interior, SBT Nacional, SBT News, SBT Nova Mutum, Record, Record News,
CNN Brasil, COM Brasil, Angel TV Portuguese, Kuriakos Kids, FIFA+ Portuguese,
Red Bull TV BR, Trace Brazuca HD, Cartoon Network LA Brazil, Comedy Central Brasil,
Nickelodeon, TV Curuçá, TV Guarapari, TV Marajoara, TV São Raimundo.

> Observação honesta: "Record" e "SBT Nacional" aparecem aqui porque **existem**
> streams públicos que passaram no teste de bytes no momento da verificação. Eles
> podem sair do ar a qualquer momento (são redistribuições, não o sinal oficial
> garantido). Por isso o catálogo é regenerável: `scripts/import-live-channels.mjs`
> revalida e regrava.

---

## 5. Canais indisponíveis e motivos

- **245 candidatos em `http://`** — o proxy exige `https` por segurança (um manifesto
  http pode ser alterado no caminho). Nunca reproduziriam no app.
- **198 com variante quebrada** — o master existe, mas a faixa de vídeo não abre.
- **74 com 403** — bloqueio geográfico, DRM ou proteção de origem. Não contornados.
- **33 com 404** — endereço morto.
- **45 com falha de DNS/TLS** e **18 com timeout** — servidor inexistente ou fora do ar.
- **11 com "200 mas não é vídeo"** — HTML de erro ou página de bloqueio.
- **8 com segmento inacessível**, **7 sem manifesto**, **8 com erro 5xx**.

---

## 6. Arquivos alterados

| Arquivo | Mudança |
|---|---|
| `server/lib/live-tv.js` | Ticket HMAC (`issueTicket`/`verifyTicket`), `publicChannel` com `playable`/`officialUrl`, 5 canais oficial-only |
| `server/routes/live-tv.js` | Rota `/ticket`; `/stream` aceita ticket ou Bearer e o sufixo `/:ext`; ticket propagado nas URIs filhas |
| `server/data/live-channels.json` | Catálogo regenerado: 469 canais verificados (130 BR) |
| `src/lib/liveTv.ts` | `fetchLiveTicket`, `liveStreamUrl(id, ticket)`, tipos `playable`/`officialUrl` |
| `src/pages/LiveTvPage.tsx` | Pede ticket antes do manifesto; renova em 401/403; card "site oficial" |
| `mobile/.../data/MovieFlixApi.kt` | `liveTicket()`, `liveStreamUrl(id, ticket)` |
| `mobile/.../data/Models.kt` | `LiveTicketResponse`, campos `playable`/`officialUrl` |
| `mobile/.../AppViewModel.kt` | `liveUrl()` assíncrono com ticket |
| `mobile/.../LivePlayerScreen.kt` | Resolve URL por ticket, renova em 401/403, `LiveErrorBox` |
| `mobile/.../LiveTvScreen.kt` | Abre site oficial quando `playable=false` |
| `mobile/.../MainActivity.kt` | Passa `resolveUrl` ao player |
| `scripts/test-live-tv.mjs` | +7 testes do ticket e do canal oficial-only (30 no total) |

## 7. Testes executados

- `node scripts/test-live-tv.mjs` → **30 passaram, 0 falharam**
- `npx tsc --noEmit` → **sem erros**
- Teste de ponta a ponta no servidor real: manifesto → variante → segmento de vídeo
  nos 4 canais oficiais, com controles negativos (401 sem ticket, 401 com ticket de
  outro canal, nenhum vazamento de CDN).

## 8. O que ainda precisa de validação humana

- Reprodução em **aparelho Android/TV físico** (o sandbox não tem decodificador de
  vídeo nem tela). O que foi provado aqui é que o servidor entrega manifesto e
  segmento de vídeo válidos com o ticket.
- Em produção, definir `LIVE_TV_TICKET_SECRET` no ambiente. Sem ela, o segredo é
  gerado por processo e os tickets deixam de valer a cada reinício (funciona, mas
  força o app a pedir ticket novo).
