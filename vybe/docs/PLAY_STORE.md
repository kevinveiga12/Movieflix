# VYBE — Preparação para Google Play Store

## Já pronto
- Package exclusivo: `run.vybe.app`
- `versionCode` / `versionName` em `android/app/build.gradle`
- Ícone adaptativo, splash, tema escuro, minSdk 24 / targetSdk 34
- Assinatura de release via variáveis de ambiente (`VYBE_KEYSTORE_BASE64`, `VYBE_KEYSTORE_PASSWORD`, `VYBE_KEY_ALIAS`, `VYBE_KEY_PASSWORD`)
- Workflow gera APK debug e AAB release (`bundleRelease`) e publica em Releases
- Ícone 512 e feature graphic em `play-store/`

## Para publicar (depende de você)
1. Gerar keystore de upload:
   `keytool -genkey -v -keystore vybe-upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias vybe`
2. Guardar o keystore e as senhas em local seguro (nunca no repositório).
3. Adicionar os secrets no GitHub: `VYBE_KEYSTORE_BASE64` (base64 do .jks), `VYBE_KEYSTORE_PASSWORD`, `VYBE_KEY_ALIAS`, `VYBE_KEY_PASSWORD`.
4. O workflow já gera o AAB (`bundleRelease`); baixar o artefato `vybe-release-aab` e enviar ao Play Console.
5. Criar o app no Play Console com o package `run.vybe.app`.
6. Preencher: Política de Privacidade (URL pública), classificação de conteúdo, público-alvo (inclui menores — exigirá Families Policy), declaração de segurança de dados.
7. Para o ambiente Teen: seguir a **Families Policy** do Google (anúncios, coleta de dados, conteúdo).
8. Enviar para revisão (faixa de teste interno primeiro).

## Pendências de infraestrutura
- Deploy do backend em domínio HTTPS (o APK aponta para `https://vybe.velixir.run`).
- Configurar `VYBE_JWT_SECRET`, `VYBE_ADMIN_BOOTSTRAP_TOKEN`, `GOOGLE_CLIENT_ID`, `SMS_PROVIDER_URL`.
