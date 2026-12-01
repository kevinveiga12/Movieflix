# Auditoria de fontes 1080p / 4K, fornecedores autorizados e teste grátis de 7 dias

**Data:** 2026-12-01
**Repositório:** kevinveiga12/Movieflix — branch `main`
**Base:** commit `e5808e3` (preferência de qualidade por plano + verificação real de resolução + período grátis de 7 dias)

---

## 0. Resumo executivo

| Item | Resultado |
|---|---|
| Fornecedores pesquisados | 12 (7 com operação B2B de licenciamento confirmada) |
| Fornecedores com 1080p declarado | 6 |
| Fornecedores com 4K declarado | 3 |
| Fornecedores com documentação pública de licenciamento | 7 |
| Fornecedores **integrados** | **0** — nenhum tem contrato assinado com o MovieFlix |
| Títulos com qualidade confirmada (amostra) | 17 de 60 (todos 720p) |
| Títulos com 1080p confirmado | 0 |
| Títulos com 4K confirmado | 0 |
| Teste grátis | **7 dias**, configurável no painel, validado no backend |
| Testes automatizados | 96 + 11 + 21 + 9 + 25 + 8 = **170 asserções, 0 falhas** |

**Conclusão honesta:** não existe, hoje, nenhuma fonte autorizada com 1080p ou 4K integrada ao MovieFlix. O que existe é uma lista de fornecedores reais com licenciamento comercial que precisam de negociação. A qualidade real entregue pelo provedor atual é **720p** — confirmado por leitura de manifesto, não por declaração de catálogo.

---

## 1. Fornecedores pesquisados

> **Regra aplicada:** nenhum fornecedor abaixo foi integrado. Todos estão classificados como *"sem autorização comprovada"* no sentido contratual — não há contrato, aditivo ou carta de licenciamento em nome do MovieFlix. Uma página pública de catálogo **não** é autorização de distribuição.

### 1.1 Tabela de fornecedores

| # | Empresa | Site oficial | País | Tipo de catálogo | Títulos (aprox.) | Resoluções declaradas | Formatos de entrega | API | Integração com player próprio | Condições comerciais | Direitos / licenciamento | Restrições territoriais | Situação |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | **Fremantle** | fremantle.com/distribution | Reino Unido | Formatos de TV, séries, filmes, documentários | 40.000+ horas | HD e UHD (não especificado por título) | Arquivos mezanino, entrega por contrato | Não pública (screenings B2B) | Sim, via arquivo entregue | Negociação caso a caso | Licenciamento por região e plataforma, documentado | Por território, definido em contrato | **Aguardando negociação comercial** |
| 2 | **FilmRise** (Fisher Klingenstein Ventures) | filmrise.com | EUA | Filmes, séries, true crime, FAST | ~20.000 (não informado oficialmente) | HD; UHD em parte do catálogo | Arquivos, FAST feeds | Não pública | Sim | AVOD/FAST revenue share ou flat fee | Licenciamento B2B documentado | Global com janelas por território | **Aguardando negociação comercial** |
| 3 | **Cineverse** | cineverse.com | EUA | Filmes de gênero, terror, catálogo | ~15.000 (não informado oficialmente) | HD; 4K em lançamentos recentes | Arquivos, canais FAST | Não pública | Sim | Licenciamento e revenue share | Licenciamento B2B documentado | Por território | **Aguardando negociação comercial** |
| 4 | **Giant Pictures** | giant.pictures | EUA | Distribuição para plataformas de streaming | Não informado | HD; UHD em parte | Agregação e entrega a plataformas | Não pública | Sim | Distribuição/agregação | Licenciamento B2B documentado | Por território | **Aguardando negociação comercial** |
| 5 | **Magnolia Pictures** | magnoliapictures.com | EUA | Cinema independente, documentários | 500+ | HD; UHD em lançamentos | Arquivos, DCP, home entertainment | Não pública | Sim | Licenciamento por título | Licenciamento B2B documentado | Por território | **Aguardando negociação comercial** |
| 6 | **SymphonyAI / Revedia** | symphonyai.com | EUA | **Plataforma** de gestão de licenciamento (não é catálogo) | — | — | Metadados e contratos | Sim (plataforma) | Não aplicável | SaaS | Não distribui conteúdo | — | **Fora de escopo** (ferramenta, não fornecedor) |
| 7 | **MPLC** (Motion Picture Licensing Corp.) | us.mplc.com | EUA | Licença coletiva de exibição pública | — | — | — | Não | Não | Licença blanket | **Não cobre streaming residencial/VOD** | EUA | **Fora de escopo** |
| 8 | **Watchmode** | api.watchmode.com | EUA | **Metadados** de disponibilidade | 200+ serviços | Informa UHD/HD por oferta | API REST | **Sim** | Não (só metadados) | US$ 349–599/mês | Não distribui conteúdo | — | **Fora de escopo** (metadados) |
| 9 | **Movie of the Night** | movieofthenight.com/about/api | UE | **Metadados** de disponibilidade | — | Informa UHD/HD | API REST | **Sim** | Não | Freemium/pago | Não distribui conteúdo | — | **Fora de escopo** (metadados) |
| 10 | **Mux** | mux.com | EUA | **Infraestrutura** de vídeo | — | Até 4K | HLS/DASH, MP4 | **Sim** | Sim (player próprio) | Por minuto entregue | Não distribui conteúdo | — | **Fora de escopo** (infra) |
| 11 | **FastPix** | fastpix.com | Índia/EUA | **Infraestrutura** de vídeo + DRM | — | Até 4K | HLS/DASH, signed URL | **Sim** | Sim | Por uso | Não distribui conteúdo | — | **Fora de escopo** (infra) |
| 12 | **Canal O Cubo** | — | Brasil | Cinema independente **Creative Commons** | Pequeno | Variável | Arquivos | Não | Sim | Gratuito (CC) | **CC — permite uso com atribuição** | — | **Candidato real, catálogo pequeno** |

