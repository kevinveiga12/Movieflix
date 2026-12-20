# VYBE — Connect Your World

Plataforma social completa com ambientes **separados** para adolescentes (14–17) e adultos (18+), backend próprio, banco SQLite, autenticação, painel administrativo e aplicativo Android.

## Estrutura

```
vybe/
 server/          Backend Node.js + Express + SQLite (better-sqlite3)
   ├── src/
   │   ├── db.js        Schema e regras de idade/ambiente
   │   ├── auth.js      JWT, sessões, middleware
   │   ├── server.js    App Express
   │   └── routes/      auth.js, social.js, admin.js
   └── test/        Testes automatizados (node:test)
 web/             Frontend React + Vite (mobile-first, tema claro/escuro)
 android/         App Android (Kotlin + WebView híbrido, splash, ícone)
 docs/            Documentação de arquitetura, segurança e Play Store
 .github/workflows/  CI: testes + build do APK
```

## Rodar localmente

```bash
cd server && npm install && npm start        # API em http://localhost:3000
cd web && npm install && npm run dev         # Frontend em http://localhost:5173
cd server && npm test                        # Testes do backend
```

## Variáveis de ambiente

Copie `server/.env.example` para `server/.env` e defina os valores. Nunca commite `.env`.

## Administrador principal

1. Cadastre a conta com o e-mail `veigakevin71@gmail.com` pelo app.
2. Defina `VYBE_ADMIN_BOOTSTRAP_TOKEN` no servidor.
3. Chame `POST /api/bootstrap/admin` com o header `x-bootstrap-token: <token>`.
4. A conta passa a ter papel `admin` e acesso a `/api/admin/*`.

## Separação Teen/Adult

A separação é aplicada no backend em todas as rotas: descoberta, likes, matches, chat, grupos, eventos, feed e radar. O ambiente é derivado da data de nascimento no cadastro e nunca pode ser alterado pelo usuário. Ver `docs/ARQUITETURA.md`.

## Android

O APK é gerado pelo GitHub Actions (`.github/workflows/android.yml`) a cada push em `android/` e publicado em **Releases**. O app carrega `https://vybe.velixir.run` (configurável em `android/app/build.gradle` → `APP_URL`).

## Licença

Projeto privado de kevinveiga12.

## Integração no repositório MovieFlix (1.3.2)

O VYBE vive em `vybe/` dentro do repositório MovieFlix e é montado no mesmo
processo Express, em um subcaminho isolado:

- Web: `https://movieflix.velixir.run/vybe/`
- API: `https://movieflix.velixir.run/vybe/api/...`
- Health: `https://movieflix.velixir.run/vybe/api/health`

O MovieFlix continua na raiz. O VYBE mantém banco SQLite, autenticação, rotas e
variáveis `VYBE_*` próprios. O SQLite é espelhado no Supabase Storage (bucket
`vybe`) para sobreviver a redeploys. Ver `docs/RELATORIO-1.3.2.md`.
