<div align="center">

# TrainUs

**Regista os teus treinos, acompanha os teus ranks e treina com amigos.**

Android · Kotlin · Jetpack Compose | Web · Em desenvolvimento

[Descarregar nas Releases](https://github.com/compileERezaCheng/TrainUs/releases) · [Configuração do Firebase](FIREBASE.md)

</div>

## Da primeira série ao próximo rank

| Na app | O que podes fazer |
| --- | --- |
| **Treino** | Escolher exercícios ilustrados, registar cargas e repetições, e retomar um treino em curso. |
| **Histórico** | Rever treinos concluídos e editar as séries por exercício. |
| **Corpo** | Ver os ranks por músculo num mapa de frente e de costas. |
| **Grupos** | Juntar-te a até três grupos, entrar com um código revogável de 24 caracteres e conversar no chat. |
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

## Versão web

A versão web está em desenvolvimento para navegadores de telemóvel e computador.
Para testar a versão local, corre `npm.cmd test` e `npm.cmd run build` dentro de `web/`, depois serve a pasta `web/dist/` por HTTP local.

## Desenvolver

Abre a raiz do projeto no Android Studio com o SDK Android 37 instalado. A interface usa Jetpack Compose com Material 3. O SQLite guarda treinos e séries, e o Firebase Authentication e o Cloud Firestore suportam contas e funcionalidades sociais.

Para compilar a app e correr os testes unitários em Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Para usar os emuladores Firebase, segue o [guia de configuração](FIREBASE.md#android-emulator). Os testes de integração das regras correm a partir de `functions/` com `npm test`.