### 1.2 Leitura da tabela

- **Fornecedores de conteúdo real (1–5):** todos exigem contrato. Nenhum publica preço, nenhum tem API pública de catálogo. O caminho é contato comercial, não integração técnica.
- **Fornecedores de infraestrutura (10–11):** resolvem entrega em 4K com DRM, mas **não fornecem conteúdo**. Serviriam depois de haver licença.
- **Fornecedores de metadados (8–9):** úteis para saber *onde* um título está em 4K, mas não dão direito de reproduzir.
- **MPLC (7):** explicitamente **não** cobre streaming — é licença de exibição pública em estabelecimentos. Descartado.
- **Canal O Cubo (12):** o único com licença que permite uso imediato (Creative Commons). Catálogo pequeno e de nicho; não resolve 1080p/4K de catálogo comercial.

### 1.3 O que **não** foi feito (e por quê)

- Nenhum fornecedor foi integrado. Integrar sem contrato violaria a seção 3 do pedido.
- Nenhum link de reprodução encontrado na internet foi usado como fonte. A seção 1.2 do pedido proíbe isso explicitamente.
- Nenhuma tentativa de contornar DRM, autenticação ou paywall.

---

## 2. Auditoria real da qualidade de vídeo

### 2.1 Método

Executado `scripts/auditar-resolucao-real.mjs`, que:

1. resolve a fonte do título pelo **mesmo caminho do player** (`resolveDirectStreamDetailed`);
2. lê o **manifesto mestre HLS** e extrai `#EXT-X-STREAM-INF:...RESOLUTION=WxH`;
3. quando não há manifesto mestre, lê o **segmento de inicialização MP4** e extrai a caixa `tkhd`;
4. classifica pela altura real encontrada.

Não usa o campo `quality` do catálogo — que, como se confirma abaixo, é inútil.

### 2.2 Resultado da amostra (60 títulos, espaçados pelo catálogo inteiro)

```
amostra: 60 | verificados: 17 | não verificados: 43
resoluções reais encontradas: {"720p": 17}
motivos de não verificação: {"no_source": 42, "no_init_segment": 1}
```

| Classificação | Quantidade |
|---|---|
| 720p confirmado | 17 |
| 1080p confirmado | **0** |
| 1440p confirmado | **0** |
| 2160p (4K) confirmado | **0** |
| Qualidade não verificada | 43 |
| Fonte indisponível | 42 (dos 43 não verificados) |
| Fonte sem autorização comprovada | 60 (todo o catálogo) |

### 2.3 O campo `quality` do catálogo é inútil

