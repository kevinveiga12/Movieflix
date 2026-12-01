# Auditoria real de reprodução e expansão legal de fontes 1080p/4K

**Data:** 2026-12-01 · **Release:** v349 · **Deployment:** `e471962e` (Healthy)
**Commit:** `0c1663c` · **Meta:** ≥50% do catálogo em 1080p+ comprovado

---

## 1. Veredito

**A meta de 50% NÃO foi atingida.** A cobertura medida é de **0,41%** (61 de 14.758 títulos).

Isso não é falta de trabalho — é o limite técnico das fontes disponíveis, medido título por título. A causa está na seção 3.

---

## 2. Fotografia inicial (medida, não presumida)

| | Valor |
|---|---|
| Filmes no catálogo público | 12.793 |
| Séries | 1.965 |
| Temporadas | 4.312 |
| Episódios | 50.423 |
| Fontes abertas | 121 (Blender 3 · NASA 58 · Archive 60) |
| 1080p+ comprovado (v348) | 41 filmes |
| 4K+ comprovado (v348) | 14 filmes |

---

## 3. A causa raiz: o provedor entrega 720p como teto

Medi a resolução real lendo o **segmento de inicialização do HLS** (caixa `tkhd`) — a dimensão que o decodificador recebe, não o nome do arquivo.

**Amostra de 60 títulos espalhados pelo catálogo:**

| Resultado | Quantidade |
|---|---|
| 720p (1728×720, 1336×720) | **36** |
| 1080p | **0** |
| 4K | **0** |
| Sem stream | 24 |

**Confirmação em 20 títulos populares** (Oppenheimer, Barbie, Avatar, Vingadores, Interestelar…): **todos 720p, zero 1080p.**

O provedor (`watchplay`) serve uma **playlist de mídia única** com `init.mp4` — não há master playlist com variantes. Não existe 1080p para pedir. Testei `master.m3u8`, `1080/playlist.m3u8`, `720/playlist.m3u8`: nenhum existe.

**Consequência:** nenhuma mudança de código faz o catálogo do provedor virar 1080p. A qualidade é do fornecedor.

---

## 4. Auditoria completa — números reais

### Filmes (5.622 medidos)

| Classe | Quantidade |
|---|---|
| **1080p+** | **6** |
| Abaixo de 1080p (720p) | 3.104 |
| Sem fonte | 2.364 |
| Não concluído (init segment ilegível) | 148 |

### Séries (1.123 medidas · 3.369 episódios testados)

| Classe | Quantidade |
|---|---|
| **1080p+** | **0** |
| Abaixo de 1080p | 0 |
| Sem fonte | 3.369 |

Amostragem: S1E1, S1E2, S2E1 por série. **Não é censo** — testar todos os 50.423 episódios exigiria ~50 mil requisições.

### Cobertura consolidada

| Indicador | Valor |
|---|---|
| **A — 1080p ou superior** | **61 / 14.758 = 0,41%** |
| **B — 4K ou superior** | **18 / 14.758 = 0,12%** |
| Meta 50% | **NÃO ATINGIDA** |

O denominador é o catálogo público **inteiro**. Não removi títulos para melhorar o percentual.

---

## 5. Fontes pesquisadas

| Fonte | 1080p/4K real? | Situação |
|---|---|---|
| **NASA** | **Sim** — 19 em 4K, 40 em 1080p | **Integrada** (59 títulos) |
| **Blender Foundation** | Sim — 1080p | **Integrada** (3 títulos) |
| **Internet Archive** | Não — acervo histórico SD | **Integrada** (60 títulos, todos ≤480p) |
| **Wikimedia Commons** | **Sim** — filmes em domínio público em 1080p/4K | **PENDENTE** — CDN bloqueia datacenter |
| Fremantle | — | Pendente — contrato |
| FilmRise | — | Pendente — contrato |
| Cineverse | — | Pendente — formulário comercial |
| Giant Pictures | — | Pendente — contrato |
| Magnolia Pictures | — | Pendente — contrato |
| Canal O Cubo | — | Pendente — contrato |

### Wikimedia Commons — o achado que não pude usar

O Commons tem exatamente o que faltava: **filmes completos em domínio público em 1080p e 4K reais**.

- *The Little Princess* (1939) — 1920×1080
- *The History of Naval Aviation* (1943) — 3840×2160
- *Two Tars* (1928) — 3840×2160

Construí o importador completo (`scripts/importar-commons.mjs`): consulta a API, valida licença item a item, exige ≥1280 de largura, confere acessibilidade.

