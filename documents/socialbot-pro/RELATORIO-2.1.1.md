# Social Bot PRO 2.1.1 — causa raiz e correção

**Data:** 2026-12-17
**Versão:** 2.1.1 (versionCode 12)
**Base:** `a315106` (2.1.0, versionCode 11)

## 1. Causa raiz

O app **fechava ao abrir** depois de atualizar de uma versão 1.x para a 2.1.

O banco Room (`socialbot.db`) evoluiu assim:

| Versão do app | Versão do banco | Migração |
|---|---|---|
| 1.0.0 | 1 | `fallbackToDestructiveMigration()` |
| 1.1.0 | 2 | `fallbackToDestructiveMigration()` |
| 1.3.0 | 3 | `fallbackToDestructiveMigration()` |
| 2.0.0 | 4 | `addMigrations(MIGRATION_3_4)` — **sem fallback** |
| 2.1.0 | 6 | `addMigrations(3→4, 4→5, 5→6)` — **sem fallback** |

Quem tinha o banco na versão 1 ou 2 e instalou a 2.1 não tinha **nenhum caminho de
migração** até a 6. O Room lança `IllegalStateException: A migration from 1 to 6 was
required but not found` dentro de `AppDatabase.get()`, que é chamado no construtor do
`AppViewModel` (`private val db = AppDatabase.get(app)`). Resultado: crash imediato na
abertura — "absolutamente nenhuma funcionalidade funciona".

O emulador do CI não pegou porque instala em aparelho limpo (banco novo, sem migração).

## 2. Correção

`data/AppDatabase.kt`:

- **`MIGRATION_1_2`** — cria as tabelas remotas (`ig_account`, `ig_posts`,
  `remote_automations`, `remote_queues`, `remote_schedules`, `remote_history`).
- **`MIGRATION_2_3`** — cria `local_tasks` e `local_action_log`.
- `addMigrations(1→2, 2→3, 3→4, 4→5, 5→6)`.

Nenhum dado do usuário é apagado: as tabelas antigas permanecem e as novas são criadas
com `CREATE TABLE IF NOT EXISTS`.

## 3. Diagnóstico acessível

- `LocalBridge` agora registra **contagem de eventos**, **horário do último evento** e
  **último erro** (ex.: `rootInActiveWindow` nulo).
- Tela **Configurações → Diagnóstico** mostra: serviço declarado no manifesto, serviço
  ativado nas configurações, instância conectada, eventos recebidos, último evento, tela
  detectada, perfil capturado, último erro.
- Botão **"Compartilhar diagnóstico"** gera um texto com versão, Android, fabricante,
  modelo e todos os estados acima — para o usuário enviar os registros do Samsung.

## 4. Arquivos alterados

- `socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/data/AppDatabase.kt`
- `socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/local/LocalInstagramService.kt`
- `socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/AppViewModel.kt`
- `socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/ui/ProScreens.kt`
- `socialbot-pro/android/app/build.gradle.kts` (2.1.1 / 12)

## 5. Limitações

- **Não testado em Samsung físico com Android 16.** A correção da migração é verificável
  por código e pelo build; a reprodução do crash em aparelho real não foi observada.
- O roteiro de 12 etapas está em `ROTEIRO-TESTE-2.1.1.md`; as etapas que dependem do
  aparelho ficam **PENDENTE — requer Samsung físico**.
