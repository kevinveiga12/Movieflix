# Deploy na Velixir — diagnóstico e runbook

Este documento registra o diagnóstico do deploy da MovieFlix na Velixir e o
procedimento seguro para publicar novas releases sem tocar em produção.

## Sintomas observados

- Painel da Velixir: `Build Status: FAILED`, com
  `Response status code does not indicate success: 404 (Not Found).`
- Aviso no release: "The source for this release is no longer stored. Older
  uploads are removed once an app's sources pass 1 GB, and this one was removed
  on 19 Nov 2026."
- O botão "Copy log" devolve apenas a mensagem HTTP 404.

## O que foi descartado com evidência

| Suspeita | Verificação | Resultado |
| --- | --- | --- |
| Código quebrado | `npm ci --include=dev`, `tsc --noEmit`, `npm run build` | passam (build em ~7 s) |
| Node/config | `nixpacks.toml` fixa `nodejs_22`, `npm ci --include=dev`, `npm run build` | igual à versão que funcionava |
| Repositório privado/inacessível | tarball público do commit baixa (30,7 MB) | acessível |
| Integração GitHub desligada | status `velixir/movieflix` é postado pelo `velixir-deploy[bot]` em cada push | ativa |
| Tamanho do envio | 58 MB → 30 MB não mudou o resultado | não é o gatilho isolado |

## A produção está atualmente desatualizada

`GET /api/catalog/posters` (rota criada no commit `1ae9849`) responde
`404 Cannot GET` em https://movieflix.velixir.run — ou seja, o processo em
produção roda código **anterior** a esse commit. O `dist/` do site não muda
nesse commit, por isso comparar o hash do bundle não revela a defasagem;
a rota de API revela.

## Leitura do erro 404

O 404 não é do site nem do build de código: é da **leitura do arquivo de
fonte do release** no armazenamento da Velixir, no momento em que o build vai
buscá-lo. O painel diz explicitamente que a fonte daquele release foi removida
pela política de retenção (1 GB por app, ~30 MB por envio).

Isso explica os dois padrões vistos:

1. Falhas intermitentes com configuração idêntica — o release antigo é purgado
   e o build enfileirado não encontra mais o arquivo.
2. Falha imediata ao repetir "Deploy latest commit" no mesmo commit — o release
   já existente perdeu a fonte e não é reenviado.

## Procedimento seguro de publicação

Nunca apagar o app, nunca recriar o projeto. Sempre:

1. Rodar as verificações locais:
   ```bash
   npm ci --include=dev
   npx tsc --noEmit
   npm run build
   ```
2. Publicar por um caminho que **reenvie a fonte** (CLI `velixir deploy` no
   diretório do projeto, ou um commit novo que dispare o App), em vez de repetir
   o deploy do mesmo release.
3. Confirmar que o release novo ficou saudável **antes** de considerar pronto:
   ```bash
   curl -s https://movieflix.velixir.run/api/health
   curl -s -o /dev/null -w '%{http_code}\n' \
     'https://movieflix.velixir.run/api/catalog/posters?ids=550'
   ```
   A segunda chamada só responde `200` quando o código publicado inclui o
   commit `1ae9849` ou posterior — é o marcador de versão usado neste projeto.
4. Se o release falhar, ler o log de build pelo id do release
   (`GET /api/v1/releases/{id}/build-log`) antes de tentar de novo.

## Retenção de fontes

Cada envio guarda um arquivo de ~30 MB (o repositório compactado tem 30,7 MB;
descompactado, 55 MB, dos quais ~20 MB são APKs em `public/apk/` e ~27 MB são
os catálogos JSON em `public/filmes/`). Com o teto de 1 GB, o pool comporta
cerca de 33 releases. Reduzir o pacote desacelera o problema, mas não substitui
publicar por um caminho que reenvie a fonte.

---

## API de releases e ativação (verificado em 2026-11-23)

O auto-deploy por push (`velixir/movieflix` status no commit) continua sujeito
ao 404 de retenção descrito acima: o release é criado, mas o build não acha a
fonte. Medido nesta data: v210 (commit `86d5ffe`) nasceu e falhou com
`Response status code does not indicate success: 404 (Not Found).` — exatamente
o sintoma já documentado. v209 (commit `6208b8c`) compilou e ficou `Succeeded`.

