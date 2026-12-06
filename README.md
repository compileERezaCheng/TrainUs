<div align="center">

# TrainUs

**Regista os teus treinos, acompanha os teus ranks e treina com amigos.**

Android · Kotlin · Jetpack Compose | WebApp beta

[Abrir TrainUs no browser](https://train-us-beta.web.app/) · [Descarregar o APK Android](https://github.com/compileERezaCheng/TrainUs/releases) · [Configuração do Firebase](FIREBASE.md)

</div>

## Da primeira série ao próximo rank

| Na app | O que podes fazer |
| --- | --- |
| **Treino** | Escolher exercícios ilustrados, registar cargas e repetições, e retomar um treino em curso. |
| **Histórico** | Rever treinos concluídos e editar as séries por exercício. |
| **Corpo** | Ver os ranks por músculo num mapa de frente e de costas. |
| **Grupos** | Juntar-te a até três grupos, entrar por convite e conversar no chat. |
| **Amigos** | Procurar por nick ou UID, aceitar pedidos e comparar os ranks quando o perfil os disponibiliza. |

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/exercise_bench_press.jpg" alt="Ilustração do exercício de supino" width="270">
  <img src="app/src/main/res/drawable-nodpi/anatomy_male_front.png" alt="Figura anatómica usada no mapa muscular" width="150">
</p>

O histórico de treino do Android é guardado no dispositivo. Na WebApp, os treinos concluídos sincronizam entre browsers quando inicias sessão. Por defeito, só os teus amigos podem ver os ranks no teu perfil. Podes mudar a visibilidade, a figura do corpo, o idioma e o tema nas definições.

## Abrir no browser

1. Abre [train-us-beta.web.app](https://train-us-beta.web.app/) no PC, no Android ou no iPhone.
2. Entra com a tua conta TrainUs ou cria uma conta. Podes usar a mesma conta da app Android.

## Instalar no Android

1. Num telemóvel com Android 7.0 ou posterior, abre as [Releases do TrainUs](https://github.com/compileERezaCheng/TrainUs/releases).
2. Abre **Assets** na release que queres instalar e descarrega o ficheiro `.apk`.
3. Abre o ficheiro em **Transferências** e toca em **Instalar**. Se o Android pedir autorização, permite a instalação a partir da app que abriu o APK e volta ao instalador.
4. Abre o TrainUs e inicia sessão ou cria uma conta.

Para atualizar a beta instalada e conservar o histórico local, abre o novo APK por cima da instalação existente.

## Desenvolver

Abre a raiz do projeto no Android Studio com o SDK Android 37 instalado. A interface usa Jetpack Compose com Material 3. O SQLite guarda treinos e séries, e o Firebase Authentication e o Cloud Firestore suportam contas e funcionalidades sociais.

Para compilar a app e correr os testes unitários em Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Para usar os emuladores Firebase, segue o [guia de configuração](FIREBASE.md#android-emulator). Os testes de integração das regras correm a partir de `functions/` com `npm test`.

Para testar a WebApp localmente, corre `npm.cmd --prefix web test` e `npm.cmd --prefix web run build`, depois serve `web/dist/` por HTTP local.
