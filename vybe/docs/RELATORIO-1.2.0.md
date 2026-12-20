# VYBE 1.2.0 — Relatório de entrega

## Resumo
Pagamentos Pix reais (Mercado Pago) com ativação idempotente de Premium, tabelas próprias
no banco do VYBE, checkout no frontend e APK 1.2.0 (versionCode 2).

## Reaproveitado do MovieFlix (somente padrões de backend, sem copiar arquivos)
- Cliente REST do Mercado Pago (Pix, idempotência, validação de assinatura HMAC do webhook).
- Regra "a fonte da verdade é GET /v1/payments/{id}", nunca o corpo do webhook.
- Ativação idempotente por `applied_at`, validação de valor/moeda/external_reference.
- Renovação somando dias ao fim vigente; reconciliação de pendentes.

## Isolamento
- Credenciais próprias: `VYBE_MP_ACCESS_TOKEN`, `VYBE_MP_WEBHOOK_SECRET` (nunca as do MovieFlix).
- Tabela `payments` própria no SQLite do VYBE; nenhuma tabela/arquivo do MovieFlix tocado.
- Nenhum commit no repositório MovieFlix.

## Endpoints novos
- `POST /api/payments/pix` — gera cobrança Pix (plano premium, período 1m/3m/12m).
- `GET /api/payments/:id` — consulta e reconcilia o pagamento do usuário.
- `GET /api/payments` — histórico.
- `POST /api/webhook/mercadopago` — webhook público (HMAC + consulta oficial).
- `GET /api/plans` — planos com preços por período.

## Preços
Premium: R$ 29,90/mês · 3 meses R$ 71,76 (20% off) · 1 ano R$ 179,40 (50% off).

## Testes
- `npm test` no server: 26/26 passando (18 anteriores + 8 de pagamentos com mock local da API MP).
- Build web: OK.

## Pendências
- Definir `VYBE_MP_ACCESS_TOKEN` e `VYBE_MP_WEBHOOK_SECRET` no Velixir (credenciais próprias do VYBE).
- Cadastrar a URL do webhook no painel do Mercado Pago: `https://vybe.velixir.run/api/webhook/mercadopago`.
- Deploy do backend no Velixir (o domínio ainda não serve o app).
