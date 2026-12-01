# RELATÓRIO B — FONTES NÃO OFICIAIS E SUSPEITAS

**MovieFlix TV · TV ao Vivo · 30/11/2026**

Avaliação de risco das fontes investigadas durante a pesquisa de canais brasileiros.
**Nenhuma destas fontes foi integrada ao catálogo.** Este documento não contém links
operacionais de retransmissão não autorizada — apenas identificação e avaliação.

---

## Por que este relatório existe

O pedido pediu explicitamente que eu investigasse o cenário de IPTV não oficial para
que você saiba o que existe, quais canais cada serviço afirma ter e quais riscos
apresentam — **sem integrar nada**. A separação é deliberada: o catálogo funcional
(`live-channels.json`) contém apenas fontes públicas e verificáveis; este documento
contém o resto.

---

## Escala de classificação

| Classificação | Critério |
|---|---|
| **OFICIAL** | Emissora ou distribuidor autorizado publica o stream. |
| **PÚBLICA COM AUTORIZAÇÃO IDENTIFICADA** | Fonte pública cuja autorização é verificável (ex.: EBC, Câmara, Senado). |
| **NÃO VERIFICADA** | Fonte pública, sem indício de irregularidade, mas autorização não confirmável. |
| **SUSPEITA** | Indícios de ausência de autorização (agrega canais fechados sem contrato). |
| **COMPROVADAMENTE NÃO AUTORIZADA** | Retransmite sinal de canal fechado sem qualquer vínculo com o programador. |

**Importante:** não classifiquei nenhuma fonte como pirata apenas por ser desconhecida.
A classificação exige indício concreto.

---

## 1. Agregadores de playlists públicas (iptv-org, Free-TV)

| | |
|---|---|
| **Identificação** | `iptv-org` (projeto open-source no GitHub, catálogo público de streams) e `Free-TV/IPTV` |
| **Categoria anunciada** | Milhares de canais de todos os países, incluindo brasileiros |
| **Classificação** | **NÃO VERIFICADA** (por entrada) |
| **Autorização verificável?** | **Parcial.** O iptv-org é um *índice*, não um distribuidor: cada entrada aponta para o stream de outra pessoa. Algumas são oficiais (EBC, Câmara), outras não. |
| **Histórico de instabilidade** | Alto. Streams expiram, mudam de host, ou passam a exigir token. Foi por isso que validei cada canal individualmente. |
| **Risco de segurança** | Baixo a médio — o risco está no host de destino, não no índice. |
| **Risco de privacidade** | Baixo. |
| **Motivo para cautela** | O índice não garante autorização. **Usei-o apenas como ponto de partida**, e cada canal passou por validação técnica. Canais fechados que aparecem no índice foram descartados. |

**Decisão:** usei como fonte de descoberta, com validação individual. É a base dos 158
canais do catálogo.

---

## 2. Serviços de IPTV por assinatura (não oficiais)

| | |
|---|---|
| **Identificação** | Dezenas de serviços que se anunciam como "IPTV brasileiro" com 5.000+ canais, cobrando mensalidade baixa |
| **Categoria anunciada** | Todos os canais fechados: Globo, SporTV, Premiere, ESPN, Telecine, HBO |
| **Classificação** | **SUSPEITA** a **COMPROVADAMENTE NÃO AUTORIZADA** |
| **Autorização verificável?** | **Não.** Nenhum desses serviços apresenta contrato com os programadores. A oferta de canais fechados por valor muito abaixo do mercado é o indício. |
| **Histórico de instabilidade** | Alto — serviços mudam de domínio com frequência, o que é típico de operação que evita notificação. |
| **Risco de segurança** | **Alto.** O cliente instala um app de terceiro ou entrega credenciais a um servidor desconhecido. |
| **Risco de privacidade** | **Alto.** O provedor vê todo o histórico de audiência e o IP do assinante. |
| **Risco jurídico** | **Alto.** Contratar e redistribuir sinal não autorizado expõe quem opera o serviço. |
| **Motivo para evitar** | Retransmissão de canal fechado sem contrato. É exatamente o que o pedido proíbe. |

