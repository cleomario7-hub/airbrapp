# AirBR App (Android / Play Store)

## Antes de rodar o build no GitHub Actions
1. Adicione `app/google-services.json` (baixado do projeto Firebase `airbr-notifi`).
2. Copie `gradlew` e `gradle/wrapper/gradle-wrapper.properties` de um projeto Android existente (ex.: `orcafacil` ou `DFLocal`).
3. Configure os Secrets no repositório:
   - `RELEASE_KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS`
   - `KEY_PASSWORD`
4. No servidor de `www.airbr.com.br`, suba `assetlinks.json` em `.well-known/assetlinks.json` substituindo `SHA256_DA_SUA_KEYSTORE_AQUI`.
