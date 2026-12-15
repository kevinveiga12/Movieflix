# MovieFlix Social Bot PRO — Android

Aplicativo Android (Kotlin + Jetpack Compose) para administrar contatos, mensagens,
automações permitidas e divulgação do MovieFlix pelo Instagram.

- **Pacote:** `run.velixir.socialbotpro`
- **Versão:** 1.0.0 (versionCode 1)
- **Android:** 10+ (minSdk 29, targetSdk 35)
- **APK:** `storage/apps/socialbot-pro.apk` (privado, só administrador)
- **Download:** `GET /api/admin/apps/socialbot/download` (Bearer de admin)
- **Metadados:** `GET /api/admin/apps/socialbot`

## 1. Login próprio (usuário + senha)

O app entra com usuário e senha próprios, validados no backend do MovieFlix
(`POST /api/socialbot/login`). Não exige OAuth, Google nem Instagram para abrir
o dashboard. A senha nunca é gravada no aparelho; o token de sessão fica em
`EncryptedSharedPreferences` (Android Keystore).

### Provisionar a conta administrativa

Não existe senha padrão no código. Gere o hash e defina as variáveis no servidor:

```bash
node scripts/socialbot-hash.mjs "sua-senha-forte"
# → scrypt$16384$8$1$<salt>$<hash>
```

Variáveis de ambiente (produção):

| Variável | Descrição |
| --- | --- |
| `SOCIALBOT_ADMIN_USER` | Usuário inicial (ex.: `admin`) |
| `SOCIALBOT_ADMIN_PASSWORD_HASH` | Saída do script acima |

Sem essas variáveis, `POST /api/socialbot/login` responde **503** com a instrução.
A conta é criada no primeiro login e não é sobrescrita em restarts.

### Rotas

| Método | Rota | Acesso |
| --- | --- | --- |
| POST | `/api/socialbot/login` | público (rate limit 20/15min) |
| GET | `/api/socialbot/me` | Bearer do Social Bot |
| POST | `/api/socialbot/logout` | Bearer do Social Bot |
| GET | `/api/admin/socialbot/users` | admin MovieFlix |
| POST | `/api/admin/socialbot/reset-password` | admin MovieFlix |

Armazenamento: `server/data/socialbot.json` (ou `MOVIEFLIX_DATA_DIR`). Senhas em
scrypt com salt; sessões guardadas só como SHA-256 do token, validade 30 dias.

## 2. Telas

Login · Dashboard · Contas · Seguidores · Mensagens · Automações · Agendamentos ·
Histórico · Notificações · Configurações.

- **Dashboard:** contadores reais do Room (seguidores, automações ativas, tarefas
  concluídas/pendentes, erros) e botões INICIAR / PAUSAR / RETOMAR / ENCERRAR.
- **Seguidores:** importa TXT, CSV e JSON do Instagram (`string_list_data[].value`),
  em lotes de 500, com deduplicação. Categorias: Novo contato, Interessado,
  Conversando, Cliente, Não interessado, Não contatar. Importar **não** autoriza
  mensagens automáticas.
- **Mensagens:** modelos com emojis/links; mensagem inicial sugerida do MovieFlix.
- **Automações:** respostas a mensagens recebidas, boas-vindas e comentários
  elegíveis, com intervalo, janela de horário, dias e limite próprios.
- **Agendamentos / Histórico / Notificações:** registros locais; histórico exportável
  pela base Room.

## 3. Segundo plano

`BotService` é um serviço em primeiro plano (`dataSync`) com notificação
persistente e ações PAUSAR / RETOMAR / ABRIR / ENCERRAR. O ciclo verifica a conta
ativa e registra a atividade no histórico. Se o usuário forçar a parada nas
configurações do Android, o sistema pode impedir a execução até nova abertura —
isso é limitação do Android, não do app.

## 4. Instagram — o que é e o que não é possível

A conexão usa o OAuth oficial da Meta já existente no backend
(`/api/instagram/*`), independente do login do app. O app **não** pede senha do
Instagram e **não** exige que o administrador crie app na Meta Developers.

Não implementado de propósito (a API oficial não permite): curtidas artificiais,
seguidores automáticos, disparos indiscriminados, contorno de limites da Meta.
Mensagens automáticas só valem para conversas que a API de Mensagens permite.

## 5. Build

O APK é compilado no GitHub Actions (`.github/workflows/build-socialbot-pro.yml`)
e publicado em `storage/apps/socialbot-pro.apk` com manifesto de versão e
histórico. O sandbox de desenvolvimento não tem Android SDK.

## 6. Estrutura

```
socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/
├── MainActivity.kt
├── AppViewModel.kt
├── auth/SocialBotAuth.kt
├── data/Entities.kt, Daos.kt, AppDatabase.kt, FollowersImporter.kt
├── service/BotService.kt
└── ui/AppRoot.kt, Screens.kt
```