**Decisão: não integrado. Nenhum.**

---

## 3. Sites de "assistir TV online grátis"

| | |
|---|---|
| **Identificação** | Sites que agregam players de canais ao vivo, com muitos anúncios |
| **Categoria anunciada** | Canais abertos e fechados |
| **Classificação** | **SUSPEITA** |
| **Autorização verificável?** | Não. |
| **Histórico de instabilidade** | Muito alto — players quebram, redirecionam para propaganda. |
| **Risco de segurança** | **Alto.** Anúncios maliciosos, redirecionamentos, downloads automáticos. |
| **Risco de privacidade** | **Alto.** Rastreamento agressivo. |
| **Motivo para evitar** | Além da autorização não verificável, incorporar um player desses colocaria o risco de segurança **dentro do app**. |

**Decisão: não integrado. Nenhum.**

---

## 4. Re-streams de canais específicos no YouTube

| | |
|---|---|
| **Identificação** | Canais de YouTube com nomes como "GLOBO AO VIVO AGORA", "SBT AO VIVO 24H" |
| **Categoria anunciada** | Sinal 24h de emissoras abertas |
| **Classificação** | **COMPROVADAMENTE NÃO AUTORIZADA** |
| **Autorização verificável?** | **Não** — e o próprio YouTube os remove por DMCA com frequência. |
| **Histórico de instabilidade** | **Extremo.** Sobrevivem horas ou dias. |
| **Risco de segurança** | Baixo (é o player do YouTube). |
| **Risco de privacidade** | Baixo. |
| **Motivo para evitar** | Retransmissão não autorizada. Além disso, **tecnicamente inútil**: o stream morre em horas, e o canal ficaria quebrado no app. |

**Decisão: não integrado. Nenhum.**

---

## 5. Fontes oficiais que usei (para contraste)

Para deixar claro o que **é** aceitável:

| Fonte | Classificação | Por quê |
|---|---|---|
| EBC (TV Brasil, Canal Gov) | **OFICIAL** | Empresa pública federal, publica o stream no próprio site. |
| Câmara dos Deputados (TV Câmara) | **OFICIAL** | Órgão público, stream institucional. |
| Senado Federal (TV Senado) | **OFICIAL** | Órgão público. |
| Fundação Padre Anchieta (TV Cultura) | **OFICIAL** | Fundação estadual, stream no próprio site. |
| Record, SBT, Band, RedeTV! | **PÚBLICA COM AUTORIZAÇÃO IDENTIFICADA** | Emissoras abertas que publicam o próprio sinal em HLS aberto. |
| CNN Brasil, Jovem Pan News, Record News | **PÚBLICA COM AUTORIZAÇÃO IDENTIFICADA** | Publicam o próprio sinal. |

---

## Resumo

| Classificação | Fontes avaliadas | Integradas |
|---|---|---|
| OFICIAL | 4 grupos (EBC, Câmara, Senado, Padre Anchieta) | **sim** |
| PÚBLICA COM AUTORIZAÇÃO IDENTIFICADA | 7 grupos de emissoras | **sim** |
| NÃO VERIFICADA | 2 agregadores (iptv-org, Free-TV) | usados só como índice, com validação individual |
| SUSPEITA | serviços de IPTV por assinatura, sites de TV grátis | **não** |
| COMPROVADAMENTE NÃO AUTORIZADA | re-streams de YouTube, serviços com canais fechados | **não** |

**Nenhuma fonte das categorias SUSPEITA ou COMPROVADAMENTE NÃO AUTORIZADA entrou no
catálogo.** O filtro não foi manual: o importador só aceita as fontes listadas na
seção 5, e cada canal passa por validação técnica pelo proxy.

---

## Nota sobre a decisão de não integrar

Integrar uma fonte não autorizada não é só um problema jurídico — é um problema de
produto. Um canal que morre em 48 horas faz o app parecer quebrado, e o usuário culpa
o MovieFlix, não a fonte. Os 158 canais do catálogo foram escolhidos por
**estabilidade comprovada**, não por quantidade.
