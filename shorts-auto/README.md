# MovieFlix Shorts Auto

Aplicativo Android que publica varios videos da galeria no seu canal do YouTube
(Shorts) automaticamente, um por vez, com intervalo configuravel.

## Como funciona

- **Login**: OAuth 2.0 oficial do Google (PKCE, app instalado). A senha e digitada
  na pagina do Google; o app nunca a ve. Tokens ficam cifrados no Android Keystore.
- **Selecao**: seletor nativo de videos do Android (ACTION_OPEN_DOCUMENT), selecao multipla sem limite de 20; a selecao e persistida.
- **Fila**: publica em ordem, com pausa/continuar/cancelar, intervalo entre videos,
  retry so dos que falharam e nunca reposta um publicado. A fila e salva em disco.
- **Segundo plano**: ForegroundService (dataSync) com notificacao de progresso.
- **Titulo/descricao padrao**: editaveis, com opcao de adicionar #Shorts.
- **Configuracoes**: visibilidade, intervalo, categoria, limite por fila, auto-start.
- **Historico**: lista de publicacoes com videoId.

## Configuracao do Google Cloud (uma vez)

1. Acesse https://console.cloud.google.com e crie/selecione um projeto.
2. Ative a **YouTube Data API v3** (APIs e servicos -> Biblioteca).
3. Em **Tela de consentimento OAuth**, configure como Externo e adicione seu e-mail
   como usuario de teste (ou publique o app).
4. Em **Credenciais -> Criar credenciais -> ID do cliente OAuth**, escolha
   **Aplicativo para computador** (Desktop app). Nao precisa de SHA-1: o app
   usa o fluxo oficial de app nativo com PKCE e redirect loopback
   `http://127.0.0.1:<porta>/oauth2redirect`.
5. Copie o Client ID e cole em **Configuracoes** no app (ou compile com
   `-PgoogleClientId=...`).

## Build

O build oficial e o workflow `.github/workflows/build-shorts-auto.yml`
(GitHub Actions), que gera `storage/apps/shorts-auto.apk`.
