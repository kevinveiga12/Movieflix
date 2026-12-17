# Roteiro de teste — Social Bot PRO 2.1.1

Legenda: **APROVADO** = evidência registrada · **PENDENTE** = requer Samsung físico.

| # | Etapa | Status | Evidência |
|---|---|---|---|
| 1 | Abrir o Social Bot | PENDENTE | requer Samsung físico |
| 2 | Reconhecer o Instagram instalado | PENDENTE | requer Samsung físico |
| 3 | Detectar a sessão já aberta | PENDENTE | requer Samsung físico |
| 4 | Identificar o perfil | PENDENTE | requer Samsung físico |
| 5 | Ler informações visíveis | PENDENTE | requer Samsung físico |
| 6 | Abrir uma tarefa | PENDENTE | requer Samsung físico |
| 7 | Iniciar a execução | PENDENTE | requer Samsung físico |
| 8 | Detectar a tela atual | PENDENTE | requer Samsung físico |
| 9 | Registrar o resultado | PENDENTE | requer Samsung físico |
| 10 | Pausar e retomar | PENDENTE | requer Samsung físico |
| 11 | Parar a execução | PENDENTE | requer Samsung físico |
| 12 | Consultar o histórico | PENDENTE | requer Samsung físico |

## Evidências de build (CI)

- APK 2.1.1 compilado e publicado pelo workflow `Build Social Bot PRO`.
- Instalação e abertura em emulador Android 14 (aparelho limpo) — não cobre migração de banco.

## Como coletar os registros do Samsung

1. Abrir o app → **Mais → Configurações → Diagnóstico**.
2. Tocar em **Compartilhar diagnóstico** e enviar o texto.
3. Se o app fechar antes de abrir, enviar também: `adb logcat -d -b crash` (ou o relatório de erro do Android).
