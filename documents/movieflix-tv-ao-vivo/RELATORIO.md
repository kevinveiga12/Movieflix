# MovieFlix — TV AO VIVO

**Data:** 28/11/2026 · **Commits:** `6fe2c93` → `c8ee46a` → `bef36ac` → `683088c` (APK)
**Release Velixir:** 297 · **Deployment:** production **Healthy** · **APK TV:** 1.0.18

---

## 1. Conta Kevin identificada

| Item | Valor |
|---|---|
| E-mail autorizado | `veigakevin71@gmail.com` |
| Como é conferido | `auth.getUser(token)` do Supabase — o e-mail vem do registro de Auth |
| Onde está no código | `server/lib/live-tv.js` → `OWNER_EMAILS` |

**Por que não usei `profiles.is_admin`.** A política de RLS de `profiles` permite
que o próprio usuário faça UPDATE da sua linha — inclusive de `is_admin`. O
`docs/MIGRACAO_RLS.sql` que fecharia isso **continua não aplicado**. Se a TV ao
vivo se apoiasse em `is_admin`, qualquer pessoa se promoveria a administrador e
abriria os canais. O e-mail de Auth não é editável por essa via.

Não alterei a conta, não alterei permissões administrativas existentes.

---

## 2. Fontes pesquisadas

Pesquisei emissoras abertas, canais públicos e plataformas com distribuição
oficial em HLS. **Descartei todas as playlists de terceiros** que apareceram na
busca (agregadores tipo iptv-org) — não são fonte oficial e não há como
confirmar autorização de distribuição.

Critério de aprovação: manifesto responde 200 **e** o segmento de vídeo
responde 200 com bytes reais. Manifesto que responde mas não entrega segmento
não é canal funcionando.

---

## 3. Canais APROVADOS (4)

| Canal | Categoria | Fonte | Resolução | Teste |
|---|---|---|---|---|
| **TV Brasil** | Canais abertos | EBC (oficial) | HLS multi-faixa | manifesto + segmento 200 |
| **Canal Gov** | Notícias | EBC (oficial) | HLS multi-faixa | manifesto + segmento 200 |
| **TV Câmara** | Notícias | Câmara dos Deputados (oficial) | **1080p** | manifesto + segmento 200 |
| **TV Cultura** | Variedades | Fundação Padre Anchieta / UOL (oficial) | HLS multi-faixa | manifesto + segmento 200 |

Todos em `https`, todos com host na allowlist do proxy.

---

## 4. Canais PENDENTES

| Canal | Situação |
|---|---|
| **TV Senado** | Página oficial não expõe endpoint HLS público; o player é embutido por JS e não consegui extrair a URL sem contornar a proteção. **Não cadastrei.** |
| **TV Justiça** | Mesma situação — SPA com player próprio, sem manifesto acessível. **Não cadastrei.** |
| **TV Escola** | Endpoint EBC testado não respondeu. **Não cadastrei.** |

---

## 5. Canais REPROVADOS

| Canal | Motivo |
|---|---|
| **Globo, SBT, Record, Band** | Transmissão fechada/geobloqueada, com DRM ou autenticação de assinatura. Incorporar exigiria contornar proteção — proibido pela tarefa. |
| **GloboNews, SporTV, Premiere** | Canais por assinatura. Sem distribuição aberta. |
| **Playlists de agregadores** | Origem não oficial, sem autorização verificável. |

**Consequência prática:** a TV ao vivo hoje tem 4 canais públicos. Os canais
comerciais que você citou **não têm fonte legal aberta** — para tê-los seria
preciso um contrato de distribuição com cada emissora, não uma mudança de código.

---

## 6. Testes efetivamente realizados

### Automatizados — 22 asserções novas, todas passando

`node scripts/test-live-tv.mjs`

| Bloco | Cobertura |
|---|---|
| Regra de acesso | proprietário liberado em privado; outro usuário **negado**; sem e-mail negado; comparação sem caixa/espaço; público libera; valor ambíguo (`1`, `yes`, `TRUE `) **não** liga o modo público |
| Allowlist (SSRF) | host oficial aceito; host de outro canal recusado; host parecido (`evil-tvbrasil-...`) recusado; `http://` recusado; `127.0.0.1`, `localhost`, `169.254.169.254`, `10.0.0.1` recusados; URL inválida não derruba |
| Catálogo | ids únicos; categoria existente; URL https e na própria allowlist; nome/logo/status presentes; host só em `.gov.br/.leg.br/.jus.br/.ebc/.uol` |
| Reescrita da playlist | toda URI filha volta pelo proxy com o id do canal; URI absoluta não vaza o CDN; diretiva `URI="..."` reescrita; segmentos recebem `seg.mp4` |

### Suíte completa — sem regressão

```
test-live-tv        22 passaram, 0 falharam
test-pix            55 passaram, 0 falharam
test-card           29 passaram, 0 falharam
test-tv-bridge      56 verificações, 0 falha
test-video-quality  69 passaram, 0 falharam
```

### Rotas em produção

```
/api/live-tv/access    → 401  (anônimo bloqueado)
/api/live-tv/channels  → 401  (anônimo bloqueado)
/api/live-tv/stream    → 401  (anônimo bloqueado)
/  /filmes  /series  /tv-ao-vivo  /api/health → 200
```

### Local (servidor Express)

Anônimo → **401** nas três rotas. Token inválido → **503** (Supabase não
configurado neste sandbox, não há credencial local).

---

## 7. Arquivos modificados

### Novos

