# VYBE 1.3.0 — Relatório de entrega

## Resumo
Ajustes finais: identidade visual com a logo oficial, seção "Aplicativo Android" no painel
administrativo (upload/download real de APK), preparação para Google Play (AAB) e diagnóstico
de backend. Nenhuma funcionalidade existente foi recriada ou removida.

## 1. Backend e endereço
- O MovieFlix está hospedado na Velixir (app `movieflix`, `movieflix.velixir.run`).
- **Não é possível** o VYBE usar o mesmo endereço/domínio agora:
  - A Velixir recusou a criação de um segundo app: `You have reached the maximum number of apps for this plan.`
  - Compartilhar rotas do domínio do MovieFlix exigiria alterar o servidor/deploy do MovieFlix, o que é proibido.
- O VYBE mantém backend, banco SQLite, variáveis `VYBE_*`, autenticação e painel próprios.
- Para publicar o VYBE: liberar um slot de app no plano Velixir (ou outro host Node 22 com volume
  persistente), definir as variáveis próprias (`VYBE_JWT_SECRET`, `VYBE_DB_PATH`,
  `VYBE_ADMIN_BOOTSTRAP_TOKEN`, `VYBE_MP_ACCESS_TOKEN`, `VYBE_MP_WEBHOOK_SECRET`) e apontar um
  subdomínio próprio (ex.: `vybe.velixir.run`).
- O MovieFlix não foi modificado em nenhum arquivo, variável ou banco.

## 2. Logo oficial
Aplicada a partir da imagem oficial (1254×1254), sem redesenho e sem distorção:
- Web: `web/public/logo.png` (512), `logo-192.png`, `favicon.png`, `favicon-32.png`,
  `apple-touch-icon.png`; usada em login/cadastro, cabeçalho, tela de carregamento e favicon.
- Android: `mipmap-{mdpi..xxxhdpi}/ic_launcher.png` e `ic_launcher_round.png`,
  ícone adaptativo (`ic_launcher_foreground.png` + `ic_launcher_background.png`),
  splash (`splash_logo.png` e `themes.xml`).
- Play Store: `play-store/icon-512.png` e `play-store/feature-graphic-1024x500.png`.

## 3. Painel administrativo — Aplicativo Android
- Tabela `app_releases` no SQLite do VYBE.
- Rotas (todas exigem admin):
  - `GET /api/admin/android` — release atual e histórico.
  - `POST /api/admin/android` — upload do APK (valida assinatura ZIP `PK`), calcula SHA-256,
    arquiva a release publicada anterior.
  - `PATCH /api/admin/android/:id` — altera status (`testing`/`published`/`archived`).
  - `GET /api/admin/android/download` — download autenticado do APK atual (ou `?id=`).
- Arquivos em `VYBE_APK_DIR` ou `<dir do banco>/apk`.
- No web, aba **Admin** (visível só para `role=admin`) com versão, data, status, tamanho,
  SHA-256, botão "Baixar APK" e formulário de publicação de nova versão.

## 4. Google Play
- `versionName 1.3.0`, `versionCode 3`, package `run.vybe.app`.
- Workflow gera APK debug e AAB release (`bundleRelease`), publicados na Release.
- Assinatura de release via secrets (`VYBE_KEYSTORE_BASE64`, etc.) — nenhuma chave no repositório.
- Checklist em `docs/PLAY_STORE.md`.

## 5. Testes
- Backend: `npm test` — 31/31 passando (inclui 5 novos de admin/APK: 403 não-admin, 404 sem
  release, upload+download com bytes iguais e SHA-256, rejeição de arquivo não-APK).
- Web: `npm run build` — OK.
- APK/AAB: gerados pelo GitHub Actions após o push (não há Android SDK neste ambiente).

## 6. Pendências manuais
- Liberar app/slot na Velixir e configurar as variáveis `VYBE_*` para o deploy.
- Gerar keystore de upload e cadastrar os secrets no GitHub para AAB assinado.
- Publicar na Play Console (política de privacidade, Data safety, classificação etária).
