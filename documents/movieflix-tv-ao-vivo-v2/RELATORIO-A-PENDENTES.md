# RELATÓRIO A — CANAIS PENDENTES

**MovieFlix TV · TV ao Vivo · 30/11/2026**

Canais que **não** foram integrados, com o que falta para cada um. Ordem de
prioridade do pedido.

---

## Como ler a coluna "o que falta"

| Classificação | Significado |
|---|---|
| **EXIGE AUTORIZAÇÃO** | Existe sinal, mas a distribuição depende de contrato/assinatura. Nenhum código resolve. |
| **FONTE ENCONTRADA, NÃO VALIDADA** | Existe candidato, mas não comprovei reprodução. |
| **INDISPONÍVEL** | Nenhuma fonte adequada encontrada. |

---

## 1. Globo

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **EXIGE AUTORIZAÇÃO** |

**Fontes pesquisadas e resultado de cada uma:**

| Fonte | Resultado |
|---|---|
| Globoplay (site) | Exige login **e** envia `x-frame-options: SAMEORIGIN` — proíbe incorporação. Verificado com `curl -sI`. |
| Globoplay `/embed/` | **404.** Não existe rota pública de embed. |
| `@TVGlobo` no YouTube | Canal existe, mas **não mantém transmissão 24h**. O vídeo de `/live` é um evento passado ("1º Festival do Estrela da Casa", 3785 s). `isLiveNow=false`. |
| `@TVGloboSP`, `@TVGloboRJ` | **404** — não existem. |
| Re-streams "GLOBO AO VIVO AGORA" | Terceiros, não oficiais. Descartados. |

**Motivo de não integrar:** a própria Globo declara que *"os sinais da TV Globo e das
suas afiliadas precisam de autorização para serem distribuídos."*

**Exige assinatura?** Sim (Globoplay).
**Exige contrato de distribuição?** **Sim.**
**Alternativa oficial?** Globoplay, mas sem embed público.
**Fonte candidata não validada?** Nenhuma legítima.
**O que falta:** contrato de distribuição com a Globo. Com o endpoint autorizado em
mãos, a integração é **uma entrada** em `live-priority.json` com `url` + `hosts` — o
proxy HLS que já existe passa a servi-la. Sem tocar em player, catálogo ou qualquer
outra parte.

**O que o canal faz hoje:** está cadastrado como `kind: youtube` + `@tvglobo`. Quando a
Globo transmite um evento oficial (jogo, festival, programa especial), o canal **toca
de verdade dentro do app**, no iframe oficial. Fora dessas janelas, mostra "fora do ar"
— que é a verdade.

---

## 2. GloboNews

| | |
|---|---|
| **Categoria** | Notícias |
| **Classificação** | **EXIGE AUTORIZAÇÃO** |

Mesma situação da Globo: canal fechado, dentro do pacote Globoplay. `@GloboNews` no
YouTube não mantém live 24h.

**O que falta:** contrato de distribuição.

---

## 3. SporTV · SporTV 2 · SporTV 3

| | |
|---|---|
| **Categoria** | Esportes |
| **Classificação** | **EXIGE AUTORIZAÇÃO** |

Canais fechados do grupo Globo. Distribuição só por contrato com o programador.

**O que falta:** contrato de distribuição.

---

## 4. Premiere

| | |
|---|---|
| **Categoria** | Esportes (pay-per-view) |
| **Classificação** | **EXIGE AUTORIZAÇÃO** |

Pay-per-view. Além do contrato de distribuição, exige **cobrança por evento** — o que
tocaria no sistema de assinaturas, que o pedido proíbe alterar.

**O que falta:** contrato de distribuição **e** integração de cobrança.

---

## 5. ESPN · ESPN 2 · ESPN 3 · ESPN 4

| | |
|---|---|
| **Categoria** | Esportes |
| **Classificação** | **EXIGE AUTORIZAÇÃO** |

Canais fechados da Disney. Distribuição só por contrato.

**O que falta:** contrato de distribuição.

---

## 6. Band

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado.** Está no catálogo, validado (manifesto + variante + segmento 200/206).

---

## 7. SBT

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado** — SBT Nacional, SBT Interior e SBT Nova Mutum, todos validados.

---

## 8. Record

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado** — Record e RecordTV, validados.

---

## 9. RedeTV!

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado** — Rede TV!, Rede TV! Mais e RedeTV! Paraná, validados.

---

## 10. TV Cultura

| | |
|---|---|
| **Categoria** | Educação e cultura |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado**, validado.

---

## 11. TV Brasil

| | |
|---|---|
| **Categoria** | TV aberta |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado**, validado.

---

## 12. Record News · SBT News · CNN Brasil · BandNews · Jovem Pan News

| | |
|---|---|
| **Categoria** | Notícias |
| **Classificação** | **FUNCIONANDO** ✅ (exceto BandNews) |

Record News, SBT News, CNN Brasil e Jovem Pan News estão no catálogo e validados.

**BandNews:** não encontrei stream público ativo. **INDISPONÍVEL** no momento.

---

## 13. Band Sports

| | |
|---|---|
| **Categoria** | Esportes |
| **Classificação** | **FUNCIONANDO** ✅ |

**Integrado**, validado.

---

## Resumo

| Classificação | Quantidade | Canais |
|---|---|---|
| **FUNCIONANDO** | 158 | catálogo completo em `server/data/live-channels.json` |
| **EXIGE AUTORIZAÇÃO** | 9 | Globo, GloboNews, SporTV 1/2/3, Premiere, ESPN 1/2/3/4 |
| **INDISPONÍVEL** | 1 | BandNews |
| **FONTE ENCONTRADA, NÃO VALIDADA** | 0 | — |

**Nenhum canal foi marcado como funcionando sem ter passado pelo probe completo**
(manifesto 200 com `#EXTM3U` → variante 200 → primeiro segmento 200/206 com >1 KB).

---

## O que você pode fazer manualmente

Para os 9 canais que exigem autorização, o caminho é comercial, não técnico:

1. Contatar o departamento de distribuição de cada programador (Globo, Disney/ESPN);
2. Obter o endpoint HLS autorizado e a lista de hosts permitidos;
3. Me passar esses dois dados.

Com isso, cada canal entra como **uma entrada** em `live-priority.json`:

```json
{
  "id": "sportv",
  "name": "SporTV",
  "url": "https://<endpoint-autorizado>/master.m3u8",
  "hosts": ["<host-do-manifesto>", "<host-dos-segmentos>"],
  "category": "Esportes",
  "status": "FUNCIONANDO"
}
```

O proxy HLS, a interface, o player e a navegação **já estão prontos** — não precisa
mexer em nada disso.
