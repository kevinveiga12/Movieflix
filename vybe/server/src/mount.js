/**
 * Monta o VYBE dentro de um app Express já existente, em um subcaminho isolado.
 *
 * Uso (em um host compartilhado, ex.: o servidor do MovieFlix — SOMENTE com
 * autorização explícita do proprietário):
 *
 *   import { mountVybe } from './vybe/server/src/mount.js';
 *   mountVybe(app, '/vybe');
 *
 * O VYBE mantém banco, variáveis VYBE_*, autenticação e rotas próprios.
 * Nenhuma rota, tabela ou variável do host é lida ou alterada.
 */
import { createVybeApp, normalizeBasePath } from './server.js';

export function mountVybe(parentApp, basePath = '/vybe') {
  const base = normalizeBasePath(basePath);
  if (!base) throw new Error('mountVybe exige um subcaminho (ex.: /vybe)');
  parentApp.use(base, createVybeApp({ basePath: '' }));
  return base;
}
