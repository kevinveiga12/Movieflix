# TV Globo no MovieFlix TV — investigação e correção

**Data:** 2026-11-30 · **Commit:** `81ec734` · **Release Velixir:** 331

---

## 1. Qual era o problema

Havia **dois** problemas, e o segundo ninguém tinha visto.

### 1.1 Não existe sinal 24h aberto e autorizado

A TV Globo não publica HLS aberto. O sinal 24h existe apenas dentro do
Globoplay, e o Globoplay:

- **exige login** (conta Globo, mesmo gratuita) — a página `/ao-vivo/tv-globo/`
  responde 200 mas é uma casca de app que pede autenticação;
- **envia `x-frame-options: SAMEORIGIN`** — proíbe incorporação em iframe de
  outro domínio. Verificado com `curl -sI https://globoplay.globo.com/`.

E a própria Globo declara, em nota oficial à imprensa especializada:

> "Os canais Globo, inclusive os sinais da TV Globo e das suas afiliadas,
> precisam de autorização para serem distribuídos."

Ou seja: **não é limitação técnica nossa — é regra de distribuição.** Não há
fonte legal para reproduzir o sinal 24h da Globo dentro de um app de terceiros
sem contrato.

### 1.2 O canal aparecia DUPLICADO — e isso ninguém tinha notado

Este era o defeito real e corrigível. O catálogo monta a lista final assim:

```
prioridade (live-priority.json)  →  última palavra, vai para a FRENTE
curados   (live-tv.js)           →  base verificada à mão
importados (live-channels.json)  →  automático
```

A TV Globo existia em **duas** dessas listas:

| Lista | id | nome |
|---|---|---|
| prioridade | `globo` | Globo |
| curados | `tv-globo-yt` | TV Globo |

A deduplicação do código é **por `id`** — e os ids eram diferentes. Resultado:
o usuário via **"Globo" e "TV Globo" na mesma lista**, e as duas mostravam
"fora do ar" ao mesmo tempo. O mesmo acontecia com GloboNews (`globo-news` +
`globonews-yt`).

Para quem olha a tela, isso não parece "canal sem fonte" — parece **canal
quebrado em dobro**. Foi o que motivou o pedido.

---

## 2. Fontes investigadas

| Fonte | Resultado | Por quê |
|---|---|---|
| Globoplay `/ao-vivo/tv-globo/` | **REPROVADA** | Exige login; `x-frame-options: SAMEORIGIN` proíbe incorporação |
| Globoplay `/embed/` | **REPROVADA** | 404 — não existe rota de embed pública |
| `api.globoplay.globo.com` | **REPROVADA** | Inalcançável (http=000) |
| `g1.globo.com/ao-vivo/` | **REPROVADA** | Sem X-Frame-Options, mas é portal de notícias: nenhum manifesto, nenhum id de vídeo ao vivo |
| YouTube `@TVGlobo` | **PENDENTE** | Canal oficial existe, mas **não mantém transmissão 24h**. Verificado: `isLiveNow=false`; o vídeo de `/live` é um evento passado ("1º Festival do Estrela da Casa", `lengthSeconds=3785`) |
| YouTube `@GloboNews` | **PENDENTE** | Idem: `isLiveNow=false` |
| YouTube `@globo` | **REPROVADA** | Não é canal de TV ao vivo (vídeo de 75 s) |
| YouTube `@g1`, `@ge`, `@gshow`, `@TVGloboSP`, `@TVGloboRJ` | **REPROVADA** | 404 — não existem |
| Busca YouTube "GLOBO AO VIVO AGORA" | **REPROVADA** | Re-streams de terceiros, não oficiais. Proibido pela tarefa |
| Playlists IPTV públicas | **REPROVADA** | Origem não oficial, autorização não verificável |

**Nenhuma fonte 24h aberta e autorizada foi encontrada.** Isso é um resultado,
não uma desistência: a alternativa seria contornar DRM ou usar re-stream
pirata, ambos proibidos explicitamente.

---

## 3. O que foi alterado

Dois arquivos, ambos do módulo TV ao vivo. **Nada mais foi tocado.**

### `server/lib/live-tv.js`

