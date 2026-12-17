# Social Bot PRO 2.0 — Relatório de entrega

## Versão
- Versão: **2.0.0** · versionCode **10** · package `run.velixir.socialbotpro`
- APK: `storage/apps/socialbot-pro.apk` (4.487.019 bytes)
- SHA-256: `dd7e5347b5b30e48ed5cbf75760d8134d2bcf7ba2aa4f5d86bfb38f071d658ed`
- Assinatura: mesma chave de release do projeto (`movieflix-release.keystore`), preservada pelo workflow.
- Download: rota autenticada `/api/admin/apps/socialbot/download` (401 sem sessão).

## Commits
- `b72be36` — feat(socialbot): Social Bot PRO 2.0
- `162d835` — chore(apk): publica o Social Bot PRO 2.0 (workflow Build Social Bot PRO, run 50119731186, success)

## O que foi implementado
1. **Navegação 2.0**: Início · Seguidores · Mensagens · Interações · Mais (Instagram Local, Automações, Fila de publicação, Agendamentos, Histórico, Relatórios, Configurações).
2. **Perfil local**: `ProfileParser` lê os textos visíveis da tela do Instagram (usuário, nome, seguidores, seguindo, posts) e grava em `local_profile`; botão ATUALIZAR PERFIL. Nada é inventado — campo ausente fica vazio.
3. **Seguidores**: importação TXT/CSV/JSON (já existente) + captura de listas visíveis de seguidores/seguindo em snapshots (`local_follower_snapshots`), comparação com a captura anterior (novos, deixaram de seguir, não seguem de volta, mútuos), busca, filtros e categorias.
4. **Mensagens**: modelos com variáveis `{nome}`, `{usuario}`, `{@usuario}` (`MessageTemplateRenderer`), preparação de mensagem individual que cria tarefa local com confirmação, histórico em `local_message_log`.
5. **Interações**: atalhos para curtir publicação/story, comentar, abrir seguidores/seguindo/atividade/notificações/explorar/reels — executados na interface do Instagram com limites e registro real.
6. **Automações**: fila local com iniciar/pausar/retomar/encerrar, confirmação por tarefa, cancelar, excluir, histórico de passos e de ações.
7. **Relatórios**: estatísticas reais (24h / 7 dias), taxa de sucesso, por tipo de ação, gráfico de barras dos últimos 7 dias e exportação por compartilhamento do Android.
8. **Configurações**: notificações, presets de limites (conservador/padrão/relaxado), diagnóstico (Instagram instalado, acessibilidade, serviço, perfil), atalhos para configurações do app e acessibilidade, desconectar modo local sem apagar dados.
9. **Novas tarefas locais**: OPEN_FOLLOWERS, OPEN_FOLLOWING, OPEN_ACTIVITY, OPEN_NOTIFICATIONS, OPEN_EXPLORE, OPEN_REELS, OPEN_SEARCH, com detecção das telas correspondentes.
10. **Banco**: Room v4 com migração explícita 3→4 (sem fallback destrutivo).

## Testes
- JVM (kotlinc): `scripts/test-socialbot-local.sh` — **76 verificações, 0 falhas**.
- CI GitHub Actions run 50119731186: testes JVM OK, Build APK OK, smoke test em emulador (instalar e abrir) OK, publicação do APK OK.
- Produção: `/api/health` 200; download sem sessão 401.

## Limitações reais
- Ativação do serviço de acessibilidade e interação com as telas do Instagram **não foram testadas em Samsung físico** — dependem do aparelho.
- A captura de perfil/listas depende dos textos visíveis na tela; se o Instagram mudar os rótulos, a captura pode retornar vazio (o app informa, não inventa).
- Ações de seguir/curtir/comentar são executadas na interface do Instagram (não há API oficial para isso) e exigem o Instagram aberto e o serviço ativo.
- O backend Meta/OAuth permanece no servidor, mas não é usado pela interface do app.
