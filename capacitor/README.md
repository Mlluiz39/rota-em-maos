# SaintDeni Rotas — versão Capacitor (Android)

Wrapper Android do app do motorista. Ele carrega a mesma PWA publicada em:

**https://painel.saintdenialimentos.com.br/app/**

Assim, o motorista instala um APK normalmente e recebe as atualizações feitas no `/app/` sem gerar um APK novo. O APK tem ID próprio (`br.com.mlluiz.rota.pwa`), então pode ser instalado ao lado do app Android nativo.

## O que está configurado

- WebView do Capacitor 9 carregando `/app/`.
- Permissões de localização para o botão **Atender** capturar a coordenada.
- Plugin `@capgo/capacitor-printer` para abrir a impressão nativa do Android nos relatórios (PDF de uma saída e PDF do dia). Na página web normal, o mesmo botão continua usando `window.print()`.
- Assinatura com a chave de teste do repositório (`signing/test-debug.keystore`), permitindo atualizar por cima.
- Ícone e splash com a identidade do SaintDeni.

## Gerar o APK

Requisitos: Node.js 24+, JDK 21 e Android SDK Platform 37.0 / Build Tools 37.0.0.

```sh
cd capacitor
npm ci
npx cap sync android
cd android
./gradlew assembleDebug
```

O APK fica em `capacitor/android/app/build/outputs/apk/debug/app-debug.apk`.

## Publicar pelo GitHub Actions

O workflow `.github/workflows/release-capacitor-apk.yml` gera o APK e o disponibiliza como artefato. Para criar uma Release:

```sh
git tag capacitor-v1.0.0
git push origin capacitor-v1.0.0
```

## Mudar endereço ou versão

- URL carregada: `server.url` em `capacitor.config.json`. Depois de alterar, rode `npm run sync`.
- Versão do APK: `versionCode` e `versionName` em `android/app/build.gradle`.

## Limitações

- O primeiro acesso precisa de internet para carregar a PWA publicada.
- Em iOS é necessário gerar o projeto no macOS com Xcode; este projeto está configurado para Android.
- A PWA continua sendo a fonte do layout e das regras; o APK só fornece a casca instalável e a impressão nativa.
