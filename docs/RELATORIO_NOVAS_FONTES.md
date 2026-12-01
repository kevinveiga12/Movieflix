# NOVAS FONTES AUTORIZADAS — RELATÓRIO

**Data:** 2026-12-01
**Repositório:** `kevinveiga12/Movieflix`
**Escopo:** integração de fontes com licença explícita e melhoria da cobertura do catálogo.

---

## 1. Situação do commit anterior (`a8ac41c`)

**O commit `a8ac41c` não existe** — nem localmente, nem no remoto.

```
$ git cat-file -t a8ac41c
fatal: Not a valid object name a8ac41c
```

O conteúdo descrito no pedido (auditoria de qualidade, verificação real de
resolução, período grátis de 7 dias, troca de plano no painel) **está publicado**
no commit `e5808e3`, que já era o `origin/main`:

```
e5808e3 feat(qualidade+admin): preferência de qualidade por plano,
        verificação real de resolução, período grátis de 7 dias e
        troca de plano no painel
```

Os três commits locais que estavam à frente (`2f22c69`, `99bf860`, `8947967`)
**já eram ancestrais de `origin/main`** — confirmado com `git merge-base
--is-ancestor`. Nada foi perdido e nada precisou ser reenviado. O repositório
local foi sincronizado com `git reset --hard origin/main`.

**Conclusão:** etapa 1 cumprida — o trabalho anterior está íntegro e publicado.

---

## 2. Fornecedores pesquisados

| Fornecedor | API pública | Catálogo | 1080p/4K | Situação |
|---|---|---|---|---|
| **Fremantle** | Não | B2B | — | **Pendente** — negociação comercial |
| **FilmRise** | Não | B2B (AVOD/FAST) | — | **Pendente** — negociação comercial |
| **Cineverse** | Não | B2B (formulário) | — | **Pendente** — negociação comercial |
| **Giant Pictures** | Não | B2B (agregador) | — | **Pendente** — negociação comercial |
| **Magnolia Pictures** | Não | B2B | — | **Pendente** — negociação comercial |
| **Canal O Cubo** | Não | B2B | — | **Pendente** — negociação comercial |
| **Internet Archive** | **Sim** | 29.672 filmes | 480p–720p | **INTEGRADO** |
| **Blender Foundation** | **Sim** (CDN) | 3 obras abertas | **1080p** | **INTEGRADO** |

### Por que os seis primeiros não foram integrados

Nenhum deles expõe endpoint de catálogo ou de reprodução. Todos são
distribuidores B2B: o acesso ao conteúdo passa por contrato assinado e, no caso
da Cineverse, por um formulário de contato comercial
(`explore.cineverse.com/licensing/info-request`). **Não existe caminho técnico
para integrá-los por código** — só por negociação. Registrado como pendência,
sem simular integração.

---

## 3. O que foi efetivamente integrado

### 3.1 Internet Archive — 60 títulos

**Licença:** domínio público e Creative Commons, declarada item a item no campo
`licenseurl` do metadado.

**Como funciona a importação** (`scripts/importar-internet-archive.mjs`):

1. Busca na API pública, **já filtrando por licença** na query
   (`licenseurl:*creativecommons*` / `*publicdomain*`).
2. Lê o metadado de cada item e **exige** licença de domínio público ou CC.
   Item sem licença declarada é descartado.
3. Escolhe o arquivo de vídeo de maior resolução declarada.
4. Roda **`ffprobe` direto na URL** e exige codec + largura + altura válidos.
5. Só grava o que o decodificador confirmou.

**Resultado medido:**

| Métrica | Valor |
|---|---|
| Itens examinados | 62 |
| **Aprovados (ffprobe decodificou)** | **60** |
| Sem licença | 0 |
| Sem arquivo de vídeo | 2 |
| Não reproduziu | 0 |

**Resoluções reais medidas:** 480p (28) · SD abaixo de 480p (32).

### 3.2 Blender Foundation — 3 obras abertas

Licença **CC-BY-3.0**, servidas pelo CDN oficial `download.blender.org`.
Resolução medida com `ffprobe`:

| Obra | URL | Medido |
|---|---|---|
| **Sintel** | `durian/trailer/sintel_trailer-1080p.mp4` | **h264 1920×1080** |
| **Big Buck Bunny** | `peach/trailer/trailer_1080p.mov` | **h264 1920×1080** |
| **Tears of Steel** | `demo/movies/ToS/tears_of_steel_720p.mov` | h264 1280×534 |

URLs testadas e **reprovadas** (404, não entraram): `ToS-4k-1920.mov`,
`big_buck_bunny_1080p_h264.mov`, `ED_1280.avi`, `llamigos_720p.mp4`,
`BigBuckBunny_320x180.mp4`.

