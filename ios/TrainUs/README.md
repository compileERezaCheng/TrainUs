# TrainUs iOS

The iOS app supports Firebase email/password sign-in, guest use, recording and resuming workouts, viewing workout history, and checking muscle ranks. Workouts stay on the device: guest data uses the original local file, while each signed-in Firebase UID gets a separate file. There is no cloud workout sync yet.

To enable Firebase sign-in, register the iOS bundle ID `com.compileerezacheng.trainus` in the `train-us-beta` Firebase project, enable Email/Password in Authentication, and place its `GoogleService-Info.plist` at `ios/TrainUs/TrainUs/GoogleService-Info.plist`. This file is ignored by Git and is copied into the app by the Xcode build. Without it, sign-in is disabled and guest workouts remain available.

The manual GitHub Actions workflow builds the iOS Simulator target with `CODE_SIGNING_ALLOWED=NO`. Device installation and TestFlight still require Apple signing and Apple Developer Program access.
