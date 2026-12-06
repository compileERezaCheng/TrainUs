import java.util.Properties
import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)

}

val firebaseProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun firebaseProperty(name: String, default: String) = firebaseProperties.getProperty(name, default)
fun quoteBuildConfig(value: String) = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
val packageName = "com.compileerezacheng.trainus"
val googleServices = file("google-services.json").takeIf { it.isFile }?.let { JsonSlurper().parse(it) as Map<*, *> }
val firebaseProject = googleServices?.get("project_info") as? Map<*, *>
val firebaseClient = (googleServices?.get("client") as? List<*>).orEmpty()
    .filterIsInstance<Map<*, *>>().firstOrNull { client ->
        val info = client["client_info"] as? Map<*, *>
        (info?.get("android_client_info") as? Map<*, *>)?.get("package_name") == packageName
    }
check(googleServices == null || firebaseClient != null) { "google-services.json has no client for $packageName." }
val demoProject = "demo-trainus"
val demoAppId = "1:1234567890:android:1234567890abcdef"
val demoKey = "A" + "0".repeat(38)
val firebaseProjectId = firebaseProperty("trainusFirebaseProjectId", firebaseProject?.get("project_id") as? String ?: demoProject)
val firebaseAppId = firebaseProperty("trainusFirebaseAppId", (firebaseClient?.get("client_info") as? Map<*, *>)?.get("mobilesdk_app_id") as? String ?: demoAppId)
val firebaseSenderId = firebaseProperty("trainusFirebaseSenderId", firebaseAppId.split(':').getOrElse(1) { "" })
val firebaseKey = firebaseProperty("trainusFirebaseApiKey", (firebaseClient?.get("api_key") as? List<*>).orEmpty()
    .filterIsInstance<Map<*, *>>().firstOrNull()?.get("current_key") as? String ?: demoKey)
val debugUsesEmulators = providers.gradleProperty("trainusFirebaseEmulators")
    .orElse(firebaseProperty("trainusFirebaseEmulators", (firebaseProjectId == demoProject).toString()))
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
        versionCode = 9
        versionName = "0.1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "FIREBASE_PROJECT_ID", quoteBuildConfig(firebaseProjectId))
        buildConfigField("String", "FIREBASE_APP_ID", quoteBuildConfig(firebaseAppId))
        buildConfigField("String", "FIREBASE_SENDER_ID", quoteBuildConfig(firebaseSenderId))
        buildConfigField("String", "FIREBASE_API_KEY", quoteBuildConfig(firebaseKey))
        buildConfigField("boolean", "FIREBASE_USE_EMULATORS", "false")
        buildConfigField("boolean", "SOCIAL_PUSH_ENABLED", providers.gradleProperty("trainusSocialPush")
            .orElse((firebaseProjectId != demoProject).toString()).get().toBooleanStrict().toString())
    }

    buildTypes {
        debug {
            if (debugUsesEmulators) {
                buildConfigField("String", "FIREBASE_PROJECT_ID", quoteBuildConfig(demoProject))
                buildConfigField("String", "FIREBASE_APP_ID", quoteBuildConfig(demoAppId))
                buildConfigField("String", "FIREBASE_SENDER_ID", quoteBuildConfig(demoAppId.split(':')[1]))
                buildConfigField("String", "FIREBASE_API_KEY", quoteBuildConfig(demoKey))
                buildConfigField("boolean", "FIREBASE_USE_EMULATORS", "true")
            }
        }
        release {
            isDebuggable = false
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
