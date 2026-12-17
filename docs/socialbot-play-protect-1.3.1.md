# Social Bot PRO 1.3.1 — parecer sobre o bloqueio do Google Play Protect

Data: 2026-12-17

## 1. Versão publicada

| | 1.3.0 (anterior) | 1.3.1 (atual) |
|---|---|---|
| versionCode | 6 | 7 |
| Tamanho | 4.418.175 bytes | 4.418.099 bytes |
| SHA-256 | `9232e8f7666210c6650e77c781c5ca3497ab2857d1bc3579ac104a9452bb471f` | `3510eb68735a61bcfdc5bfa9c1474bd2135a86c65f65b594d421c7fe8ad48812` |
| Certificado de assinatura | `4C:68:B3:F2:0C:A8:E8:DA:54:D7:8D:F1:A3:76:43:47:57:E4:07:58:93:C8:0D:60:45:CE:E9:37:45:E9:21:62` | **o mesmo** |

A chave de assinatura foi preservada: o 1.3.1 instala por cima do 1.3.0 sem desinstalar e mantém os dados.

## 2. O que foi alterado no código

- `socialbot-pro/android/app/src/main/AndroidManifest.xml`: removidas `READ_MEDIA_IMAGES` e `READ_EXTERNAL_STORAGE`. Nenhuma linha do código as usava — a importação de seguidores usa o seletor do sistema (SAF/OpenDocument), que concede acesso só ao arquivo escolhido. Eram permissões declaradas sem uso.
- `socialbot-pro/android/app/build.gradle.kts`: `versionCode 6 → 7`, `versionName 1.3.0 → 1.3.1`.

Nada mais foi tocado. OAuth, Instagram Local, painel, servidor e MovieFlix principal estão intactos.

## 3. Auditoria do APK 1.3.0 (evidências)

- Assinatura APK Signature Scheme v2 presente e válida; certificado autoassinado `CN=MovieFlix`, válido de 20/11/2026 a 07/04/2054.
- Manifesto: `debuggable=false`, `testOnly=false`, sem `QUERY_ALL_PACKAGES`.
- Permissões declaradas: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE` (as duas últimas removidas no 1.3.1).
- `AccessibilityService` próprio, `exported=false`, `BIND_ACCESSIBILITY_SERVICE`, restrito a `com.instagram.android` via `packageNames`, com descrição visível ao usuário na tela de Acessibilidade.
- Código: sem `DexClassLoader`, sem reflexão, sem `Runtime.exec`/`ProcessBuilder`, sem leitura de clipboard, sem coleta de pacotes instalados. Rede apenas para `https://movieflix.velixir.run`.
- Nenhuma biblioteca de terceiros suspeita: apenas AndroidX/Compose, Room, OkHttp e DataStore.

## 4. Causa provável do bloqueio

**Hipótese principal, não confirmada no aparelho:** o bloqueio é a **Proteção avançada contra fraudes do Google Play Protect** (enhanced fraud protection), que bloqueia automaticamente a instalação por sideload de apps que declaram permissões sensíveis — entre elas **acessibilidade** — quando o APK vem de navegador, app de mensagens ou gerenciador de arquivos. Nesse modo o Play Protect bloqueia sem oferecer "instalar mesmo assim", que é exatamente o sintoma relatado.

Fontes:
- Google Brasil — "Android: Protegendo os brasileiros contra roubo de celular e fraude": o piloto bloqueia automaticamente a instalação de sideload quando o app declara uma das quatro permissões sensíveis (SMS, notificações, acessibilidade). https://blog.google/intl/pt-br/produtos/android-chrome-play/android-protegendo-os-brasileiros-contra-roubo-de-celular-e-fraude
- Android Authority: as quatro permissões monitoradas incluem Accessibility. https://www.androidauthority.com/google-play-protect-financial-fraud-apps-3411554
- Jason Bayton: enhanced fraud protection ativo em 185 mercados, bloqueia sideload de apps com accessibility services. https://bayton.org/android/android-enterprise-faq/enhanced-fraud-protection-enterprise

Isso é comportamento do sistema operacional sobre o **tipo de permissão**, não sobre um defeito do APK. Remover as permissões de mídia reduz a superfície, mas **não deve ser suficiente** para destravar a instalação, porque o gatilho é o `AccessibilityService`.

## 5. Política do Google

- O uso de `AccessibilityService` para automatizar outro app (Instagram) **não é elegível a `isAccessibilityTool=true`** — esse flag é só para ferramentas cujo propósito principal é assistir pessoas com deficiência. Ferramentas de automação são explicitamente listadas como não-elegíveis.
- Para apps não-elegíveis, o Google Play exige declaração no Play Console, divulgação destacada no app e consentimento afirmativo antes de levar o usuário às configurações de Acessibilidade. Automação determinística baseada em regras é admitida com finalidade estreita e clara; ações autônomas não.
- Fonte: https://support.google.com/googleplay/android-developer/answer/10964491

Consequência prática: o Instagram Local pode continuar existindo para uso próprio, mas **não é publicável na Play Store** como está, e a instalação por sideload em aparelhos com a proteção avançada ativa tende a ser bloqueada pelo sistema.

## 6. Alternativas permitidas (sem burlar proteção)

1. **Instalar via `adb install`** com depuração USB ativada pelo próprio usuário. O `adb` é um canal de desenvolvedor e costuma não ser afetado pelo bloqueio de sideload — depende do aparelho e da versão do Android; não foi testado aqui.
2. **Manter o Instagram Local apenas em aparelhos próprios**, com a proteção avançada desativada manualmente pelo dono nas configurações do Play Protect (decisão do usuário, não do app).
3. **Migrar as automações para a API oficial da Meta** (Graph API já integrada no app) — é o caminho que funciona na Play Store e não depende de acessibilidade. A decisão é do proprietário; nenhuma funcionalidade foi removida.

## 7. O que não foi testado

- Instalação limpa e instalação de atualização em aparelho físico (Samsung ou outro): o ambiente não tem aparelho nem emulador Android, e não tem `keytool`/`apksigner`/`adb`.
- Comportamento do Play Protect no aparelho do usuário.
- Testes do Instagram Local contra a UI real do Instagram.

O APK 1.3.1 foi compilado pelo workflow do GitHub Actions (run 50100576031, sucesso), com os 27 testes JVM da lógica passando, e publicado em `storage/apps/socialbot-pro.apk`. O download continua restrito ao administrador (`/api/admin/apps/socialbot/download`, 401 sem sessão de admin).
