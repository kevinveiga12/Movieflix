# Social Bot PRO 3.0.1 — correção do ERR_UNKNOWN_URL_SCHEME na WebView do Instagram

## 1. Problema e causa raiz

Ao abrir a aba Instagram, a WebView recebia do próprio Instagram um link
`intent://applink.instagram.com/?ig_mid=...#Intent;action=android.intent.action.VIEW;scheme=https;end`.
O `WebViewClient` devolvia `false` em `shouldOverrideUrlLoading` para qualquer URL,
então a WebView tentava carregar o esquema `intent://` como se fosse uma página —
esquema que a WebView não conhece — e exibia `net::ERR_UNKNOWN_URL_SCHEME`.

## 2. O que foi corrigido

- **`v3/InstagramUrlPolicy.kt` (novo)** — política pura de decisão de URL:
  - `https://` carrega na WebView; `http://` é promovido para `https://`.
  - `intent://` é interpretado com segurança: exige `#Intent`, host do Instagram
    (ou `*.instagram.com` / `*.facebook.com`), ação `VIEW` quando presente, pacote
    `com.instagram.android` quando presente e componente dentro do pacote do Instagram.
    O `applink.instagram.com` é reescrito para `https://www.instagram.com/...` com o
    mesmo caminho/query, então a navegação continua dentro da WebView.
  - Sem alternativa https, só abre o app oficial se ele estiver instalado; caso
    contrário bloqueia com mensagem clara.
  - `javascript:`, `file:`, `content:`, `data:`, `blob:`, `about:` e esquemas
    desconhecidos são bloqueados com mensagem; `tel:` e `mailto:` vão para o
    handler do sistema.
- **`v3/InstagramWebViewManager.kt`** — `shouldOverrideUrlLoading` (API 24+ e legado)
  passa a delegar para a política; `onReceivedError` traduz `ERR_UNKNOWN_URL_SCHEME`
  em mensagem amigável; `appContext` guardado para checar pacote instalado e abrir
  intents externos permitidos. Cookies, sessão, login manual, seleção de arquivos e
  `logout()` não foram alterados.
- **Versão** — `versionName 3.0.1`, `versionCode 14`; User-Agent atualizado para
  `MovieFlixSocialBotPRO/3.0.1`. Package `run.velixir.socialbotpro`, assinatura,
  Room v7 e migrações intactos.

## 3. Testes executados

- `bash scripts/test-socialbot-local.sh` (kotlinc 2.0.21 + JVM): 38 verificações
  existentes do V3 + **22 verificações novas** da `InstagramUrlPolicy`, 0 falhas.
  Cobrem: HTTPS normal, `intent://` do applink, intent malformado, esquema
  desconhecido/perigoso, Instagram instalado vs não instalado, intent para outro
  pacote/host/ação/componente, `tel:`/`mailto:`, URL vazia.
- Teste JUnit `app/src/test/.../InstagramUrlPolicyTest.kt` adicionado (mesmos casos).
- CI **Build Social Bot PRO**, run **50146524966**, commit `6f7f035`: **success**.
  Build Release assinado, APK publicado em `storage/apps/socialbot-pro.apk`.
- Testes 8–10 do pedido (retorno à WebView após navegação externa, preservação de
  cookies/sessão, navegação normal após redirecionamento) estão cobertos apenas por
  lógica pura e inspeção do código — **não** por teste instrumentado em aparelho.

## 4. Publicação

- Commit da correção: `6f7f035`
- Commit do APK: `2bde3c8` (`chore(apk): publica o Social Bot PRO 2026-12-17T20:12Z`)
- APK: `storage/apps/socialbot-pro.apk` — 4.663.511 bytes
- SHA-256: `57d590f1da06f5f145b1bde10da5c0fb082fe1f2f781996906670da438c98aba`
- Manifesto `storage/apps/socialbot-pro-version.json`: versão 3.0.1, versionCode 14.

## 5. Pendente — validação no aparelho físico

Não há emulador Android nem aparelho disponível neste ambiente. O critério de
aceitação (abrir o Social Bot, entrar na aba Instagram, carregar sem
`ERR_UNKNOWN_URL_SCHEME` e continuar a navegação) **depende de teste no Samsung
físico**. O APK compilou e os testes de lógica passaram; isso não prova o
comportamento da WebView real com o Instagram.
