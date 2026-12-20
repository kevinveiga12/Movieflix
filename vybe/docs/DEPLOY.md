# VYBE — Deploy do backend

## Requisitos
- Node.js 20+
- Volume persistente para o SQLite (`VYBE_DB_PATH`, ex.: `/data/vybe.db`) e para os APKs (`VYBE_APK_DIR`, ex.: `/data/apk`)

## Variáveis de ambiente (próprias do VYBE — nunca compartilhar com o MovieFlix)
| Variável | Obrigatória | Descrição |
|---|---|---|
| `PORT` | não | Porta HTTP (padrão 3000) |
| `NODE_ENV` | sim | `production` |
| `VYBE_DB_PATH` | sim | Caminho do banco SQLite próprio |
| `VYBE_JWT_SECRET` | sim | Segredo forte (64+ caracteres) |
| `VYBE_ADMIN_EMAIL` | sim | `veigakevin71@gmail.com` |
| `VYBE_ADMIN_BOOTSTRAP_TOKEN` | sim | Token único para promover o admin |
| `GOOGLE_CLIENT_ID` | opcional | Login Google |
| `SMS_PROVIDER_URL` | opcional | Envio real de SMS |
| `PAYMENT_PROVIDER_KEY` | opcional | Pagamento Premium |
| `VYBE_APK_DIR` | opcional | Diretório persistente dos APKs (padrão: `<dir do banco>/apk`) |

## Passos
1. `cd server && npm ci --omit=dev`
2. `cd web && npm ci && npm run build` (gera `web/dist`, servido pelo Express)
3. `NODE_ENV=production node server/src/server.js`
4. Verificar `GET /api/health` → `{"ok":true,"service":"vybe"}`

## Isolamento
- Banco, credenciais, domínio e logs são exclusivos do VYBE.
- Nenhuma tabela, variável ou arquivo do MovieFlix é utilizado.

## Infraestrutura compartilhada (1.3.1)
- A Velixir (plano Free) permite **1 app**; o MovieFlix ocupa esse slot. Não é
  possível criar um segundo app nem clonar o MovieFlix sem adicionar cartão.
- O MovieFlix não tem volume nem banco local (usa Supabase), então não há
  SQLite/volume compartilhável com segurança.
- O VYBE pode rodar em um subcaminho isolado com `VYBE_BASE_PATH=/vybe`
  (ex.: `https://host/vybe/api/health`). Vazio = raiz, como antes.
- Para montar dentro de outro app Express (somente com autorização do
  proprietário do host): `import { mountVybe } from './vybe/server/src/mount.js'; mountVybe(app, '/vybe');`
- O VYBE mantém banco, variáveis `VYBE_*`, autenticação e rotas próprios.

## Deploy dentro do MovieFlix (1.3.2)

O VYBE é montado em `/vybe` pelo `server/index.js` do MovieFlix
(`mountVybe(app, '/vybe')`). O build do MovieFlix (`scripts/build.mjs`) também
compila `vybe/web`. Não é necessário criar outro app/slot na Velixir.

- Web: `https://movieflix.velixir.run/vybe/`
- API: `https://movieflix.velixir.run/vybe/api/...`
- Health: `https://movieflix.velixir.run/vybe/api/health`

Variáveis `VYBE_*` devem ser cadastradas no app MovieFlix da Velixir. A
persistência do SQLite usa o Supabase Storage (bucket `vybe`), com
`SUPABASE_URL` + `SUPABASE_SERVICE_ROLE_KEY` já existentes.