**Bloqueio:** o CDN `upload.wikimedia.org` devolve **HTTP 429 em todos os caminhos** para este ambiente — testado com `curl`, com User-Agent de navegador, com `Range`, com `Special:FilePath`. É bloqueio de datacenter, não de código.

**Não integrei nada do Commons.** Sem poder verificar que o arquivo é servível, publicá-lo seria prometer o que não testei. Fica registrado como pendente com o importador pronto para rodar de um IP residencial.

---

## 6. O que foi implementado

### Painel — dois indicadores independentes

`server/lib/cobertura.js` + `GET /api/admin/cobertura` + componente `CoberturaPanel`.

- **Indicador A (1080p+)** e **Indicador B (4K+)** nunca somados.
- `nao_medidos` e `sem_fonte` aparecem **separados** de `cobertos` — "não consegui medir" nunca é lido como "não tem".
- `meta_atingida` compara com os 50% e diz a verdade quando não bate.
- Denominador = catálogo público inteiro.

### Monitoramento

`scripts/monitorar-fontes.mjs` — checagem com `Range: bytes=0-0` (1 byte de tráfego), pausa entre lotes, retry com backoff.

**Resultado da execução:**

| Fonte | Acessíveis |
|---|---|
| Blender | 3/3 |
| NASA | 59/59 |
| Internet Archive | 60/60 |
| Provedor (amostra) | 10/20 |

**Nenhuma fonte aberta quebrada.**

### Auditoria retomável

`scripts/auditar-cobertura-real.mjs` — grava `.jsonl` linha a linha, relê e pula o que já mediu. Uma interrupção não perde trabalho.

---

## 7. Testes

| Teste | Resultado |
|---|---|
| `tsc --noEmit` | **limpo** |
| `npm run build` | **ok** (17,4 s) |
| **`test-cobertura.mjs`** | **24/24** |
| `test-video-quality` | **96/96** |
| `test-access-state` | **9/9** |
| `test-player-unico` | 17/20 — **3 falhas pré-existentes** |

As 3 falhas são asserções antigas sobre `MEGAEMBED_ONLY` ligado por padrão. Confirmei que `megaembed.js` e `stream-resolver.js` **não foram tocados** (`git diff` vazio) — não são regressão minha.

**Não testei em aparelho físico** (Android, Android TV, TV Box) — não há hardware neste ambiente.

---

## 8. Publicação

- **Commit:** `0c1663c` — https://github.com/kevinveiga12/Movieflix/commit/0c1663c
- **Push:** `d1c7ba4..0c1663c main -> main` — confirmado
- **Release:** v349, id `3c8cb3b3-a15d-4285-a464-8436bfd6510a`, build **Succeeded**
- **Deployment:** `e471962e-dba9-4ed7-8d1c-51764758543f` = **Healthy**

### Produção verificada

`/` **200** · `/login` **200** · `/baixar-app` **200** · `/tv` **200** · `/api/health` **200**

- Bundle: **`index-BBEuQEBx.js`** — idêntico ao build local
- Pods novos: `startedAt` 18:28:04, uptime 20 s
- Catálogo preservado: **12.793 filmes · 1.965 séries · 4.312 temporadas · 50.423 episódios**
- `/api/admin/cobertura` → **401** sem autenticação (proteção funcionando)
- `/filmes/cobertura-real.json` → **200**, 845 KB, 5.622 filmes + 1.123 séries medidos

---

## 9. O que falta para chegar a 50%

Não é código. É licenciamento.

Para 50% de 14.758 títulos seriam **~7.379 títulos em 1080p+**. Hoje há 61. A diferença exige:

1. **Contrato B2B** com um distribuidor que entregue 1080p/4K (Fremantle, FilmRise, Cineverse…) — nenhum tem API pública.
2. **Ou** trocar o provedor por um que sirva master playlist com variante 1080p.
3. **Ou** rodar o importador do Commons de um IP não bloqueado — o código está pronto.

Nenhuma dessas três é uma alteração de código que eu possa fazer sozinho.

---

## 10. Segurança

`grep` no projeto: **nenhuma ocorrência** da chave Velixir nem do token GitHub. Nenhum `.env` real, nenhum commit com credencial. Ambos usados só como variável de ambiente/header inline, com redação nas saídas. Ressalva honesta: apareceram no texto dos comandos do terminal desta sessão — não foram persistidos em disco nem no repositório.
