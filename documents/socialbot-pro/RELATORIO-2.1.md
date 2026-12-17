# MovieFlix Social Bot PRO 2.1 — Relatório de implementação

Data: 2026-12-17
Branch: `main`
Commits: `fe3a48e` (implementação), `36fb3a7` (correção do teste JVM), `30c2bdd` (publicação do APK pelo workflow)

## 1. O que foi implementado

### Motor de automações (`local/AutomationEngine.kt`, `local/AutomationRunner.kt`, `local/AutomationEntities.kt`)
- **Estados reais**: `PARADA`, `EXECUTANDO`, `PAUSADA`, `ERRO`, `CONCLUIDA`, persistidos no Room (tabela `automation_configs`).
- **Fila persistida** (`automation_items`): cada item tem posição, alvo, conteúdo, mensagem, status, resultado, erro, tentativas, início e fim.
- **Configuração própria por automação**: tipo (Interações, Mensagens, Seguidores, Perfil, Publicações), ordem (lista/aleatória), máximo de itens, intervalo, limites por hora/dia, parar ao primeiro erro, mensagem padrão.
- **Monitoramento contínuo** (`ScreenMonitor`): classifica a tela atual, detecta login, desafio de segurança/CAPTCHA, sem conexão, carregamento demorado e tela inesperada antes de agir.
- **Recuperação limitada** (`RecoveryPolicy`): no máximo 2 tentativas por item; bloqueios não recuperáveis (login, desafio de segurança) pausam a automação e informam o usuário; nunca contorna verificações.
- **Verificação de resultado** (`ActionVerifier`): uma ação só é marcada como SUCESSO quando os textos da tela confirmam (ex.: "Seguindo" após Seguir, "Enviado" após Enviar).
- **Controles**: INICIAR, PAUSAR (preserva a posição e o estado), RETOMAR, PARAR (encerra, salva histórico e libera a fila).
- **Limites de frequência** aplicados via `LocalGuard` sobre o histórico real de sucessos.
- **Eventos** (`automation_events`): data/hora, automação, ação, resultado, motivo, duração, tentativas de recuperação.

### Perfil e seguidores
- Tela **Meu Instagram**: foto (ícone), nome, @usuário, biografia, publicações, seguidores, seguindo, situação real da conexão, listas capturadas, publicações disponíveis.
- Captura de bio adicionada ao `ProfileParser` (migração Room 5→6).
- Central de seguidores já existente (comparação de capturas, não seguem de volta, novos, deixaram de seguir, exportação) preservada.

### Interface
- Menu principal reorganizado: barra inferior com Início, Meu Instagram, Seguidores, Mensagens e Mais; em "Mais": Publicações, Interações, Minhas Automações, Histórico, Relatórios, Configurações, Instagram Local, Agendamentos, Fila de publicação.
- **Minhas Automações**: cartão por automação com nome, tipo, status, barra de progresso, alvo atual, próxima etapa, concluídas, falhas, botões grandes INICIAR / PAUSAR-RETOMAR / PARAR, duplicar, reenfileirar falhas, excluir, editar fila e importar contatos.
- **Histórico**: eventos, ações locais e tarefas.
- **Relatórios**: diário (24h) e semanal (7 dias), por automação, por ação, erros, duração, recuperações, exportação/compartilhamento em texto.
- **Início**: cartão com perfil real e estado do motor.

### Versão
- `versionName` 2.1.0, `versionCode` 11. Chave de assinatura original preservada (workflow usa o mesmo keystore).

## 2. O que foi corrigido
- Removida duplicação de `ReportCalculator` (conflito de compilação detectado no primeiro build).
- Testes JVM atualizados (116 verificações, 0 falhas).

## 3. Como funciona o motor
1. `start()` valida Instagram instalado, acessibilidade ativa e conexão.
2. Ordena a fila conforme o modo escolhido.
3. Para cada item: verifica limite de frequência → abre o Instagram → aguarda → lê textos visíveis → detecta bloqueios → confirma a tela → executa o próximo passo do `LocalPlanner` → verifica o resultado na tela → grava evento.
4. Em bloqueio recuperável: volta/reabre e tenta de novo (máx. 2). Em bloqueio não recuperável: pausa e informa.
5. Pausa: aguarda em loop sem consumir o item. Parar: cancela a coroutine, grava evento e limpa o estado.

## 4. Ações que realmente executam (com acessibilidade ativa e Instagram aberto)
Seguir, deixar de seguir, curtir publicação/story, comentar, enviar mensagem, abrir seguidores/seguindo/atividade/notificações/explorar/reels/pesquisa/perfil, capturar perfil e listas.

## 5. Dependem de permissões
- Serviço de acessibilidade ativado manualmente pelo usuário.
- Instagram instalado e logado manualmente.
- Ações de interface só ocorrem com o Instagram aberto na tela (limitação do Android).
- Publicação e mensagens via API oficial dependem de OAuth Meta configurado no servidor.

## 6. Limitações que permanecem
- Não há execução visual com o Instagram fechado.
- Não contorna CAPTCHA, desafios de segurança ou bloqueios.
- Dados não visíveis na tela aparecem como "—".
- Publicação só é marcada como concluída quando a API oficial confirma.

## 7. Testes
- Testes JVM da lógica pura: **116 verificações, 0 falhas** (executados no workflow e localmente).
- Build APK Release: **sucesso** (workflow `Build Social Bot PRO`, run 50126054608).
- Smoke test em emulador Android 14 (instalar e abrir): **sucesso**.
- **Teste em aparelho Samsung físico: NÃO realizado** (não há aparelho disponível neste ambiente).

## 8. Publicação
- APK publicado em `storage/apps/socialbot-pro.apk` (commit `30c2bdd`).
- Manifesto `storage/apps/socialbot-pro-version.json`: versão 2.1.0, versionCode 11.
- Tamanho: 4.601.707 bytes (4,4 MB).
- SHA-256: `6288605e9ab56ef5d463a6106d405510577169ac146b3ba9cfdc71922ae3a169`.
- Download (admin autenticado): `https://movieflix.velixir.run/api/admin/apps/socialbot/download`.
- Site de produção respondeu 200 e reiniciou às 18:32 UTC, após a publicação do APK.
