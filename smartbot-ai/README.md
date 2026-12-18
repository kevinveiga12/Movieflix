# Smart Bot AI Instagram

Aplicativo Android independente (package `run.velixir.smartbotai`) — agente de
automação visual que observa a interface do Instagram oficial via
AccessibilityService, interpreta a tela com o **Smart Vision Engine** e executa
tarefas autorizadas pelo usuário, confirmando cada etapa antes de prosseguir.

## Arquitetura

- `engine/SmartVision.kt` — lógica pura (Kotlin, testável em JVM): detecção de
  tela, localização de elementos, planejador de etapas, guarda de frequência,
  classificação de bloqueios e recuperação limitada.
- `engine/SmartReply.kt` — Smart Reply AI local: classificação de intenção,
  base de conhecimento editável, sugestão de respostas e hashtags.
- `engine/ExecutionEngine.kt` — executor: máquina de estados com
  iniciar/pausar/continuar/parar, verificação de resultado e histórico.
- `service/SmartVisionService.kt` — AccessibilityService restrito ao pacote
  `com.instagram.android`; lê apenas textos/elementos visíveis.
- `service/ExecutionService.kt` — serviço em primeiro plano com notificação.
- `data/Store.kt` — persistência local (SharedPreferences/JSON): tarefas,
  histórico, base de conhecimento, modelos e rascunhos.
- `ui/AppRoot.kt` — interface Compose com 10 seções: Dashboard, Smart Vision,
  Tarefas, Mensagens, Smart Reply, Marketing, Conteúdo, Contatos, Histórico,
  Configurações.

## Limites conhecidos

- O app não usa a API da Meta; opera a interface do Instagram com
  acessibilidade, respeitando limites de frequência (8s entre ações, 20/hora,
  60/dia por padrão) e nunca contorna bloqueios, CAPTCHA ou limites.
- A execução exige o Instagram aberto na tela; em segundo plano o Android pode
  suspender o serviço de acessibilidade.
- Publicação de Reels é assistida (rascunho + abertura do fluxo oficial), não
  automatizada.

## Testes

```bash
bash scripts/test-smartbot-ai.sh   # 48 verificações JVM da lógica pura
```

## Build

Workflow `.github/workflows/build-smartbot-ai.yml` gera o APK de release e o
publica em `storage/apps/smartbot-ai.apk`, entregue pelo painel administrativo
do MovieFlix em `/api/admin/apps/smartbot-ai/download` (somente admin).
