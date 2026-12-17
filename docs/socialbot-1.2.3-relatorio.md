# Social Bot PRO 1.2.3 — diagnóstico do login Instagram, login automático e nova interface

Data: 2026-12-17 · Branch: `main` · Produção: https://movieflix.velixir.run

## 1. Causa exata do erro "O Login do Facebook está indisponível para este app no momento"

O fluxo implementado é **Facebook Login** (`https://www.facebook.com/v21.0/dialog/oauth`,
`graph.facebook.com`, `fb_exchange_token`, `me/accounts`, escopos `instagram_*` / `pages_*`).
Isso está correto e não foi trocado.

Diagnóstico feito contra a produção:

- `GET /api/instagram/authorize?state=…&client=socialbotpro` → **302** para
  `https://www.facebook.com/v21.0/dialog/oauth` com:
  - `client_id=1646084620598586` (App ID configurado no Velixir)
  - `redirect_uri=https://movieflix.velixir.run/api/instagram/callback` (exatamente o cadastrado)
  - `response_type=code`
  - `scope=instagram_basic,instagram_content_publish,instagram_manage_comments,pages_show_list,pages_read_engagement,business_management`
  - `state` assinado com HMAC (payload `{"s":"…","c":"socialbotpro"}`)
- Seguindo o redirecionamento com User-Agent mobile, o Facebook devolve
  `m.facebook.com/login.php?...` e, ao carregar, uma página de erro genérica
  ("Sorry, something went wrong") — o mesmo sintoma do "Login do Facebook indisponível".

**Conclusão:** a URL, o App ID, o redirect URI e os escopos estão corretos. O erro vem do
**painel do Meta Developers**, não do código: o app `Instpublisher` não tem o produto
**Login do Facebook** (Facebook Login for Business) configurado/ativo, ou o app está em modo
Development sem a conta como testadora, ou a Redirect URI não está salva na lista de URIs
válidas do OAuth. Nada disso é alterável por código nem por variável de ambiente.

## 2. O que o proprietário precisa fazer no Meta Developers

1. Abrir https://developers.facebook.com/apps → app **Instpublisher** (App ID 1646084620598586).
2. **Adicionar produto → Login do Facebook** (ou "Login do Facebook para Empresas", se for o
   caso de uso escolhido). Sem esse produto o diálogo `dialog/oauth` responde indisponível.
3. Em **Login do Facebook → Configurações**, cadastrar em *URIs de redirecionamento do OAuth
   válidos* exatamente: `https://movieflix.velixir.run/api/instagram/callback`.
4. Em **Configurações do app → Básico**, confirmar que o domínio `movieflix.velixir.run` está
   em *Domínios do app*.
5. Em **Funções → Funções**, adicionar a conta Instagram profissional como **Testador** (ou
   Administrador) enquanto o app estiver em modo Development.
6. Confirmar que a conta é **Business/Creator** e está vinculada a uma Página do Facebook.
7. Em **App Review → Permissões e recursos**, verificar `instagram_basic`,
   `instagram_content_publish`, `instagram_manage_comments`, `pages_show_list`,
   `pages_read_engagement`, `business_management`. Em Development elas funcionam para
   testadores; para contas externas exigem Advanced Access.
8. Quando tudo estiver salvo, testar de novo pelo app (Perfil → Conectar Instagram).

## 3. O que foi corrigido no app Android (1.2.3 / versionCode 5)

- **Login automático após o login próprio:** `AppViewModel.ensureInstagramConnected()` é
  chamado após `login()`. Se já existe conta conectada e o token está válido, não faz nada.
  Se o token expirou, tenta `POST /api/socialbot/instagram/refresh-token` antes de pedir nova
  autorização. Se não há conta, abre o OAuth oficial uma vez por sessão.
- **Tratamento de erro/cancelamento:** `MainActivity` lê `error=access_denied` e falhas do
  `claim`; `AppViewModel.reportOAuthError()` expõe a mensagem; `AppRoot` mostra um banner com
  **Tentar novamente** e **Fechar**.
- **Nova navegação:** barra inferior com 5 destinos (Início, Perfil, Posts, Fila, Mais),
  rótulos de uma linha (`maxLines=1`, `softWrap=false`), e a aba **Mais** agrupa Seguidores,
  Mensagens, Automações, Agendamentos, Histórico e Configurações.
- **Novo painel Início:** cartão da conta conectada (usuário, estado, seguidores/posts/seguindo
  quando a API devolve), estado das automações, atalhos e histórico recente.
- **Tema escuro MovieFlix** com cards arredondados e espaçamento consistente.

Nenhuma funcionalidade existente foi removida. Nenhuma credencial, variável de ambiente ou
parte do MovieFlix principal foi alterada.

## 4. Testes

| Suíte | Resultado |
|---|---|
| `scripts/test-socialbot-api.mjs` | 30 aprovados, 0 reprovados |
| `scripts/test-socialbot-login.mjs` | 10 passaram, 0 falharam |
| `scripts/test-instagram-oauth.mjs` | 40 passou, 0 falhou |
| `scripts/test-socialbot-ui-fixes.mjs` | 7 passaram, 0 falharam |
| `scripts/socialbot-selftest.mjs` | ok |

O APK 1.2.3 é compilado pelo workflow `build-socialbot-pro.yml` no GitHub Actions (o sandbox
não tem Android SDK). A conexão real com o Instagram só pode ser validada depois do passo 2.
