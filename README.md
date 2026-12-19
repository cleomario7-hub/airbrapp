# AirBR App (Android / Play Store)

## Antes de rodar o build no GitHub Actions
1. Adicione `app/google-services.json` (baixado do projeto Firebase `airbr-notifi`).
2. Não precisa de `gradlew`: o workflow instala o Gradle 8.7 sozinho.
3. Configure os Secrets no repositório:
   - `RELEASE_KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS`
   - `KEY_PASSWORD`
4. No servidor de `www.airbr.com.br`, suba `assetlinks.json` em `.well-known/assetlinks.json` substituindo `SHA256_DA_SUA_KEYSTORE_AQUI`.

## Resultado do build
Na aba Actions, abra a execução e baixe: `airbr-debug-apk` (instala no celular para testar) e `airbr-release-aab` (Play Store; só vem assinado se os 4 Secrets existirem).
