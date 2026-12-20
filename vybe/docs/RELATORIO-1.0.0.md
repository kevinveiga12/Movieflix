# VYBE 1.0.0 — Relatório de entrega

## Links
- Repositório: https://github.com/kevinveiga12/VYBE
- APK (Release): https://github.com/kevinveiga12/VYBE/releases/download/v1.0.0-build3/app-debug.apk
- Release: https://github.com/kevinveiga12/VYBE/releases/tag/v1.0.0-build3

## O que foi implementado
- Backend Node.js + Express + SQLite com 19 tabelas, JWT com sessões revogáveis, bcrypt, recuperação de senha, verificação de e-mail, Google (validação de ID token), telefone (código com hash e limites).
- Separação Teen/Adult aplicada no backend em descoberta, likes, matches, chat, grupos, eventos, feed e radar.
- Likes (limite 50/dia no gratuito), Super Like Premium, matches, chat somente após match, bloqueios, denúncias, notificações, radar com distância arredondada (mín. 1 km).
- Painel administrativo: estatísticas, usuários, status, premium, denúncias, logs.
- Frontend React + Vite mobile-first com tema claro/escuro.
- Android Kotlin (WebView híbrido) com splash, ícone adaptativo, tratamento offline, package `run.vybe.app`.
- GitHub Actions: testes + build web; build do APK e Release automática.

## Testes
- Backend: 15/15 passando (node:test), incluindo bloqueio de like/chat/grupo/evento cruzado Teen/Adult, limite de 50 likes, menor de 14 recusado, teen sem localização, admin protegido, reset de senha invalidando sessões.
- CI: workflow "VYBE Tests" success; "Build VYBE APK" success.
- Smoke local: /api/health 200, frontend 200, APK 200.

## Pendências externas
- Deploy do backend em HTTPS (o APK aponta para https://vybe.velixir.run).
- Variáveis: VYBE_JWT_SECRET, VYBE_ADMIN_BOOTSTRAP_TOKEN, GOOGLE_CLIENT_ID, SMS_PROVIDER_URL.
- Keystore de release e secrets no GitHub para AAB assinado.
- Play Console: política de privacidade, classificação, Families Policy.
