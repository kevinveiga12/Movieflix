# Social Bot PRO 1.3.0 — Modo INSTAGRAM LOCAL

Data: 2026-12-17 · Branch: `main` · Produção: https://movieflix.velixir.run
Commit da implementação: `badd035` · Commit do APK: `5833b08`

## 1. O que foi entregue

Novo modo de conexão **INSTAGRAM LOCAL**, adicional ao OAuth existente (que
continua intacto). Usa o Instagram já conectado no aplicativo oficial instalado
no mesmo Android, sem Meta Developers, Facebook Login ou API da Meta.

| Requisito | Situação | Onde |
| --- | --- | --- |
| 1. Detectar o app oficial do Instagram | IMPLEMENTADO | `LocalBridge.isInstagramInstalled` + `<queries>` no manifesto |
| 2. Abrir o Instagram pelo mecanismo oficial | IMPLEMENTADO | `LocalBridge.openInstagram` (`getLaunchIntentForPackage`) |
| 3. AccessibilityService próprio, ativação voluntária | IMPLEMENTADO | `local/LocalInstagramService.kt` + `res/xml/accessibility_service_config.xml` |
| 4. Interagir só com elementos visíveis/acessíveis | IMPLEMENTADO | `LocalBridge.findClickable/findEditable/collectTexts` |
| 5. Nunca pedir/capturar/armazenar senha | GARANTIDO POR DESENHO | nenhum campo de senha; nenhuma chamada ao Instagram |
| 6. Nunca extrair cookies/tokens/sessão interna | GARANTIDO POR DESENHO | só árvore de acessibilidade; sem root, sem arquivos do Instagram |
| 7. Painel de tarefas | IMPLEMENTADO | `ui/LocalInstagramScreen.kt` (aba Mais → Instagram Local) |
| 8. Acompanhamento visual | IMPLEMENTADO | tela reconhecida + log de passos em tempo real |
| 9. Confirmação para ações relevantes | IMPLEMENTADO | status `AGUARDANDO_CONFIRMACAO` → botão CONFIRMAR |
| 10. Limites de frequência, pausas, interrupção imediata | IMPLEMENTADO | `LocalGuard` (intervalo, teto/hora, teto/dia) + `LocalRunner.stop` |
| 11. Sem spam / sem contornar limites | GARANTIDO POR DESENHO | uma tarefa por vez, limites conservadores, sem disparo em massa |
| 12. Histórico de ações e resultados | IMPLEMENTADO | tabela Room `local_action_log` |
| 13. Tratar erros, mudança de tela, elemento ausente | IMPLEMENTADO | `LocalPlanner` + timeout de passos + mensagens de falha |
| 14. Não prometer segundo plano | CUMPRIDO | aviso explícito na tela e no README |

## 2. Preservação

- OAuth existente (`/api/instagram/*`, `MainActivity.handleOAuthIntent`,
  `SocialBotApi`) **não foi alterado**.
- Tokens e credenciais existentes **não foram apagados**.
- Variáveis do Velixir **não foram alteradas**.
- Site principal, MovieFlix TV, app mobile principal e pagamentos **não foram
  modificados**.
- Login próprio do Social Bot **mantido**.
- Instagram Local é um **modo adicional** (nova aba), não substitui nada.

## 3. O que foi efetivamente verificado

| Verificação | Resultado | Evidência |
| --- | --- | --- |
| Testes JVM da lógica pura (27 verificações) | **PASSOU** | run 50094079361, step 6: `27 verificações, 0 falha(s)` |
| Compilação do APK release (R8) | **PASSOU** | step 8 `Build APK` success |
| APK publicado no repositório | **PASSOU** | `storage/apps/socialbot-pro.apk`, 4.3 MB |
| Versão no manifesto | **1.3.0 / versionCode 6** | `socialbot-pro-version.json` |
| SHA-256 do APK | `9232e8f7666210c6650e77c781c5ca3497ab2857d1bc3579ac104a9452bb471f` | `sha256sum` |
| Assinatura | **v2 válida**, certificado `CN=MovieFlix` | `apksigner verify` |
| Instalação em emulador (API 34) | **PASSOU** | `adb install` → `Success` |
| Serviço de acessibilidade declarado no pacote | **PASSOU** | `dumpsys package`: `.local.LocalInstagramService` com `BIND_ACCESSIBILITY_SERVICE` |
| App abre e permanece vivo | **PASSOU** | `pidof` → `SOCIALBOT VIVO` |
| Crash log | **vazio** | `adb logcat -d -b crash` sem entradas |

## 4. O que NÃO foi testado (pendente)

- **Teste em aparelho real com o Instagram instalado e logado:** não foi
  possível neste ambiente (não há aparelho físico nem conta do Instagram).
  Portanto **não** se declara a integração como funcional em produção.
- **Fluxo real de toques no Instagram:** a detecção de tela e o planejador foram
  testados em JVM; a execução contra a UI real do Instagram depende do teste em
  aparelho.
- **Ativação do serviço de acessibilidade pelo usuário:** o serviço está
  declarado e instalado; a ativação é manual em Configurações → Acessibilidade.
- **Publicação em produção:** o APK está no repositório (`storage/apps/`); a
  rota de download é autenticada (`/api/admin/apps/socialbot/download`) e a
  produção responde 200 em `/api/health`. A entrega do APK pela rota depende do
  deploy do commit no Velixir (não executado neste run).

## 5. Como usar

1. Instale o APK 1.3.0 no Android com o Instagram oficial instalado e logado.
2. Abra o Social Bot PRO → aba **Mais** → **Instagram Local**.
3. Toque em **ATIVAR ACESSIBILIDADE** e ative o serviço nas configurações do
   Android (ação voluntária).
4. Crie uma tarefa (abrir início, abrir perfil, abrir conversa, enviar
   mensagem), toque em **INICIAR** e confirme a tarefa.
5. Mantenha o Instagram aberto na tela — o Android não permite agir em segundo
   plano.

## 6. Limitações conhecidas

- O Android **não permite** que um `AccessibilityService` aja com o app em
  segundo plano; a execução só ocorre com o Instagram aberto na tela.
- A interface do Instagram muda com frequência; os seletores por texto podem
  precisar de ajuste após atualizações do Instagram.
- Limites padrão: intervalo mínimo de 8 s, 20 ações/hora, 60 ações/dia.
