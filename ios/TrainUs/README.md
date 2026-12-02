# TrainUs iOS

The first iOS slice supports recording and resuming a workout, viewing workout history, and checking muscle ranks. Workouts are stored locally in the app's Documents folder, and the exercise picker reuses the Android illustrations.

Open `TrainUs.xcodeproj` on a Mac with Xcode to build for the iOS 16.0 deployment target.

Firebase sign-in, groups, chat, social profiles, cross-device sync, and migration of Android workout history are not connected in this first slice. Firebase needs an iOS app registration and its `GoogleService-Info.plist`; device and TestFlight builds also need Apple signing access.
