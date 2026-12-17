# Social Bot PRO 3.0.2 — correção do loop infinito no Instagram WebView

## Causa raiz comprovada

Em `InstagramUrlPolicy.kt` (3.0.1), todo `intent://applink.instagram.com/...` era reescrito para
`https://www.instagram.com/...` e devolvido como `LoadInWebView`. O `InstagramWebViewManager`
chamava `view.loadUrl(...)` a partir de `shouldOverrideUrlLoading`. A página do Instagram
devolvia novamente o mesmo App Link, que era reescrito de novo — ciclo sem fim, sem nenhuma
memória de URLs já processadas nem limite de redirecionamentos.

O loop acontecia em `shouldOverrideUrlLoading` → `loadUrl` (não em redirecionamento HTTP).

## Correção

1. **`applink.instagram.com` não é mais reescrito.** Esse host é o deep link do app e não tem
   equivalente web confiável. A política agora devolve `Block` com mensagem clara e mantém a
   página atual — sem recarregar nada.
2. **`InstagramNavigationGuard`** (novo, na mesma classe pura):
   - não recarrega a URL que já está carregada (comparação normalizada: sem `www.`, sem barra final, sem fragmento);
   - não repete uma URL processada nos últimos 10 s;
   - bloqueia ciclos A→B→A;
   - limita a 3 redirecionamentos consecutivos na janela;
   - `reset()` em `reload()`, `goBack()` e `load()` (ação do usuário) libera a navegação legítima.
3. **Intent com destino https declarado** (ex.: `intent://www.instagram.com/p/ABC/#Intent;...`)
   usa o destino real, não o domínio principal.
4. **Log de navegação** (`navLog`, últimas 30 URLs sem query string/fragmento) para diagnóstico —
   sem cookies, senhas ou tokens.
5. `InstagramWebViewManager` usa o guard em `handleUrl`; UA atualizado para 3.0.2.

## Preservado

Package `run.velixir.socialbotpro`, assinatura, Room v7 e migrações, cookies/sessão, login manual,
seleção de arquivos, automações, histórico, telas. Nenhum cookie/cache é limpo automaticamente.
Sem Meta Developers/OAuth/Graph API.

## Testes

`bash scripts/test-socialbot-local.sh` — 38 verificações existentes + **36 novas** (0 falhas):
HTTPS normal, `intent://applink`, conversão de intent com destino https, retorno repetido do
mesmo intent, ciclo A→B→A, repetição da mesma URL, intent malformado, destino externo não
autorizado, navegação normal depois, reset após ação do usuário, normalização www/barra.
JUnit `InstagramUrlPolicyTest.kt` atualizado (4 novos testes).

## Publicação

- Commit da correção: `689bd43`
- CI **Build Social Bot PRO** run **50148697828** — success
- APK: `storage/apps/socialbot-pro.apk` — 4.663.511 bytes
- SHA-256: `07e04862be5db040d49abcff90e89471e843d4088eef34adc78ebec871fda7d5`
- Manifesto: versão 3.0.2, versionCode 15
- Produção: `/api/health` ok (release novo), download sem token → 401

## Limitação restante

Sem aparelho/emulador neste ambiente. A validação final — tocar em "Abrir Instagram", carregar
sem loop e navegar — depende do Samsung físico.