Base da API: `https://velixir.net` (não `api.velixir.run`, que devolve o HTML do
painel). Autenticação: header `X-API-Key`.

```bash
# App real (o ID citado nas tarefas tem um dígito trocado: 44d4, não 44b4)
A=ff356224-47e9-44d4-b54b-499c4fe1f990

# Releases, do mais novo para o mais antigo
curl -s -H "X-API-Key: $VELIXIR_API_KEY" \
  "https://velixir.net/api/v1/apps/$A/releases"

# Log de build de um release (diz se foi 404 de fonte ou erro de código)
curl -s -H "X-API-Key: $VELIXIR_API_KEY" \
  "https://velixir.net/api/v1/releases/<releaseId>/build-log"
```

### Publicar = ATIVAR um release que já compilou

`POST /api/v1/apps/{appId}/deployments` com `{"releaseId":"..."}`. Isso cria um
registro `deployment` no slot `production` com status `Pending` e faz a troca de
pods. **Não reenviar a fonte por este caminho** — é por isso que ele não sofre o
404 de retenção, e é o substituto correto de "Deploy latest commit".

```bash
curl -s -H "X-API-Key: $VELIXIR_API_KEY" -H "Content-Type: application/json" \
  -X POST -d '{"releaseId":"<id-do-release-Succeeded>"}' \
  "https://velixir.net/api/v1/apps/$A/deployments"
```

Depois confirmar (o `/api/health` devolve `startedAt` novo quando os pods
realmente trocaram):

```bash
curl -s https://movieflix.velixir.run/api/health
```

Se o release mais novo falhar, publicar o último `Succeeded` mantém produção no
código bom — nunca se aponta produção para um release `Failed`.

## 2026-11-28 — release 292 falhou, 291 publicada

A release 292 (commit `3ba951c`, o commit que publica o APK 1.0.17) falhou com o
mesmo `404 (Not Found)` de retenção de fonte. A 291 (`a1f80c1`) compilou e foi
publicada, mas é ANTERIOR ao commit do APK — então produção continuou servindo
o 1.0.16.

Lição: o commit que publica o APK precisa ele mesmo compilar. Quando ele falha,
não basta publicar a release anterior: ela não contém o APK novo. Um commit
seguinte (que reenvia a fonte) resolve, porque carrega o APK já comitado.

## 2026-12-01 — 1.0.21: build OK, deploy do commit do APK falhou

O workflow `Build APKs` do commit `a26e28a` compilou e publicou os APKs com
sucesso (passo "Publicar APK Android no site" = success), gerando o commit
`5c52c82` com `storage/apps/movieflix-tv.apk` (1.0.21, versionCode 23,
SHA-256 `501e3e8d...`) e o manifesto `storage/apps/tv-version.json` atualizado.

O deploy da Velixir para `5c52c82` **falhou** (release `78e83d4c`, mesmo 404 de
retenção de fonte). Produção continuou no release de `a26e28a`, que é anterior
ao commit do APK — logo `/api/apps/tv/version` seguia anunciando 1.0.20.

O APK em si já estava público e íntegro em
`raw.githubusercontent.com/.../main/storage/apps/movieflix-tv.apk` (SHA-256
idêntico ao do manifesto), porque o workflow o comitou no `main`.

Correção aplicada: um commit seguinte (este documento) reenvia a fonte e
carrega o APK já comitado — exatamente a lição de 2026-11-28.

### Defeito separado: o job estoura o timeout de 60 min

O job `build` tem `timeout-minutes: 60`. Os passos de emulador
("Rodar emulador e capturar telas") rodam DEPOIS da publicação e não terminam
dentro do limite, então o run é marcado `cancelled` mesmo tendo compilado e
publicado tudo. Consequências: o run parece uma falha, e os passos
"Upload APKs" / "Upload chave de assinatura" (que vêm depois do emulador) são
pulados.

Não corrigido nesta rodada de propósito: qualquer alteração em
`.github/workflows/build-apks.yml` dispara um build novo, e a trava de entrega
do próprio workflow falha quando `versionCode` não é maior que o publicado
(23 não é maior que 23). A correção deve entrar junto com o próximo
`versionCode` (24), movendo os passos de emulador para um job separado com
`continue-on-error: true`, ou elevando o timeout do job.
