# VYBE 1.1.0 — Relatório de evolução do backend

## O que foi corrigido / implementado
- **Stories (24h)** com tabelas `stories` e `story_views`, separadas por ambiente; expiram automaticamente; visualização registrada.
- **Premium / assinaturas**: `GET /api/plans`, `POST /api/subscriptions`, `GET /api/subscriptions`. Teen bloqueado (403). Sem `PAYMENT_PROVIDER_KEY`, retorna 503 e **não simula pagamento**.
- **LGPD**: `GET /api/privacy/export` (exportação completa dos dados do usuário) e `DELETE /api/me` (exclusão com confirmação de senha).
- **Hardening**: cabeçalhos de segurança (nosniff, X-Frame-Options, Referrer-Policy, Permissions-Policy), `x-powered-by` desativado, rate limit em rotas sensíveis de autenticação.
- **Frontend**: seção de Stories no Feed, cartão de Plano e cartão de Privacidade (exportar/excluir) no Perfil.
- **Docs**: `docs/DEPLOY.md` com variáveis e passos de deploy.

## Reaproveitamento técnico do MovieFlix
Somente padrões de infraestrutura (health check, cabeçalhos de segurança, rate limit, organização de rotas e documentação de deploy). Nenhum arquivo, tabela, variável ou código do MovieFlix foi copiado ou alterado.

## Independência
- Frontend VYBE próprio (React + Vite), sem componentes do MovieFlix.
- Banco SQLite próprio (`VYBE_DB_PATH`), schema e migrações próprios.
- Variáveis de ambiente próprias; nenhuma compartilhada com o MovieFlix.
- Repositório próprio: https://github.com/kevinveiga12/VYBE

## Testes
- Backend: **18/18 passando** (15 anteriores + 3 novos: stories, premium, LGPD).
- Build web: OK (Vite).
- CI GitHub Actions "VYBE Tests": **success**.

## Pendências
- Deploy do backend em HTTPS (domínio próprio, ex.: `vybe.velixir.run`).
- Variáveis: `VYBE_JWT_SECRET`, `VYBE_ADMIN_BOOTSTRAP_TOKEN`, `VYBE_DB_PATH`, `GOOGLE_CLIENT_ID`, `SMS_PROVIDER_URL`, `PAYMENT_PROVIDER_KEY`.
- APK: sem alterações Android nesta rodada — mantém 1.0.0 / versionCode 1.
