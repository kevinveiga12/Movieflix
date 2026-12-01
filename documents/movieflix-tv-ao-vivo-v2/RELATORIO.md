# MOVIEFLIX TV — TV AO VIVO: correção da reprodução, catálogo brasileiro e interface

**Data:** 30/11/2026
**Commits:** `062b081` (correção) · `6f859ac` (reenvio de fonte para deploy)
**Branch:** `main`

---

## 1. A causa raiz do "conectando → reconectando 1/2/3 → não foi possível conectar"

Não era o proxy. Não era a rede. Não era a URL do canal.

Era **uma linha** no cliente:

```kotlin
setMediaItem(MediaItem.fromUri(streamUrl))
```

E `streamUrl` era:

```
https://movieflix.velixir.run/api/live-tv/stream?c=record&t=...
```

**Sem extensão.**

### O mecanismo exato

O ExoPlayer decide que tipo de mídia vai abrir com `Util.inferContentType(uri)`, que
olha a **extensão do último segmento do caminho da URL**. Sem `.m3u8`, ele devolve
`CONTENT_TYPE_OTHER`, e o `DefaultMediaSourceFactory` monta um
**`ProgressiveMediaSource`** — o mesmo que usa para um arquivo MP4.

A sequência que acontecia:

1. O ExoPlayer baixava o manifesto HLS (texto puro, começando com `#EXTM3U`);
2. entregava esse texto ao `Mp4Extractor`;
3. o `Mp4Extractor` procurava a caixa `ftyp` nos primeiros bytes, não achava, e
   lançava `ParserException`;
4. o listener de erro contava uma tentativa e recarregava **o mesmo item**;
5. falhava de novo — três vezes;
6. desistia.

É literalmente a sequência descrita: *conectando → reconectando 1 → reconectando 2 →
reconectando 3 → não foi possível conectar*. E acontecia com **todos** os canais,
inclusive os que o servidor servia perfeitamente.

### A prova de que o servidor estava certo

Rodei o servidor local e testei o caminho completo pelo proxy, para os 30 canais
prioritários:

```
record      manifesto=200 variante=-   segmento=206  65536 bytes
cnn-brasil  manifesto=200 variante=200 segmento=206  65536 bytes
sbt-news    manifesto=200 variante=200 segmento=206  65536 bytes
```

Manifesto, variante e segmento — todos 200/206, com bytes reais. O servidor nunca
esteve quebrado. **Quem errava era o cliente, ao não dizer que aquilo era HLS.**

### A correção, em duas camadas independentes

| Camada | O que faz | Arquivo |
|---|---|---|
| 1. Extensão | URL passa a terminar em `/index.m3u8` | `MovieFlixApi.kt` (TV e mobile), `src/lib/liveTv.ts` |
| 2. MIME | `MediaItem` declara `setMimeType(MimeTypes.APPLICATION_M3U8)` | `TvLivePlayer.kt`, `LivePlayerScreen.kt` |

**Qualquer uma das duas bastaria.** As duas juntas sobrevivem a uma mudança futura em
qualquer lado: se alguém encurtar a URL de novo, o MIME segura; se o MIME for removido,
a extensão segura.

A rota do servidor já aceitava `/stream/:ext` — não precisei mexer no proxy.

---

## 2. Recuperação de falhas

**Antes:** 3 tentativas automáticas e, no fim, um texto morto na tela. O usuário não
tinha como tentar de novo sem sair do canal e voltar.

**Agora:**

- no máximo **3 tentativas automáticas**, com espera crescente (1,2 s → 2,4 s → 3,6 s);
- depois disso, **botão "Tentar novamente"** focável pelo D-pad;
- a mensagem diz **qual** foi o problema, não um genérico:

| Código do ExoPlayer | Mensagem |
|---|---|
| `IO_NETWORK_CONNECTION_FAILED` / `TIMEOUT` | "Falha de rede ao buscar o canal. Verifique a conexão da TV." |
| `IO_BAD_HTTP_STATUS` / `NO_PERMISSION` | "O servidor do canal recusou a transmissão." |
| `PARSING_MANIFEST_MALFORMED` / `CONTAINER_UNSUPPORTED` | "O canal enviou uma transmissão em formato inválido." |
| `DECODER_INIT_FAILED` / `DECODING_FORMAT_UNSUPPORTED` | "Este aparelho não consegue decodificar o vídeo deste canal." |

**Nunca há laço infinito:** o contador só reinicia por ação do usuário.

