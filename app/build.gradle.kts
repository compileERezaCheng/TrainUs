import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)

}

val env = Properties().apply {
    rootProject.file(".env").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun envValue(name: String, default: String) = env.getProperty("TRAINUS_$name")?.trim()?.ifEmpty { null } ?: default
fun quoteBuildConfig(value: String) = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
val packageName = "com.compileerezacheng.trainus"
val demoProject = "demo-trainus"
val demoAppId = "1:1234567890:android:1234567890abcdef"
val demoKey = "A" + "0".repeat(38)
val firebaseProjectId = envValue("FIREBASE_PROJECT_ID", demoProject)
val firebaseAppId = envValue("FIREBASE_ANDROID_APP_ID", demoAppId)
val firebaseSenderId = firebaseAppId.split(':').getOrElse(1) { "" }
val firebaseKey = envValue("FIREBASE_ANDROID_API_KEY", demoKey)
val debugUsesEmulators = providers.gradleProperty("trainusFirebaseEmulators")
    .orElse(envValue("FIREBASE_EMULATORS", (firebaseProjectId == demoProject).toString()))
    .get().toBooleanStrict()

android {
    namespace = "com.compileerezacheng.trainus"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = packageName
        minSdk = 24
        targetSdk = 37
        versionCode = 10
        versionName = "0.1.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "FIREBASE_PROJECT_ID", quoteBuildConfig(firebaseProjectId))
        buildConfigField("String", "FIREBASE_APP_ID", quoteBuildConfig(firebaseAppId))
        buildConfigField("String", "FIREBASE_SENDER_ID", quoteBuildConfig(firebaseSenderId))
        buildConfigField("String", "FIREBASE_API_KEY", quoteBuildConfig(firebaseKey))
        buildConfigField("String", "MFA_URL", quoteBuildConfig(envValue("MFA_URL", "")))
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", quoteBuildConfig(envValue("GOOGLE_WEB_CLIENT_ID", "")))
        buildConfigField("boolean", "FIREBASE_USE_EMULATORS", "false")
        buildConfigField("boolean", "SOCIAL_PUSH_ENABLED", providers.gradleProperty("trainusSocialPush")
            .orElse((firebaseProjectId != demoProject).toString()).get().toBooleanStrict().toString())
    }

    signingConfigs {
        // Set in ~/.gradle/gradle.properties, outside the repository.
        providers.gradleProperty("trainusKeystore").orNull?.let { keystore ->
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.gradleProperty("trainusKeystorePassword").get()
                keyAlias = "trainus"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        debug {
            if (debugUsesEmulators) {
                buildConfigField("String", "FIREBASE_PROJECT_ID", quoteBuildConfig(demoProject))
                buildConfigField("String", "FIREBASE_APP_ID", quoteBuildConfig(demoAppId))
                buildConfigField("String", "FIREBASE_SENDER_ID", quoteBuildConfig(demoAppId.split(':')[1]))
                buildConfigField("String", "FIREBASE_API_KEY", quoteBuildConfig(demoKey))
                // npm run start:mfa, from functions/
                buildConfigField("String", "MFA_URL", quoteBuildConfig("http://10.0.2.2:9199"))
                buildConfigField("boolean", "FIREBASE_USE_EMULATORS", "true")
            }
        }
        // APK to distribute: .\gradlew.bat :app:assembleRelease
        // Android rejects an update signed with another key, and reinstalling loses the local workouts, so keep
        // a backup of the key. Without it, the APK is unsigned and cannot be installed.
        release {
            isDebuggable = false
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("boolean", "FIREBASE_USE_EMULATORS", "false")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(platform(libs.androidx.compose.bom))
    implementation(platform(libs.firebase.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