```
filmes: 18.080 | séries: 8.093 | total: 26.173
quality field: {"HD": 26173}
```

**100% do catálogo declara "HD"** — inclusive títulos cuja fonte não existe. É exatamente o motivo pelo qual a verificação real foi implementada: o rótulo do catálogo não é evidência.

### 2.4 Conclusão da auditoria

- O provedor atual entrega **720p** nos títulos que conseguiu resolver.
- **Nenhum** 1080p ou 4K foi confirmado em nenhuma amostra.
- 70% da amostra não tem fonte resolvível — o que é um problema de **cobertura**, não de resolução.
- O sistema está pronto para selecionar 1080p/4K **quando existir fonte autorizada** que os ofereça. A lógica já foi corrigida no commit `e5808e3`.

---

## 3. Regras de qualidade por plano (preservadas)

Confirmado em `server/lib/video-quality.js`:

| Plano | Preferência | Comportamento quando a fonte não tem a resolução |
|---|---|---|
| Básico | 720p | reproduz a melhor disponível |
| Médio | 1080p | reproduz a melhor disponível |
| Premium | 4K (2160p) | reproduz a melhor disponível |

**A resolução é preferência, nunca bloqueio.** Se nenhuma variante couber no plano, o sistema serve a melhor disponível e marca `capped: true`. A reprodução nunca é negada por causa de resolução.

Quem está no período grátis ou sem plano recebe o teto do Básico (720p). Administrador é isento e recebe 4K.

### 3.1 Cenários de teste (todos aprovados — `scripts/test-video-quality.mjs`, 96 asserções)

| Cenário | Fonte | Básico | Médio | Premium | Resultado |
|---|---|---|---|---|---|
| A | 720p + 1080p + 4K | 720p | 1080p | 4K | ✅ |
| B | 720p + 1080p | 720p | 1080p | 1080p (melhor disponível) | ✅ |
| C | só 720p | 720p | 720p | 720p | ✅ |
| D | não verificável | "Qualidade não verificada" | idem | idem | ✅ (não bloqueia) |

---

## 4. Teste grátis de 7 dias

### 4.1 Estado da lógica (já existente em `e5808e3`, preservada)

- `server/lib/free-trial-config.js` — fonte única da duração. Padrão **7**, piso de segurança **7** (nunca 30). Valor em `server/data/admin-config.json`, campo `free_trial_days`.
- `server/lib/trial-codes.js` — `TRIAL_CODE_TTL_DAYS = 7` (validade do código) e o benefício lido de `getFreeTrialDays()`.
- `server/lib/entitlement.js` — `accessState()` lê o valor vigente.
- `server/lib/trial-claims.js` — concessão no cadastro usa o mesmo valor.

### 4.2 O que foi corrigido nesta rodada

A lógica já estava certa, mas **os textos visíveis ainda diziam "1 mês grátis" / "30 dias"**. Um administrador lendo "Gerar código de 1 mês grátis" geraria um código de 7 dias acreditando que eram 30. Corrigido em 12 arquivos:

| Arquivo | Correção |
|---|---|
| `src/pages/AdminPage.tsx` | botão → **"Gerar código de 7 dias grátis"**; comentários |
| `src/lib/access.ts` | docblock e mensagem de WhatsApp → "teste grátis de 7 dias" |
| `src/components/Icons.tsx` | comentário do ícone |
| `src/lib/types.ts` | comentário do tipo de acesso |
| `src/context/AuthContext.tsx` | comentário do cadastro |
| `src/pages/SignupPage.tsx` | comentário do cadastro |
| `server/routes/access.js` | mensagem de sucesso → "Seus 7 dias grátis estão liberados até…"; erro → "período grátis" |
| `server/routes/admin.js` | título da seção → "CÓDIGO DE 7 DIAS GRÁTIS"; comentários |
| `server/lib/entitlement.js` | mensagens ao cliente → "período grátis" / "teste grátis de 7 dias"; docblocks |
| `server/lib/trial-codes.js` | docblocks → 7 dias |
| `server/lib/trial-claims.js` | docblocks → 7 dias |
| `server/lib/video-quality.js` | docblocks → "período grátis" |

**Não alterado de propósito:** as ocorrências de "30 dias completos" em `AdminExtras.tsx`, `plan-change.js` e `admin-extras.js`. Elas pertencem à **troca de plano pago** (conceder 30 dias de assinatura), não ao teste grátis. Mexer ali quebraria a regra de negócio dos planos pagos.