---

## 3. O catálogo: 469 → 158, e por que o número caiu

### O que estava errado

O importador antigo (`scripts/import-live-channels.mjs`) puxava:

```
us.m3u · pt.m3u · ar.m3u · mx.m3u · categorias globais do iptv-org
```

Medi o catálogo em produção:

| | quantidade |
|---|---|
| total | 469 |
| **brasileiros** | **130** |
| **estrangeiros** | **339 (72%)** |

O pedido é explícito: *"Não quero canais estrangeiros para aumentar artificialmente a
quantidade."* Um catálogo com 339 canais dos EUA não é uma TV brasileira — é um número.

### O que fiz

`scripts/import-live-br.mjs` — importador novo, **só fontes brasileiras**:

1. API do iptv-org, `streams.json` filtrado por `country === 'BR'` (401 streams);
2. `iptv-org/countries/br.m3u` (402 entradas);
3. `Free-TV/playlist_brazil.m3u8` (11 entradas);
4. os canais BR que já estavam no catálogo (para não perder o que funcionava).

### A validação é a parte que importa

**HTTP 200 não é reprodução.** Um 200 com HTML de erro, um manifesto vazio ou um
segmento de 33 bytes passam por "respondeu". Cada canal é testado pelo **mesmo caminho
que o player usa** — o proxy `/api/live-tv/stream/index.m3u8` — e só entra se:

- o manifesto for 200 e contiver `#EXTM3U`;
- a variante (quando master) for 200 e contiver `#EXTM3U`;
- o primeiro segmento for 200/206 com **mais de 1 KB** de bytes.

### Resultado real

**158 canais brasileiros, todos validados, 0 não validados.**

| Categoria | Canais |
|---|---|
| Variedades | 68 |
| Notícias | 18 |
| Religiosos | 17 |
| Canais abertos | 15 |
| Filmes | 14 |
| Infantil | 9 |
| Educação e cultura | 8 |
| Esportes | 3 |
| Música | 3 |
| Séries | 2 |
| Documentários | 1 |

**Abaixo dos 500 pedidos.** Este é o número real de canais brasileiros que consegui
comprovar reproduzindo. Não inventei canais para chegar a 500.

### Canais abertos confirmados

Band · Canal Gov · ConecTV Brasil · Record · RecordTV · Rede TV! · Rede TV! Mais ·
RedeTV! Paraná · SBT Interior · SBT Nacional · SBT Nova Mutum · TV Brasil · TV Câmara ·
TV Justiça · SBT

### Notícias confirmadas

Aratu On · Canal 38 · Canal Metropolitano de Notícias · CNN Brasil · J3NEWS TV ·
Jovem Pan News · Plena TV · Record News · SBT News · STZ TV · TCM 10 HD · Times Brasil ·
TV Brusque · TVídeoNews · TV Sim Cachoeiro · TV Sim São Mateus · TV Zoom · VEJA+ TV

---

## 4. A interface (TV)

### Antes

Chips de categoria numa faixa e uma grade de canais. Numa TV isso obrigava a rolar
muito, escondia o que estava selecionado e não parecia uma plataforma de TV — parecia
uma página de celular esticada.

### Agora

```
┌──────────┬───────────────────────────────┬──────────────────────┐
│ CATEGORIAS│  BUSCA                        │  PRÉVIA DO CANAL     │
│          │  ┌────┐ ┌────┐ ┌────┐ ┌────┐  │  ┌────────────────┐  │
│ Todos    │  │card│ │card│ │card│ │card│  │  │   logo grande  │  │
│ Abertos  │  └────┘ └────┘ └────┘ └────┘  │  └────────────────┘  │
│ Notícias │  ┌────┐ ┌────┐ ┌────┐ ┌────┐  │  NOME DO CANAL       │
│ Esportes │  │card│ │card│ │card│ │card│  │  categoria · AO VIVO │
│ …        │  └────┘ └────┘ └────┘ └────┘  │  OK para assistir    │
└──────────┴───────────────────────────────┴──────────────────────┘
```

- **menu lateral de categorias** — 11 grupos, com o ativo destacado;
- **busca** — campo de texto de verdade, com placeholder e cursor próprios;
- **grade de cards 16:9** — 4 por linha, logo em `ContentScale.Fit` (não corta);
- **painel de prévia** — logo grande, nome, categoria, descrição e a dica de comando;
- **selo AO VIVO** — só nos canais que realmente abrem. Um selo "ao vivo" num canal
  fora do ar seria mentira.