Removidas as entradas `tv-globo-yt` e `globonews-yt` do catálogo curado, com um
comentário explicando por quê. Elas vivem na lista de prioridade, que é a
última palavra — manter as duas cópias era a origem da duplicata.

### `server/data/live-priority.json`

- `globo`: `status` → `FUNCIONANDO`, `kind: youtube`, `youtubeHandle: @tvglobo`.
  O campo `note` documenta a investigação inteira (por que não há sinal 24h,
  o que foi testado, o que seria preciso).
- `globo-news`: idem, com `@globonews`.

**Por que `FUNCIONANDO` e não `INDISPONIVEL`:** com `kind: youtube` o canal
**toca de verdade** quando a Globo transmite um evento oficial (jogos, festivais,
programas especiais) — e isso acontece. Marcar como indisponível esconderia o
canal justamente nas horas em que ele funciona. Fora dessas janelas, o player
mostra "fora do ar" — que é a verdade.

---

## 4. Como o canal se comporta agora

1. **Uma entrada só** por canal — sem duplicata.
2. **Quando há transmissão oficial** no `@tvglobo`: o servidor resolve o id do
   vídeo atual em `/api/live-tv/embed`, confirma que está ao vivo, e o player
   monta o **iframe oficial do YouTube dentro do MovieFlix**. Sem aba nova, sem
   redirecionamento, sem sair do app.
3. **Quando não há**: o player mostra "fora do ar". Não há loop de retry — o
   `useEffect` depende de `[channel.id, attempt]`, e `attempt` só muda por ação
   do usuário.
4. **Nunca abre nada externo.** O `officialUrl` (globoplay.globo.com) fica no
   catálogo como referência, mas o cliente não o abre automaticamente.

---

## 5. Testes executados

| Teste | Resultado |
|---|---|
| `node scripts/test-live-tv.mjs` | **30/30 passaram** |
| `npx tsc -b` | **0 erros** |
| `npm run build` | **sucesso** |
| `resolveLiveVideo('@tvglobo')` | `live=false` (correto — não está ao vivo agora) |
| `resolveLiveVideo('@cnnbrasil')` | `live=true` — "AO VIVO: FIM DE APROXIMAÇÃO LULA-VALDEMAR..." |
| `resolveLiveVideo('@recordnews')` | `live=true` — "COPINHA F PETROBRAS 2026..." |
| `resolveLiveVideo('@sbtnews')` | `live=true` — "AO VIVO: CENTRAL DE NOTÍCIAS..." |
| Duplicatas de nome no catálogo | Globo e GloboNews: **0 duplicatas** (eram 2 cada) |
| Canais preservados | record, sbt, band, redetv, tv-cultura, tv-brasil, record-news, sbt-news, cnn-brasil, band-news, band-sports → **todos PLAYABLE, inalterados** |

---

## 6. O que NÃO foi testado

- **Não vi a Globo tocando.** Não há transmissão ao vivo no `@tvglobo` neste
  momento (`isLiveNow=false`), então não havia o que reproduzir. O caminho do
  iframe é o mesmo que já funciona para CNN Brasil, Record News e SBT News —
  mas isso é inferência, não observação.
- **Não testei numa TV física.** Sem Android SDK nem aparelho aqui. O
  `versionName` e o conteúdo do APK são verificados pelo CI, mas a navegação
  com o controle remoto não foi observada por mim.
- **Não testei tela cheia nem o botão Voltar** no aparelho.
- **Não abri o app logado como Kevin** — o sandbox não tem credencial do
  Supabase.

---

## 7. O que ficaria pendente para ter a Globo 24h

Não é trabalho de código. É **contrato de distribuição** com a Globo
(licenciamento de sinal), que dá acesso a um endpoint autorizado. Com esse
endpoint em mãos, a integração é pequena: uma entrada nova em
`live-priority.json` com `url` + `hosts`, e o proxy HLS que já existe passa a
servi-la — sem tocar em player, catálogo ou qualquer outra parte.

Alternativa sem contrato: **link para o Globoplay**, que exigiria abrir o app
externo — o que a tarefa proíbe ("não redirecionar para sites externos").
