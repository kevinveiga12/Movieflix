# VYBE 1.3.2 — Integração no repositório MovieFlix (hospedagem reaproveitada)

## Resumo
O VYBE passou a viver em `vybe/` dentro do repositório `kevinveiga12/Movieflix` e é
montado no mesmo processo Express do MovieFlix, em um subcaminho isolado:

- Frontend: `https://movieflix.velixir.run/vybe/`
- API: `https://movieflix.velixir.run/vybe/api/...`
- Health: `https://movieflix.velixir.run/vybe/api/health`

O MovieFlix continua na raiz (`/`, `/api/...`) sem alteração de comportamento.

## Estrutura
```
Movieflix/
├── server/            (MovieFlix — inalterado, exceto o bloco mountVybe)
├── src/               (MovieFlix — inalterado)
├── vybe/
│   ├── server/        backend próprio (Express + SQLite)
│   ├── web/           frontend próprio (React + Vite, base /vybe/)
│   ├── android/       app próprio (run.vybe.app)
│   ├── docs/
│   ├── package.json
│   └── README.md
└── .github/workflows/vybe-test.yml, vybe-android.yml
```

## Como a hospedagem foi reaproveitada
- `server/index.js` importa `vybe/server/src/mount.js` e chama `mountVybe(app, '/vybe')`
  **antes** do frontend estático e do fallback SPA do MovieFlix.
- O VYBE não abre porta própria quando montado (`isDirectRun` em `server.js`).
- `scripts/build.mjs` compila `vybe/web` no mesmo build do MovieFlix; se o build do
  VYBE falhar, o MovieFlix não é derrubado.
- Dependências do VYBE (`bcryptjs`, `better-sqlite3`, `jsonwebtoken`, `nodemailer`)
  foram adicionadas ao `package.json` raiz.

## Isolamento
- Rotas: `/vybe/*` é tratado pelo VYBE; `/api/*` continua do MovieFlix.
- Autenticação: JWT próprio (`VYBE_JWT_SECRET`), sessões em tabela própria.
- Banco: SQLite próprio (`VYBE_DB_PATH`), schema próprio.
- Variáveis: apenas `VYBE_*` (ver `.env.example`).
- Nenhuma tabela, rota ou variável operacional do MovieFlix é compartilhada.

## Persistência do banco
O container da Velixir é efêmero. O VYBE espelha o SQLite no **Supabase Storage**,
em bucket próprio `vybe` / objeto `vybe.db`, usando `SUPABASE_URL` +
`SUPABASE_SERVICE_ROLE_KEY` já presentes no ambiente:

- boot: `restoreDb()` baixa o banco antes de abrir o SQLite;
- runtime: `startSync()` envia o arquivo quando muda (padrão 15 s);
- shutdown: flush em SIGTERM/SIGINT.

O health check informa `persistence`:
- `supabase-storage` — persistência real ativa;
- `ephemeral` — sem credenciais Supabase; o banco não sobrevive a redeploy;
- `memory` — `VYBE_DB_PATH=:memory:`.

## Variáveis necessárias na Velixir
| Variável | Obrigatória | Observação |
|---|---|---|
| `VYBE_JWT_SECRET` | sim | segredo forte (64+ caracteres) |
| `VYBE_DB_PATH` | sim | ex.: `/tmp/vybe.db` (espelhado no Storage) |
| `VYBE_APK_DIR` | opcional | diretório dos APKs do VYBE |
| `VYBE_ADMIN_EMAIL` | sim | e-mail do administrador |
| `VYBE_ADMIN_BOOTSTRAP_TOKEN` | sim | token único de bootstrap |
| `VYBE_MP_ACCESS_TOKEN` | opcional | Mercado Pago do VYBE |
| `VYBE_MP_WEBHOOK_SECRET` | opcional | webhook do VYBE |
| `VYBE_STORAGE_BUCKET` | opcional | padrão `vybe` |
| `VYBE_STORAGE_OBJECT` | opcional | padrão `vybe.db` |

## Android
- Package: `run.vybe.app`
- `APP_URL`: `https://movieflix.velixir.run/vybe`
- versionCode 4 / versionName 1.3.2
- APK continua exclusivo do painel administrativo do VYBE (`/vybe/api/admin/android/download`).

## Testes executados
- `vybe/server`: 31/31 testes passando.
- `vybe/web`: `vite build` concluído (base `/vybe/`).
- Smoke local com o servidor MovieFlix:
  - `GET /vybe/api/health` → `{"ok":true,"service":"vybe","version":"1.3.2",...}`
  - `GET /vybe/` → HTML do VYBE com assets em `/vybe/assets/...`
  - `GET /vybe/qualquer/rota` → 200 (SPA do VYBE, não o index do MovieFlix)
  - `GET /api/health` → MovieFlix ok
  - cadastro e login VYBE → 201/200
  - `/vybe/api/admin/android` sem token → 401
  - `/api/admin/apps/socialbot` sem token → 401
