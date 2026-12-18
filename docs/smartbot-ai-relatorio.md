# Smart Bot AI Instagram — relatório de construção

## 1. Auditoria inicial

- Repositório `kevinveiga12/Movieflix`, branch `main`, commit base `c863ae1`.
- Projeto antigo: `socialbot-pro/android` (package `run.velixir.socialbotpro`,
  3.1.2/18), ~11 mil linhas Kotlin/Compose, com AccessibilityService restrito
  ao Instagram, lógica pura testável em JVM (`LocalLogic.kt`,
  `AutomationEngine.kt`, `V3Models.kt`, `InstagramUrlPolicy.kt`), Room,
  WorkManager, OAuth Meta e backend Express.
- Não existia nenhum projeto "Smart Bot AI". O trabalho foi criar um projeto
  novo em `smartbot-ai/` com identidade, package, arquitetura e telas próprias,
  reaproveitando apenas a base técnica (padrão de AccessibilityService,
  detecção de tela por textos visíveis, guarda de frequência, planejador puro
  testável em JVM, configuração Gradle/assinatura e pipeline de build).

## 2. O que foi construído

### Identidade
- Nome: **Smart Bot AI Instagram**
- Package/applicationId: `run.velixir.smartbotai` (novo, independente do antigo)
- Versão 1.0.0 / versionCode 1
- Ícone novo (olho/visão ciano-roxo), tema escuro `#070A12` com acentos ciano
  `#22D3EE`, roxo `#8B5CF6` e rosa `#F472B6`.

### Smart Vision Engine (`engine/SmartVision.kt`, `service/SmartVisionService.kt`)
- `ScreenDetector`: classifica a tela (login, início, pesquisa, perfil,
  conversa, publicação, reels, seguidores, atividade, explorar, compositor…)
  a partir dos textos visíveis, com prioridade para login/desafio.
- `ElementFinder`: localiza elemento clicável/editável por rótulo, ignorando
  desabilitados.
- `Planner`: máquina de estados por tipo de tarefa (11 tipos) que decide a
  próxima etapa permitida; nunca clica às cegas — tela desconhecida → abre o
  app; tela inesperada → volta; login → falha; tentativas > 12 → falha.
- `Guard`: intervalo mínimo (8s), teto por hora (20) e por dia (60).
- `Recovery`: classifica bloqueios (login, desafio/CAPTCHA, sem conexão,
  rate limit, app ausente, acessibilidade desligada, elemento ausente) e decide
  esperar/voltar/parar/pedir usuário. Nunca contorna limites.
- `SmartVisionService`: AccessibilityService restrito a
  `com.instagram.android`, lê apenas textos/elementos visíveis, executa
  clique, preenchimento e voltar. Não lê senha, cookies ou sessão.

### Execução (`engine/ExecutionEngine.kt`, `service/ExecutionService.kt`)
- Iniciar / pausar / continuar / parar com segurança.
- Verifica a tela antes de cada ação, registra tentativas, aplica recuperação
  limitada, grava histórico por execução.
- Serviço em primeiro plano com notificação persistente.

### Smart Reply AI (`engine/SmartReply.kt`)
- Classificação local de intenção (saudação, preço, download, funcionalidades,
  suporte, reclamação, interesse, outro).
- Base de conhecimento editável (nome do app, funcionalidades, link da bio,
  link de download, instruções, FAQ).
- Reclamação/incerteza → recomenda atendimento humano.
- Sugestão de hashtags.

### Interface (`ui/AppRoot.kt`) — 10 seções
Dashboard, Smart Vision, Tarefas, Mensagens, Smart Reply, Marketing,
Conteúdo, Contatos, Histórico, Configurações. Tema escuro, cards, progresso,
painel de execução com Pausar/Continuar/Parar.

### Persistência (`data/Store.kt`)
SharedPreferences/JSON local: tarefas, histórico (300), base de conhecimento,
modelos de mensagem, rascunhos de conteúdo. Nada sai do aparelho.

## 3. Testes executados

- `bash scripts/test-smartbot-ai.sh` — **48 verificações JVM, 0 falhas**
  (VisionText, ScreenDetector, ElementFinder, Planner, Guard, Recovery,
  SmartReply). Um bug real foi encontrado e corrigido: "Reels" era classificado
  como Pesquisa porque o detector testava SEARCH antes de REELS.
- `npx tsc --noEmit` — limpo.
- `npm run build` — concluído.
- Build Android no GitHub Actions (`Build Smart Bot AI Instagram`):
  - 1ª execução falhou em `compileReleaseKotlin` por falta de
    `@OptIn(ExperimentalMaterial3Api::class)` no `TasksScreen` — corrigido.
  - 2ª execução **success**; APK publicado em `storage/apps/smartbot-ai.apk`
    (2,0 MB, version 1.0.0, versionCode 1, SHA-256
    `b02e64b15439a7b73f13ed7d46a5afe964e28793fd18669ce237dcec79eaa4c7`).
- **Não testado em aparelho Android real** (sem dispositivo/emulador neste
  ambiente). O comportamento do AccessibilityService contra a interface real do
  Instagram não foi validado em dispositivo.

## 4. Distribuição no MovieFlix

- `server/routes/apps.js`: rotas `GET /api/admin/apps/smartbot-ai` e
  `GET /api/admin/apps/smartbot-ai/download`, ambas com `requireAdmin`.
- `src/pages/AdminPage.tsx`: card "🧠 Smart Bot AI Instagram" na aba Aplicativos,
  com versão, tamanho e botão de download.
- Workflow `.github/workflows/build-smartbot-ai.yml` publica o APK e o
  manifesto de versão/histórico.
- Nenhuma outra parte do MovieFlix foi alterada.

## 5. Commits

- `aa34bc0` — feat(smartbot-ai): novo app + distribuição no painel
- `178e0d5` — fix(smartbot-ai): opt-in ExperimentalMaterial3Api
- `dc476c3` — chore(apk): publica o Smart Bot AI Instagram (gerado pelo CI)

## 6. Limitações

- Automação via acessibilidade depende da interface do Instagram e pode
  quebrar quando o app muda; o motor falha com segurança nesse caso.
- Execução exige o Instagram visível; Android pode suspender o serviço em
  segundo plano.
- Publicação de Reels é assistida (rascunho + fluxo oficial), não automatizada.
- Sem API da Meta; sem contorno de limites, CAPTCHA ou bloqueios.

## 7. Estado do deploy (verificado ao final da execução)

- Push na `main` confirmado: `aa34bc0`, `178e0d5`, `dc476c3`, `0fce8ac`.
- Workflow `Build Smart Bot AI Instagram` no commit `178e0d5`: **success**.
  APK publicado em `storage/apps/smartbot-ai.apk` (2.063.189 bytes, SHA-256
  `b02e64b15439a7b73f13ed7d46a5afe964e28793fd18669ce237dcec79eaa4c7`).
- Deploy da Velixir para `0fce8ac`: status `velixir/movieflix` ainda
  **pending / Building** (release `bd9567b8-61b4-480f-8998-1e9a6e21cfaa`) ao
  final desta execução. Produção ainda serve o bundle anterior
  (`AdminPage-CdDV3sxZ.js`, sem o card do Smart Bot AI) e
  `/api/admin/apps/smartbot-ai` ainda não existe em produção (401 é o
  middleware de auth, que responde antes do roteamento).
- Assim que o deploy concluir, o card aparece na aba Aplicativos do painel e o
  download passa a funcionar.