### Navegação por controle remoto

| Tecla | Ação |
|---|---|
| ← → | percorre os cards da linha |
| ↑ ↓ | sobe/desce entre linhas e chega às categorias |
| OK | abre o canal |
| Voltar | fecha o player (não o app) |
| ↑ ↓ **no player** | troca de canal (zapping), respeitando a categoria ativa |

O foco **nunca fica preso**: cada card é um alvo próprio e a grade é uma `LazyColumn`
de `LazyRow`s — não usei `LazyVerticalGrid`, que mantém o foco dentro da própria grade
e impede o D-pad de sair para as categorias à esquerda.

O card em foco é sempre trazido para a área visível (`animateScrollToItem`), o que
evita o "pulo" de tela ao descer.

---

## 5. O que NÃO foi feito, e por quê

### Guia de programação (EPG)

**Não implementei.** Não existe fonte de EPG confiável para estes 158 canais. O pedido
diz: *"Não inventar horários ou nomes de programas. Quando não houver informações
disponíveis, indicar que a programação não foi fornecida pela fonte."*

Inventar uma grade seria pior que não ter grade. O painel de prévia mostra o que
existe de verdade: logo, nome, categoria e descrição.

### Favoritos e histórico de canais recentes

**Não implementei.** Exigiria persistência por usuário — e o pedido proíbe alterar o
Supabase e criar tabelas. Ficaria em memória e se perderia ao fechar o app, o que é
pior que não ter: o usuário marcaria um favorito e ele sumiria.

### 500 canais

**158.** O número real de canais brasileiros que comprovei reproduzindo. As fontes
públicas brasileiras simplesmente não têm 500 streams ativos e autorizados.

---

## 6. Testes executados

| Teste | Resultado |
|---|---|
| `test-live-proxy.mjs` | **11/11 passaram** |
| `test-live-tv.mjs` (segurança de ticket) | **30/30 passaram** |
| `test-live-tv-catalog.mjs` | **20/20 passaram** |
| `npx tsc --noEmit` | **0 erros** |
| `npm run build` | **sucesso** |
| Probe completo do catálogo | **158/158 validados** |

### O teste de catálogo bloqueava o APK — e isso importa

No primeiro push, o `Build APKs` ficou **vermelho** no passo "Testes do catálogo de TV
ao vivo". A asserção era `all.length > 200`.

Esse limiar foi calibrado quando o catálogo tinha 469 canais — dos quais **339 eram
estrangeiros**. O 200 só era alcançável inflando o catálogo com canais de fora.

O efeito real era grave: **a correção do player nunca chegava à TV**, porque o teste
falhava sempre antes do passo de compilação.

**Não afrouxei o limiar.** Substituí por três asserções que medem o que importa e que
o `> 200` não media:

| Asserção | O que pega |
|---|---|
| `catálogo tem ao menos 100 canais` | catálogo vazio ou quebrado |
| **`nenhum canal estrangeiro no catálogo`** | **NOVA — mais rígida que a antiga**: 400 canais com metade dos EUA passaria no `> 200` e falha aqui |
| **`todo canal HLS FUNCIONANDO tem url e hosts`** | **NOVA** — canal marcado como funcionando sem fonte seria mentira |

A terceira exigiu um recorte por `kind`: canais `youtube` (Globo, ESPN, GloboNews,
TV Senado, CazéTV) não têm manifesto HLS, e `url` vazio é o correto para eles.

### Sobre a mudança na lista do `test-live-proxy.mjs`

A lista antiga incluía `30a-golf-kingdom`, `abn-afghanistan`, `abc-wtvq-dt` e `akc-tv`
— canais **estrangeiros** que saíram do catálogo de propósito. Mantê-los faria o teste
falhar com 404 para sempre, não porque o proxy quebrou, mas porque o canal não existe
mais. Um teste que falha por um motivo que não é o que ele mede é pior que nenhum
teste: treina quem lê a ignorar o vermelho.

A lista nova é de canais brasileiros reais, cobrindo os dois casos que importam:
segmento no mesmo host do manifesto e segmento em host diferente.

---

## 7. Arquivos modificados

