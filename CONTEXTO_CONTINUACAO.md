# Contexto para continuar o TrainUs

## Projeto

O TrainUs é uma app Android em Kotlin com Jetpack Compose, Material 3 e SQLite. O Firebase Authentication gere as contas e o Cloud Firestore guarda os perfis, os grupos, os convites e as mensagens. A configuração atual usa o plano Spark. Ver [configuração Firebase](FIREBASE.md) para o projeto real e os emuladores.

## Comportamento atual

- **Grupos.** É o primeiro ecrã depois de iniciar sessão. Cada conta pode pertencer a três grupos. Tocar na foto ou no ícone do grupo abre os detalhes, com membros, convites e opção de sair. O admin pode editar o nome e a foto do grupo. Os convites usam links com validade de sete dias. O botão para convidar amigos dentro da app está reservado para implementação futura.
- **Chat.** As mensagens próprias aparecem à direita e as dos outros membros à esquerda, com outra cor, nick e avatar. As caixas ajustam-se ao texto até 80% da largura. A hora fica à direita em mensagens curtas e no canto inferior em mensagens longas. As mensagens estão organizadas por dia, no fuso horário do grupo.
- **Treino.** O seletor mostra 20 exercícios em duas colunas, com ilustrações anatómicas masculinas e um filtro para exercícios de máquina. Suporta nomes em português e inglês. Depois de gravar uma série, a carga e as repetições mantêm-se até mudar de exercício.
- **Histórico.** Cada treino agrupa as séries pelo exercício. O botão de edição fica junto do exercício e permite alterar os valores de cada série, incluindo quando têm cargas ou repetições diferentes. O SQLite v3 mantém os treinos associados ao UID e preserva os IDs durante a migração.
- **Corpo e ranks.** Existem vistas masculinas e femininas, de frente e de costas. Cada lado mostra os músculos correspondentes, com a carga máxima e o rank. O mapa distingue costas superiores, dorsais e lombares, bem como quadríceps, posteriores da coxa, gémeos, glúteos, antebraços e trapézios. O ecrã de ranks explica os limites. A pontuação por músculo é `floor(2 * cargaMáximaKg + 10 * log2(1 + repetiçõesTotais / 10))`, calculada a partir dos treinos concluídos. Bronze começa em 1, Prata em 40, Ouro em 80, Platina em 130 e Diamante em 200 pontos.
- **Perfil e idioma.** O UID é fixo e copiável. O ecrã Editar perfil permite alterar o nick e a foto. A preferência de idioma pode seguir o sistema ou ser definida para português de Portugal e inglês.

## Onde mexer

- `ui/workout/ExercisePicker.kt` e `ui/workout/WorkoutScreen.kt` para o catálogo, registo e histórico. As ilustrações estão em `app/src/main/res/drawable-nodpi/`.
- `domain/MuscleRanking.kt` para o cálculo dos pontos e `ui/body/BodyScreen.kt` para o mapa.
- `data/LocalWorkoutRepository.kt` para o SQLite e a migração.
- `data/FirebaseSocialRepository.kt`, `ui/groups/` e `ui/profile/` para as funcionalidades sociais. As permissões e os limites das transações estão em `firestore.rules`.
- `ui/TrainUsApp.kt` e `ui/AppLanguage.kt` para navegação e idioma. Os caminhos Kotlin acima são relativos a `app/src/main/java/com/compileerezacheng/trainus/`.

## Como testar

Para compilar e executar os testes unitários, usa `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`. Para testar o fluxo Firebase no Pixel 7, segue as instruções dos [emuladores Auth e Firestore](FIREBASE.md#android-emulator). O teste de integração das regras é executado a partir de `functions/` com `npm.cmd test`.

Os testes instrumentados incluem o seletor de máquinas, o treino e histórico, o mapa muscular, a migração SQLite e o fluxo de autenticação. Para uma validação manual do projeto publicado, usa duas contas de teste para verificar convites, chat e atualização de fotos entre dispositivos.