| Arquivo | Papel |
|---|---|
| `server/lib/live-tv.js` | Catálogo, regra de acesso, allowlist |
| `server/routes/live-tv.js` | 3 rotas + proxy HLS com reescrita |
| `src/lib/liveTv.ts` | Cliente da API |
| `src/pages/LiveTvPage.tsx` | Página + player próprio (hls.js) |
| `tv/.../ui/screens/TvLiveScreen.kt` | Grade de canais da TV |
| `tv/.../ui/screens/TvLivePlayer.kt` | Player próprio da TV (ExoPlayer) |
| `scripts/test-live-tv.mjs` | 22 asserções |

### Alterados (pontuais)

`server/index.js` (mount) · `src/App.tsx` (rota lazy) · `src/components/Navbar.tsx`
(aba condicional) · `src/styles/global.css` (bloco `live-*` no fim) ·
`TvViewModel.kt` (estado + 2 funções) · `Models.kt` (4 data classes) ·
`MovieFlixApi.kt` (3 funções) · `MainActivity.kt` (rota + import + 1 efeito) ·
`TvComponents.kt` (1 parâmetro + 1 linha) · `build.gradle.kts` (versão) ·
`build-apks.yml` (1 passo de teste)

**Nenhum arquivo do player de filmes/séries foi tocado.**

---

## 8. Compilação

| Item | Resultado |
|---|---|
| `npx tsc -b` | 0 erros |
| `npm run build` | sucesso |
| CI run `46185219535` | **Build mobile** success · **Build TV** success |
| APK TV | 11.005.373 bytes · `versionName 1.0.18` lido do `AndroidManifest.xml` |
| Classes no APK | `TvLiveScreen`, `TvLivePlayer`, `live-tv` presentes em `classes2.dex` |

Duas falhas de compilação no caminho, ambas minhas e ambas corrigidas:

1. **Comentário aninhado.** Kotlin aninha `/* */`. O texto `/api/live-tv/*`
   dentro de um comentário abriu um segundo bloco → `Unclosed comment`.
2. **Import faltante.** `MainActivity.kt` importa cada tela individualmente;
   `TvLiveScreen` não entrou → `Unresolved reference`.

---

## 9. Testes de segurança

| Verificação | Resultado |
|---|---|
| Rota exige sessão | ✅ 401 sem token |
| Autorização por identidade | ✅ e-mail de Auth, não `is_admin` |
| Outro usuário bloqueado | ✅ 22 asserções + 403 na rota |
| Proxy não é aberto (SSRF) | ✅ allowlist exata por canal, só https |
| URL da emissora não vaza | ✅ reescrita; cliente só vê `/api/live-tv/stream` |
| Sessão exigida em cada segmento | ✅ middleware roda por requisição |
| Modo público não liga sozinho | ✅ só `LIVE_TV_PUBLIC=true` exato |
| Credenciais em log | ✅ nenhuma; token só no remote do git |

---

## 10. Filmes e séries intactos

- Player de filmes/séries: **não modificado** (nenhum arquivo tocado).
- Limite de qualidade (720p/1080p/2160p): **não modificado** — 69 testes passando.
- Catálogo, Supabase, planos, preços, pagamentos, autenticação, perfis,
  favoritos, histórico, painel admin: **não modificados**.
- Nenhuma tabela criada, alterada ou apagada. Nenhuma migração executada.

O módulo é independente por construção: rotas próprias, player próprio, CSS com
prefixo `live-`, estado próprio no ViewModel.

---

## 11. Somente Kevin tem acesso

**Sim, hoje.** Modo `private` (padrão, `LIVE_TV_PUBLIC` ausente).

- A aba só aparece depois de o servidor responder `allowed: true`.
- Digitar `/tv-ao-vivo` na barra de endereço cai na página, que consulta o
  servidor e mostra "indisponível" — e as APIs devolvem 403.
- No APK, a aba só entra no menu com `liveAllowed` vindo do backend.

**Para liberar aos assinantes:** cadastrar `LIVE_TV_PUBLIC=true` na Velixir e
reiniciar. Não precisa recompilar nada — nem site, nem APK.

---

## 12. O que NÃO foi testado

Sendo explícito, porque a tarefa proíbe declarar teste que não houve:

- **Não abri a TV ao vivo logado como Kevin.** O sandbox não tem credencial do
  Supabase, então o caminho autenticado (200 com `allowed: true`) não rodou
  aqui. O que provei: anônimo → 401, token inválido → 503, e as 22 asserções da
  regra de acesso.
- **Não vi um canal tocando.** Sem navegador com sessão e sem aparelho. Provei
  que os 4 manifestos e seus segmentos respondem 200 com bytes reais via curl.
- **Não instalei o 1.0.18 numa TV.** Compilado e publicado pelo CI; o
  `versionName` foi lido de dentro do APK, mas a navegação com o controle não
  foi observada por mim.
- **Emulador do CI ainda rodando** quando encerrei (etapa 20 de 24). As etapas
  que importam — testes, Build mobile, Build TV, verificação dos APKs,
  publicação — passaram.

---

## 13. Pendências do proprietário

1. **Testar logado.** Abrir `/tv-ao-vivo` com a conta Kevin e confirmar que a
   aba aparece e os 4 canais tocam.
2. **Decidir sobre os canais comerciais.** Globo/SBT/Record/Band exigem contrato
   de distribuição — não é trabalho de código.
3. **Aplicar `docs/MIGRACAO_RLS.sql`.** Continua aberto e é mais grave que
   qualquer item desta entrega: hoje qualquer usuário se dá plano premium e vira
   admin com um INSERT direto no PostgREST.