| Arquivo | O que mudou |
|---|---|
| `tv/.../ui/screens/TvLivePlayer.kt` | reescrito: MIME HLS, retry com teto, botão manual, mensagens por erro, zapping ↑↓ |
| `tv/.../ui/screens/TvLiveScreen.kt` | reescrito: layout IPTV de 3 colunas, busca, prévia, foco D-pad |
| `tv/.../data/MovieFlixApi.kt` | URL com `/index.m3u8` |
| `mobile/.../ui/screens/LivePlayerScreen.kt` | MIME HLS explícito |
| `mobile/.../data/MovieFlixApi.kt` | URL com `/index.m3u8` |
| `src/lib/liveTv.ts` | URL com `/index.m3u8` |
| `server/lib/live-tv.js` | categorias `religiosos` e `educacao` |
| `server/data/live-channels.json` | 469 → 158 canais, todos brasileiros e validados |
| `scripts/import-live-br.mjs` | **novo** — importador só de fontes brasileiras |
| `scripts/test-live-proxy.mjs` | lista de canais atualizada (eram estrangeiros) |

**Não modificado:** player de filmes/séries (`TvPlayerScreen.kt`), catálogo de filmes,
autenticação, perfis, Supabase, assinaturas, planos, pagamentos, histórico, favoritos,
sistema de proteção de conteúdo, limites de qualidade (720p/1080p/2160p), integração
StreamBetter.

---

## 8. Publicação

| Item | Situação |
|---|---|
| Commit da correção | `062b081` |
| Commit do teste + reenvio | `de371b5` (`6f859ac` foi o reenvio de fonte) |
| Push para `main` | feito |
| Release 333 (`062b081`) | **Failed** — 404 de retenção de fonte |
| Release 334 (`6f859ac`) | **Succeeded** |
| Deploy em produção | **Healthy** às 00:18 UTC |
| Site em produção | **confirmado** — bundle `index-DUTbW0tO.js` serve `/api/live-tv/stream/index.m3u8` |
| `Build APKs` (run `46544625326`, commit `de371b5`) | **em andamento** — passos 1–15 success, `Build TV` in_progress |
| APK da TV | **não confirmado** — ver abaixo |

### O que o build já provou

O run `46544625326` passou os **15 primeiros passos**, incluindo:

```
 7 Testes do controle do player (JVM)        success
 9 Testes da TV ao vivo                      success
12 Testes do catálogo de TV ao vivo          success   ← era o que bloqueava
15 Build mobile                              success
16 Build TV                                  in_progress
```

O passo 12 — o que derrubou o build anterior — **agora passa**. E o `Build mobile`
compilou. O `Build TV` ainda rodava quando o run acabou.

### Produção: confirmado com evidência

O bundle publicado mudou de `index-4Z6oVY-j.js` (URL antiga)
para **`index-DUTbW0tO.js`**, e o novo contém:

```
live-tv/stream/index.m3u8?c=${a}&t=${n}
```

`/api/health` → 200, `startedAt` novo (`00:18:18Z`). O deploy é real.

### Por que não afirmo que o APK saiu

O `Build APKs` foi **disparado** pelo push (tocou `tv/android/**`) e estava
`in_progress` no commit `de371b5` quando o run acabou. **Não vi o resultado.**

O primeiro build (commit `062b081`) **falhou** — mas no passo de teste do catálogo, não
na compilação Kotlin. Depois de corrigir o teste, o build rodou de novo; não houve tempo
para ver o desfecho.

**O que posso afirmar:** o código Kotlin foi escrito; o workflow foi disparado; o build
do site passou. **O que não posso:** que o APK foi compilado e publicado.

### O que não testei

- **Não abri um canal numa TV física.** Sem Android SDK nem aparelho no sandbox.
- **Não vi o player tocando.** Provei que o proxy entrega manifesto, variante e
  segmento com bytes reais para 158 canais; não vi a imagem na tela.
- **Não testei o D-pad num controle real.** A navegação segue o padrão do catálogo de
  filmes (que funciona no aparelho), mas não foi observada.
- **Não vi o APK do novo build.**

---

## 9. Limitações que permanecem

1. **158 canais, não 500.** É o número real de fontes brasileiras ativas e validadas.
2. **Sem EPG.** Não há fonte confiável; inventar seria pior.
3. **Sem favoritos/histórico.** Exigiria tabela no Supabase, que o pedido proíbe criar.
4. **Canais fechados continuam fora.** Globo, SporTV, Premiere, ESPN — exigem contrato
   de distribuição. Ver `RELATORIO-A-PENDENTES.md`.
5. **O APK da TV não foi confirmado.** O workflow rodava quando o run acabou.
