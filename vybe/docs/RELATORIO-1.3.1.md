# VYBE 1.3.1 — Reutilização da infraestrutura existente

## Resumo
Investigação concluída: **não é possível** colocar o VYBE online reaproveitando a
infraestrutura do MovieFlix sem contratar outro app/slot na Velixir ou alterar o
MovieFlix (o que a tarefa proíbe). O VYBE foi preparado para rodar em um
subcaminho isolado (`VYBE_BASE_PATH`) caso o proprietário autorize essa
alternativa no futuro. O MovieFlix não foi modificado.

## 1. O que foi investigado
- **Velixir (conta atual):** plano Free, `maxDeploymentSlots = 1`, 1 app em uso
  (`movieflix`, `ff356224-47e9-44d4-b54b-499c4fe1f990`, `movieflix.velixir.run`).
  - `POST /api/v1/apps` (Free e Hobby) → recusado:
    `Your free trial includes 1 app. Add a card on the billing page to raise that to 10...`
  - `POST /api/v1/apps/{movieflix}/forks` (somente código) → registro criado e
    marcado como `Failed` pelo mesmo limite de 1 app.
  - `GET /api/v1/databases` e `/api/v1/caches` → vazios (nenhum banco/cache
    compartilhável).
  - `GET /api/v1/apps/{movieflix}/volume` → `This app has no volume.`
  - `GET /api/v1/apps/{movieflix}/processes` → workers/cron exigem plano pago.
  - `GET /api/v1/apps/{movieflix}/domains` → apenas `movieflix.velixir.run` e
    `staging-movieflix.velixir.run`.
- **MovieFlix:** Node 22 + Express servindo frontend e API na mesma porta
  (`nixpacks.toml`, `server/index.js`), dados em Supabase (externo), sem volume
  persistente e sem banco local. Não há rota, tabela ou variável do VYBE nele.
- **VYBE:** backend Node + Express + SQLite (better-sqlite3, WAL), frontend
  React + Vite, Android Kotlin, painel admin com upload/download de APK
  (1.3.0), logo oficial aplicada, variáveis `VYBE_*` próprias.

## 2. Por que a reutilização não é viável agora
1. **Mesmo app/slot:** a Velixir só permite 1 app no plano atual; não há como
   criar um segundo app nem clonar o MovieFlix.
2. **Mesmo processo (subcaminho):** exigiria editar `server/index.js` do
   MovieFlix e fazer deploy dele — proibido pela tarefa ("não modificar o
   MovieFlix", "não fazer commits no repositório MovieFlix").
3. **Mesmo banco:** o MovieFlix não tem banco local nem volume; usa Supabase.
   Compartilhar SQLite entre processos/instâncias seria inseguro e não há
   volume onde persistir o arquivo do VYBE.
4. **Mesmo domínio:** as rotas do MovieFlix ocupam `/api/*`; um subcaminho
   `/vybe` só funcionaria com alteração no servidor do MovieFlix.

## 3. O que foi implementado nesta versão
- `server/src/server.js`: refatorado para `createVybeApp({ basePath })` e
  `normalizeBasePath()`. Com `VYBE_BASE_PATH` vazio (padrão), o comportamento é
  idêntico ao 1.3.0 (VYBE na raiz). Com `VYBE_BASE_PATH=/vybe`, o VYBE responde
  somente em `/vybe/*` e a raiz do host devolve 404 — isolamento por caminho.
- `server/src/mount.js`: `mountVybe(parentApp, '/vybe')` para montar o VYBE
  dentro de um app Express existente, **somente se o proprietário autorizar**
  a alteração no host. O VYBE continua com banco, variáveis `VYBE_*`,
  autenticação e rotas próprios.
- Versão atualizada para **1.3.1** em `package.json`, `server/package.json`,
  `web/package.json` e no `/api/health`.
- Nenhuma funcionalidade existente foi removida ou recriada: painel admin de
  APK, logo, autenticação, feed, chat, grupos, eventos, pagamentos e
  isolamento teen/adult permanecem iguais.

## 4. Testes executados
- `cd server && npm test` → **31/31 passando**.
- Servidor sem `VYBE_BASE_PATH`: `GET /api/health` → 200
  `{"ok":true,"service":"vybe","version":"1.3.1","basePath":"/"}`.
- Servidor com `VYBE_BASE_PATH=/vybe`: `GET /vybe/api/health` → 200
  `{"ok":true,"service":"vybe","version":"1.3.1","basePath":"/vybe"}`;
  `GET /api/health` na raiz → 404.
- Não foi feito deploy: não há app/slot disponível e não foi autorizada
  alteração no MovieFlix. **O VYBE não está online.**

## 5. Efeitos colaterais na conta Velixir
- Foi criado um projeto vazio `vybe` (id `7ba1877c-01a7-4a94-af4f-202794817a7b`)
  durante a investigação; nenhum app foi criado nele.
- Foi registrada uma tentativa de fork do MovieFlix (somente código), com
  status `Failed`; nenhum app foi criado e o MovieFlix não foi alterado.

## 6. Decisão necessária do proprietário
- **Opção A (recomendada):** adicionar um cartão na Velixir (a mensagem do
  teste gratuito informa 10 apps e €14,99 de crédito no primeiro mês) e criar
  um app `vybe` separado, com volume persistente para `VYBE_DB_PATH` e
  `VYBE_APK_DIR`, e as variáveis `VYBE_*` próprias.
- **Opção B:** autorizar explicitamente uma alteração no servidor do MovieFlix
  para montar o VYBE em `/vybe` via `mountVybe(app, '/vybe')` — não
  recomendado, pois mistura o deploy dos dois projetos.
- **Opção C:** hospedar o VYBE em outro provedor Node 20+ com volume
  persistente.

## 7. Pendências manuais
- Escolher uma das opções acima e configurar `VYBE_JWT_SECRET`,
  `VYBE_DB_PATH`, `VYBE_APK_DIR`, `VYBE_ADMIN_BOOTSTRAP_TOKEN`,
  `VYBE_MP_ACCESS_TOKEN`, `VYBE_MP_WEBHOOK_SECRET`.
- Após o deploy, validar `GET /api/health`, login, painel admin e download do
  APK no endereço real.
- O APK 1.3.0 continua disponível na Release `v1.3.0-build5`; não foi gerado
  APK novo nesta versão (sem Android SDK neste ambiente).