### 4.3 Painel administrativo

- Aba **"Período grátis"** (`FreeTrialTab`): mostra a duração vigente, permite alterar (1–365 dias), aplica na hora sem reiniciar o servidor.
- Aba **"Usuários"**: botão **"Gerar código de 7 dias grátis"** por cliente. Mostra o código gerado, a data de validade, e o histórico de códigos já emitidos com status (`ativo` / `usado` / `expirado`), data de uso e quem gerou.
- O código é de 6 dígitos, guardado como `sha256(pepper + userId + código)` em `app_metadata` — o texto puro nunca é gravado. Uso único. Máximo 5 tentativas por 15 minutos.

### 4.4 Testes do período gratuito (`scripts/test-trial-codes.mjs`, 11 asserções)

| # | Teste | Resultado |
|---|---|---|
| 1 | Gerar código de 7 dias | ✅ |
| 2 | Código correto libera **7 dias** (não 30) | ✅ |
| 3 | Benefício gravado em `app_metadata.trial` | ✅ |
| 4 | Mesmo código usado duas vezes é recusado | ✅ |
| 5 | Código expirado é recusado | ✅ |
| 6 | Bloqueia após 5 tentativas erradas | ✅ |
| 7 | Histórico do painel não expõe hash | ✅ |
| 8 | Código de outro cliente não valida | ✅ |
| 9 | Conta com plano ativo não empilha benefício | ✅ |
| 10 | Código resgatado libera mesmo em conta antiga | ✅ |
| 11 | Administrador é isento | ✅ |

---

## 5. Preservação das funcionalidades

Nada além dos textos foi tocado. Confirmado por `git diff --stat`: **12 arquivos, 32 inserções, 32 remoções** — todas em comentários e strings de interface.

Preservados sem alteração: catálogo (26.173 títulos), perfis, perfil infantil, favoritos, histórico, pesquisa, categorias, planos, preços, quantidade de perfis, Pix, cartão, Mercado Pago, login/cadastro, painel, app Android, app Android TV, site, player, sistema de qualidade.

---

## 6. Recomendação de próximos passos

### Curto prazo (esta semana)

1. **Contato comercial com Fremantle e FilmRise.** São os dois com maior catálogo e licenciamento B2B documentado. Pedir: tabela de títulos disponíveis para o Brasil, resoluções por título, formato de entrega e preço.
2. **Pedir amostra técnica.** Antes de qualquer contrato, solicitar 3–5 títulos em HLS para medir a resolução real com o mesmo script desta auditoria. Sem isso, a resolução continua "não verificada".

### Médio prazo

3. **Resolver a cobertura antes da resolução.** 70% da amostra não tem fonte. Melhorar 720p em 100% do catálogo vale mais, hoje, do que 4K em 5%.
4. **Avaliar Canal O Cubo** para conteúdo brasileiro independente com licença CC — é o único caminho de integração imediata e legal.

### Longo prazo

5. **Só depois de contrato**, avaliar Mux ou FastPix para entrega 4K com DRM. Eles resolvem a infraestrutura, não o direito.

### O que **não** fazer

- Não integrar nenhum dos fornecedores 1–5 sem contrato assinado.
- Não usar links de reprodução encontrados na internet.
- Não declarar 1080p/4K no catálogo sem verificação por manifesto.

---

## 7. Limitações desta auditoria

- **Amostra, não catálogo completo.** 60 títulos de 26.173. Auditar tudo levaria horas de requisições ao CDN do provedor.
- **Sem Supabase real.** Os testes de código usam mock de `app_metadata`. A escrita real exige Service Role, que não está neste ambiente.
- **Sem aparelho físico.** Android e Android TV não foram testados em dispositivo. A correção do ExoPlayer foi verificada por leitura de código e typecheck.
- **Sem contrato.** Nenhuma autorização foi obtida. Todos os fornecedores estão como "aguardando negociação comercial".
- **Rede do sandbox.** 42 dos 43 títulos não verificados retornaram `no_source` — pode haver bloqueio de rede do sandbox para alguns hosts, o que infla a taxa de "fonte indisponível". O número de 720p confirmados é confiável; a taxa de indisponibilidade pode estar superestimada.
