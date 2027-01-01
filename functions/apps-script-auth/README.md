# TrainUs Auth

O Apps Script confirma cada início de sessão. Quem entra com palavra-passe recebe por email um código de 6 dígitos. Quem entra com Google tem de usar o email da conta TrainUs. Este serviço é independente do TrainUs Push.

## Instalar

Usa a conta Google que tem acesso ao Firestore e ao Firebase Authentication de `train-us-beta`. Os emails saem do endereço dessa conta.

### Preparar a assinatura no Google Cloud

No projeto `train-us-beta`, ativa a [IAM Service Account Credentials API](https://console.cloud.google.com/apis/library/iamcredentials.googleapis.com?project=train-us-beta). Em **IAM e administração → Contas de serviço**, cria a conta `trainus-mfa`, sem lhe atribuir funções no projeto. O endereço tem de ser `trainus-mfa@train-us-beta.iam.gserviceaccount.com`.

Abre as permissões **dessa conta de serviço** e concede à conta Google que publica o script a função **Service Account Token Creator** (`roles/iam.serviceAccountTokenCreator`). Limita a concessão a esta conta de serviço. Quem puder [assinar tokens](https://cloud.google.com/iam/docs/reference/credentials/rest/v1/projects.serviceAccounts/signJwt) pode criar sessões Firebase em nome de qualquer utilizador. Restringe também o acesso de edição ao script. A chave privada fica na Google.

### Configurar o Apps Script

1. Em [script.google.com](https://script.google.com), cria um projeto chamado **TrainUs Auth**.
2. Em **Definições do projeto**, ativa a opção que mostra o ficheiro de manifesto `appsscript.json`. Associa o script ao projeto Google Cloud de `train-us-beta` pelo número do projeto.
3. Copia `Code.js` para `Código.gs` e substitui o conteúdo de `appsscript.json` pelo desta pasta.
4. Executa `installTrainUsMfa` no editor e autoriza as permissões. O registo deve mostrar `TrainUs MFA ready`. Se falhar, verifica o acesso ao Firestore, ao Authentication e à assinatura no IAM. A função cria a chave dos códigos nas propriedades do script (`trainus.codeKey`). Não copies nem partilhes essa chave.
5. Em **Implementar → Nova implementação → App Web**, escolhe executar como **Eu** e acesso a **Qualquer pessoa**.
6. Copia o URL que termina em `/exec` para `TRAINUS_MFA_URL` no `.env`.

Para atualizar o código, usa **Implementar → Gerir implementações → Editar → Nova versão**. Assim o URL mantém-se.

### Atualizar um serviço que já está em produção

Segue esta ordem:

1. Atualiza `Código.gs` e publica uma nova versão da implementação. O manifesto não tem permissões novas. Não executes `pinExistingAccounts`.
2. Testa um início de sessão com código e outro com Google.
3. Publica as regras e a WebApp. Disponibiliza o novo APK.

O serviço novo funciona com as regras e as apps anteriores. As apps já instaladas também funcionam com as regras novas, mas não apagam a sessão no servidor quando o utilizador termina sessão. Passados 90 dias, mostram erros de acesso até o utilizador terminar sessão e voltar a entrar. Os treinos do Android ficam no telemóvel.

Ao publicar as regras, as sessões confirmadas há mais de 90 dias terminam logo.

## Pôr em produção

O serviço, as regras e as novas versões das apps dependem uns dos outros. Publica-os juntos. As versões antigas deixam de funcionar nesse momento.

1. Instala o serviço e põe o URL no `.env`.
2. Prepara o início de sessão com Google:
   - ativa **Google** em **Authentication → Sign-in method**;
   - regista na app Android, nas definições do projeto Firebase, o SHA-1 da chave que assina o APK. O `release` usa a chave indicada por `trainusKeystore` e `trainusKeystorePassword` em `~/.gradle/gradle.properties`, e `.\gradlew.bat :app:signingReport` mostra o valor;
   - adiciona o mesmo SHA-1 às restrições da chave de API Android, em **Google Cloud → APIs e serviços → Credenciais**. Sem isso, a app não consegue iniciar sessão;
   - põe o ID de cliente Web em `TRAINUS_GOOGLE_WEB_CLIENT_ID` no `.env`.
3. Compila a WebApp e o APK. Distribui só o APK `release`, nunca o `debug`:

   ```powershell
   npm.cmd --prefix web run build
   .\gradlew.bat :app:assembleRelease
   ```

4. Faz as alterações da secção seguinte na consola do Firebase.
5. Avisa quem já tem conta com palavra-passe: tem de entrar uma vez com a palavra-passe e o código **antes** de usar **Continuar com o Google** com o mesmo email. Caso contrário, o Firebase pode remover a palavra-passe. Se acontecer, recupera-se com **Esqueci-me da palavra-passe**.
6. Executa `pinExistingAccounts` no editor. A função guarda o email atual de todas as contas, para que ninguém possa mudar o email só com a palavra-passe e receber o primeiro código. O registo deve mostrar `TrainUs MFA pinned N accounts`. Se parar a meio, repete-a antes de continuar.
7. Logo a seguir, publica as regras e a WebApp e disponibiliza o APK:

   ```powershell
   .\functions\node_modules\.bin\firebase.cmd deploy --project train-us-beta --only "firestore:rules,hosting"
   ```

8. Testa com uma conta tua, primeiro com palavra-passe e depois com Google. Cria também uma conta de teste em cada cliente. Depois de guardar o nick, confirma que o fornecedor continua a ser `custom`, que o token mantém `trainusSession` e que consegues sincronizar um treino. Não registes o token nos logs. O serviço só funciona depois de as regras estarem publicadas. Se falhar, repõe as regras e a WebApp anteriores na consola do Firebase.

Não voltes a executar `pinExistingAccounts` depois disto. As contas criadas mais tarde e ainda por confirmar passariam a usar os emails reservados e ficariam presas ao email atual.

A função não marca os emails como verificados, de propósito. Se marcasse, uma conta criada por outra pessoa com o teu email manteria a palavra-passe dela depois de entrares com Google.

## Consola do Firebase

Em **Authentication → Settings**:

- **User actions:** confirma que a proteção contra enumeração de emails está ativa. Os projetos criados a partir de 15 de setembro de 2023 já a têm. Com ela ativa, um email novo só entra em vigor depois de confirmado nesse endereço. [Documentação](https://docs.cloud.google.com/identity-platform/docs/admin/email-enumeration-protection)
- **Password policy:** define o mínimo de 8 caracteres e o modo **Require**. Deixa desligada a opção que obriga a atualizar a palavra-passe ao entrar, para não bloquear contas antigas. [Documentação](https://firebase.google.com/docs/auth/web/password-auth)
- **User actions:** desativa a eliminação de contas pelos utilizadores, mas mantém a criação ativa. Se a consola não mostrar as duas opções em separado, não alteres nada, porque desativar também a criação impede contas novas. A documentação do Firebase descreve a opção, mas não diz se depende do plano. [Documentação](https://firebase.google.com/docs/auth/users)

## Pedidos

`POST` com `Content-Type: text/plain` e corpo JSON. Segue o redirecionamento do Apps Script. O estado HTTP não indica o resultado. Trata uma resposta que não seja JSON como `internal`.

```json
{ "action": "send", "idToken": "..." }
{ "action": "verify", "idToken": "...", "code": "012345" }
```

Com Google, `send` confirma a sessão sem enviar email ou responde `google-mismatch`. Os erros têm a forma `{ok:false, error:"..."}`. Os tempos são em segundos.

| Resposta | Significado |
|---|---|
| `{ok:true, verified:false, sentTo, attemptsLeft:3, expiresIn:600, retryAfter:60}` | Código enviado. O endereço em `sentTo` está parcialmente oculto. |
| `{ok:true, verified:true, customToken}` | Troca a credencial com `signInWithCustomToken` e confirma o UID e o documento da sessão. |
| `wrong-code` | Código incorreto. Consulta `attemptsLeft`. |
| `locked` | Três tentativas falhadas. Pede outro código. |
| `expired` | Código expirado, já usado ou de outro início de sessão. |
| `too-soon` | Espera o tempo indicado em `retryAfter`. |
| `quota` | Com `retryAfter`: cinco envios na última hora, dez nas últimas 24 horas ou 30 pedidos numa hora. Os pedidos com Google também contam. Sem `retryAfter`: acabou a quota diária do serviço ou a parte das contas novas. |
| `google-mismatch` | O serviço não conseguiu confirmar o endereço Google. Entra com palavra-passe. |
| `invalid-token` | Volta a iniciar sessão. |
| `invalid-request` | Pedido mal formado ou código sem 6 dígitos. Não gasta uma tentativa. |
| `internal` | Falha do serviço. |

A credencial de troca é válida por dois minutos. Não a registes nos logs nem a guardes. Se a resposta se perder depois de o serviço consumir o código, pede outro código quando terminar o tempo de espera. A sessão Firebase continua válida depois da troca.

Para testar, entra com a mesma conta em dois navegadores independentes. Confirma o código apenas no primeiro. O segundo deve continuar sem acesso aos treinos, mesmo que recarregues a página. O primeiro deve manter o acesso quando o Firebase renovar o token.

## Dados

- `loginCodes/{uid}` guarda o HMAC do código, a validade, as tentativas e os envios das últimas 24 horas. Cada envio limpa até 20 documentos sem envios nesse período.
- `mfaSessions/{uid}/sessions/{trainusSession}` identifica uma sessão confirmada. O serviço gera um identificador aleatório e inclui-o no token assinado. A sessão dura 90 dias a partir de `verifiedAt`. Apagar o documento retira o acesso dessa sessão ao Firestore. As apps apagam o da própria sessão quando o utilizador termina sessão com ligação à Internet. Os documentos expirados não são apagados automaticamente.
- `mfaUsage/newAccounts` conta os emails enviados hoje (UTC) às contas novas, ou seja, sem documento `mfaSessions/{uid}`. Estas contas partilham 40 emails por dia e não usam os últimos 50 da quota.
- `mfaSessions/{uid}` guarda o primeiro email confirmado ou o endereço registado por `pinExistingAccounts`. O campo `existing` dos documentos antigos já não é usado. Os códigos seguintes vão sempre para esse endereço e a conta Google tem de o usar. Se o utilizador mudar de email, confirma a identidade antes de atualizar o registo.
- O CacheService guarda as chaves públicas da Google até 6 horas e a contagem de pedidos por conta e fornecedor durante uma hora. Com Google, cada conta Google associada tem a sua contagem.

O serviço verifica a assinatura de cada token com essas chaves antes de fazer pedidos ao Firestore. Se o token indicar uma chave desconhecida, volta a pedi-las no máximo de 5 em 5 minutos, ou passado 1 minuto se o pedido falhar. Uma chave nova da Google pode demorar esse tempo a ser aceite.

Depois de um código certo, o serviço marca o email como verificado se ainda for o endereço que recebeu o código. Se falhar, volta a tentar no próximo código correto. Sem isso, o Firebase pode remover a palavra-passe quando o dono entrar com Google.

## Limites

- **Conta Firebase Authentication**. O código protege os dados no Firestore. Quem souber a palavra-passe continua a poder mudá-la, pedir a mudança do email ou apagar a conta se essa opção estiver ativa.
- **Contas novas**. Até à primeira confirmação, quem souber a palavra-passe pode mudar o email. Também não é possível detetar alterações anteriores à execução de `pinExistingAccounts`.
- **Pedidos repetidos**. Quem souber a palavra-passe pode gastar os envios dessa conta (cinco por hora e dez por 24 horas). Cada envio invalida o código anterior. Muda a palavra-passe se receberes códigos que não pediste.
- **Quota de emails**. Uma conta Gmail envia cerca de 100 emails por dia. As contas novas usam no máximo 40 por dia no total e nunca os últimos 50. Várias contas já confirmadas, com até dez envios cada, também podem esgotar a quota em conjunto.
- **Limite de pedidos**. O CacheService não é atómico, por isso muitos pedidos em paralelo podem ultrapassar os 30 por hora. O limite é por conta, por isso quem tiver muitas contas registadas ainda pode esgotar a quota diária de pedidos até ela ser reposta. Os limites dos códigos ficam no Firestore e não são ultrapassados.
- **Execuções simultâneas**. O Apps Script limita quantas execuções correm ao mesmo tempo. Quem enviar muitos pedidos, mesmo com tokens falsos, pode ocupar essas vagas e atrasar ou impedir outros inícios de sessão.
- **Terminar sessão sem ligação**. A sessão termina no dispositivo, mas continua válida no servidor até fazer 90 dias ou o documento ser apagado.
- **Notificações depois de a sessão expirar**. O telemóvel mantém o registo de notificações até ao próximo início de sessão. Essas notificações não têm conteúdo e a app ignora-as.
