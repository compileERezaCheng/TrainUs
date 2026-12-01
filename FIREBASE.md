# Firebase Spark setup

Both Android builds read the registered Android client from `app/google-services.json`. The current file selects `train-us-beta`. Debug builds can instead use the local `demo-trainus` project with `-PtrainusFirebaseEmulators=true`. From `functions/`, use Node 22 and run `npm install` followed by `npm test` to run the backend integration suite.

The app uses Email/Password Authentication and Cloud Firestore. The Firestore rules enforce group membership, the three-group limit, group edits, invites, and message authorship. Profile and group avatars are compressed to at most 64 KiB and stored in separate Firestore documents.

## Android emulator

From `functions/`, start the services in a separate terminal and wait for the CLI to report that they are ready.

```powershell
npx.cmd firebase --config ../firebase.json emulators:start --project demo-trainus --only auth,firestore
```

The Android emulator reaches the host through `10.0.2.2`. On Android 17 or later, the debug app asks for local network access when you first create an account or sign in with the emulators. Allow access to continue. If you previously denied it, you can also grant it in the Android app settings or with ADB. The instrumented Firebase test grants this permission automatically. [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)

```powershell
adb shell pm grant com.compileerezacheng.trainus android.permission.ACCESS_LOCAL_NETWORK
```

Run the Android Firebase flow from the repository root with the AVD connected and the demo settings active.

```powershell
.\gradlew.bat -PtrainusFirebaseEmulators=true :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.compileerezacheng.trainus.FirebaseAppFlowTest'
```

This test passed on the Pixel 7 AVD running Android 17. It creates a demo account and profile, signs out and back in, then relaunches the activity with the Firestore client offline. It checks that the account can resume a workout and save another set, and that its workouts remain associated with its UID.

## Real Firebase project

For the registered Firebase project, enable Email/Password Authentication. Open [Firestore Database for train-us-beta](https://console.firebase.google.com/project/train-us-beta/firestore) and create the `(default)` database in production mode if it does not exist.

Publish `firestore.rules` under **Firestore Database → Regras** in the Firebase console, or deploy it from the repository root with an authenticated Firebase CLI account.

```powershell
.\functions\node_modules\.bin\firebase.cmd deploy --project train-us-beta --only firestore:rules
```

The app reads its options from `google-services.json` at build time and initializes Firebase from those options. The ignored root `local.properties` file can override the client configuration for a different project.

```properties
trainusFirebaseProjectId=your-project-id
trainusFirebaseAppId=your-android-app-id
trainusFirebaseApiKey=your-api-key
trainusFirebaseEmulators=false
```

Group invitation links use the `trainus://invite/<token>` Android URI and expire after seven days. In messaging apps that display it as text, copy the link into **Grupos → Entrar por link**.