---

## 4. Dois defeitos reais encontrados e corrigidos

### 4.1 Licença legada não reconhecida

A forma antiga `http://creativecommons.org/licenses/publicdomain/` não casava
com nenhuma das regex de licença. **34 de 40 itens** eram descartados como "sem
licença" mesmo declarando domínio público. Corrigido com uma regex adicional.

### 4.2 Medição por download truncado

A primeira versão baixava 3 MB com `curl -r` e media o arquivo local. O `curl`
seguia o redirect para o nó `dnXXXXXX.ca.archive.org`, e o recorte por Range
devolvia arquivo **sem o átomo `moov`** — o ffprobe dizia "moov atom not found".
**62 de 92 itens** eram reprovados por isso.

Correção: `ffprobe` roda **direto na URL**, sem download. O mesmo item que
falhava (`sex_madness`) passou a devolver `h264,320,240`.

---

## 5. Integração no catálogo

**Arquivos:**

- `server/lib/open-sources.js` (novo) — catálogo curado + leitura do JSON do Archive
- `server/lib/static-catalog.js` — mescla as fontes abertas **depois** do filtro de disponibilidade
- `server/lib/db-catalog.js` — `findTitle` resolve IDs de fonte aberta (`open-sintel`, `ia-*`)
- `public/filmes/internet-archive.json` — 30 KB, versionado

**Por que mesclar depois do filtro:** as fontes abertas não passam pelo
MegaEmbed — são MP4 diretos. Filtrá-las pelo catálogo do provedor as removeria,
porque o `tmdb_id` delas é nulo.

**Por que arquivo separado:** `filmes.light.json` tem 15 MB e é versionado. O
pool da Velixir está cheio (13 MB passa, 23 MB falha). 30 KB não pesa.

**Verificado no servidor real (porta 3998):**

```
open-sintel      -> true | Sintel | download.blender.org/... | source: open
ia-sex_madness   -> true | Sex Madness | archive.org/download/...
tmdb 550         -> true | Clube da Luta
stats: {"total":63,"blender":3,"internet_archive":60}
```

---

## 6. Qualidade por plano — preservada

Nada foi alterado. O sistema existente continua valendo:

| Plano | Teto | Rótulo |
|---|---|---|
| Básico | 720p | 720p |
| Médio | 1080p | 1080p |
| Premium | 2160p | 4K |

O teto é aplicado em `/api/playback/authorize` e o proxy `/api/stream` filtra o
manifesto por ele. **Nenhuma fonte integrada entrega 4K** — o máximo medido é
1080p (Sintel, Big Buck Bunny). Não há promessa de 4K onde não existe.

---

## 7. Testes

| Teste | Resultado |
|---|---|
| `tsc --noEmit` | **limpo** |
| `npm run build` | **ok** |
| `test-video-quality` | **PASS** |
| `test-access-state` | **PASS** |
| `test-player-unico` | 17/20 — **3 falhas pré-existentes** |

**Sobre as 3 falhas:** confirmei com `git stash` que falham **identicamente sem
as minhas mudanças**. São asserções antigas do teste (esperam
`MEGAEMBED_ONLY` ligado por padrão e um texto específico), não regressão deste
trabalho.

**Não testado em dispositivo físico** — não há Android TV, TV Box ou celular
neste ambiente. Os testes acima são de servidor e de build.

---

## 8. Cobertura do catálogo

O catálogo público tem **12.735 filmes** após o filtro de disponibilidade do
MegaEmbed. As fontes abertas acrescentam **63 títulos** que **não dependem do
provedor** — tocam em `<video>` nativo, sem iframe, sem Cloudflare.

Isso não resolve os títulos sem fonte: a maioria do catálogo continua dependendo
do MegaEmbed. Resolver isso exige os contratos B2B da seção 2.

---

## 9. Pendências

1. **Seis fornecedores B2B** — precisam de contrato. Sem credenciais, sem integração.
2. **4K** — nenhuma fonte integrada entrega 2160p. O teto real medido é 1080p.
3. **Teste em dispositivo físico** — não executado.
4. **Títulos sem fonte** — a maior parte do catálogo. Depende do item 1.

---

## 10. Honestidade sobre os números

- **60** títulos do Archive: ffprobe decodificou vídeo real. Não é HTTP 200.
- **3** obras da Blender: idem, com 1080p medido em duas delas.
- **0** títulos em 4K: nenhum foi medido nessa resolução.
- **0** fornecedores B2B integrados: nenhum tem API pública.
