<div align="center">

# TrainUs

**Regista os teus treinos, acompanha os teus ranks e treina com amigos.**

Android · Kotlin · Jetpack Compose | iOS · SwiftUI

[Descarregar nas Releases](https://github.com/compileERezaCheng/TrainUs/releases) · [Configuração do Firebase](FIREBASE.md)

</div>

## Da primeira série ao próximo rank

| Na app | O que podes fazer |
| --- | --- |
| **Treino** | Escolher exercícios ilustrados, registar cargas e repetições, e retomar um treino em curso. |
| **Histórico** | Rever treinos concluídos e editar as séries por exercício. |
| **Corpo** | Ver os ranks por músculo num mapa de frente e de costas. |
| **Grupos** | Juntar-te a até três grupos, entrar com um código de cinco caracteres e conversar no chat. |
| **Amigos** | Procurar por nick ou UID, aceitar pedidos e comparar os ranks quando o perfil os disponibiliza. |

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/exercise_bench_press.jpg" alt="Ilustração do exercício de supino" width="270">
  <img src="app/src/main/res/drawable-nodpi/anatomy_male_front.png" alt="Figura anatómica usada no mapa muscular" width="150">
</p>

Os treinos são guardados no dispositivo. Por defeito, só os teus amigos podem ver os ranks no teu perfil. Podes mudar a visibilidade, a figura do corpo, o idioma e o tema nas definições.

## Instalar no Android

1. Abre as [Releases do TrainUs](https://github.com/compileERezaCheng/TrainUs/releases) e descarrega o APK.
2. Abre o APK no telemóvel e segue os passos do Android para instalar. É necessário Android 7.0 ou posterior.
3. Cria conta, escolhe um nick sem espaços e começa o primeiro treino.

## Instalar no iPhone sem pagar

É necessário um iPhone com **iOS 16 ou posterior**, um PC Windows com AltServer e uma conta Apple gratuita. A beta iOS permite registar treinos, consultar o histórico e ver os ranks no dispositivo.

1. Abre [iOS Device Build](https://github.com/compileERezaCheng/TrainUs/actions/workflows/ios-device-build.yml), escolhe uma execução bem-sucedida e descarrega `trainus-ios-unsigned` em **Artifacts**. Extrai o ficheiro `.ipa` do ZIP.
2. Segue o [guia do AltStore Classic para Windows](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows). Liga o iPhone ao PC por USB e instala o AltStore pelo AltServer com a tua conta Apple.
3. Envia o IPA para o iPhone. No AltStore, abre **My Apps**, toca em **+** e seleciona o ficheiro. Usa **Refresh All** com o AltServer disponível para renovar a instalação a cada sete dias.

Cada pessoa pode instalar e renovar a beta com a própria conta. Se só queres testar os treinos, podes entrar como convidado.

### Ativar o login do Firebase no iOS

1. Abre o projeto [`train-us-beta` no Firebase](https://console.firebase.google.com/project/train-us-beta/settings/general) e vai a **Definições do projeto → Geral → As tuas apps → Adicionar app → iOS**.
2. Regista o bundle ID `com.compileerezacheng.trainus` e descarrega o `GoogleService-Info.plist`. Usa o mesmo projeto do Android para reutilizar as contas. Em **Authentication → Sign-in method**, confirma que **Email/Password** está ativo.
3. No Windows, abre o PowerShell na pasta onde descarregaste o ficheiro e copia-o em Base64:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\GoogleService-Info.plist).Path)) | Set-Clipboard
   ```

4. No repositório, abre **Settings → Secrets and variables → Actions → New repository secret**. Usa o nome `TRAINUS_IOS_FIREBASE_CONFIG` e cola o valor copiado.
5. Em [iOS Device Build](https://github.com/compileERezaCheng/TrainUs/actions/workflows/ios-device-build.yml), carrega em **Run workflow** na `main`. Descarrega o IPA dessa execução para testar o login.

Para compilar localmente no Xcode, coloca o ficheiro em `ios/TrainUs/TrainUs/GoogleService-Info.plist`. O Git ignora esse ficheiro. As builds sem configuração permitem testar em modo convidado.

## Desenvolver

Abre a raiz do projeto no Android Studio com o SDK Android 37 instalado. A interface usa Jetpack Compose com Material 3. O SQLite guarda treinos e séries, e o Firebase Authentication e o Cloud Firestore suportam contas e funcionalidades sociais.

Para compilar a app e correr os testes unitários em Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Para usar os emuladores Firebase, segue o [guia de configuração](FIREBASE.md#android-emulator). Os testes de integração das regras correm a partir de `functions/` com `npm test`.
