# TrainUs iOS

The iOS app supports Firebase email/password sign-in, guest use, recording and resuming workouts, viewing workout history, and checking muscle ranks. Workouts stay on the device: guest data uses the original local file, while each signed-in Firebase UID gets a separate file. There is no cloud workout sync yet.

To enable Firebase sign-in, register the iOS bundle ID `com.compileerezacheng.trainus` in the `train-us-beta` Firebase project, enable Email/Password in Authentication, and place its `GoogleService-Info.plist` at `ios/TrainUs/TrainUs/GoogleService-Info.plist`. This file is ignored by Git and is copied into the app by the Xcode build. Without it, sign-in is disabled and guest workouts remain available.

For hosted builds, set the repository secret `TRAINUS_IOS_FIREBASE_CONFIG` to the Base64-encoded iOS configuration file. See the [Firebase and iPhone setup in the main README](../../README.md#ativar-o-login-do-firebase-no-ios).

The **iOS Simulator Build** workflow compiles the simulator target without signing. The simulator build runs in Xcode's simulator.

The separate **iOS Device Build** workflow builds the `iphoneos` target on a hosted Mac and uploads a `TrainUs-<version>-unsigned.ipa` artifact. The artifact contains the arm64 device app and must be signed before installation on an iPhone. For personal testing with a standard Apple Account, [AltStore Classic on Windows](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows) can sign and install the IPA. For TestFlight distribution, archive and export an App Store distribution build with an enrolled Apple Developer team.
