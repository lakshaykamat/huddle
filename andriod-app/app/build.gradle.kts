plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.devtools.ksp")
}

val localUrl = providers.gradleProperty("huddleLocalUrl").orElse("http://10.0.2.2:3000/").get()
val deployedUrl = providers.gradleProperty("huddleDeployedUrl").orElse("https://example.invalid/").get()
fun firebaseSetting(name: String) = providers.gradleProperty(name).orElse("").get()
val firebaseProject = firebaseSetting("huddleFirebaseProjectId")
val firebaseApp = firebaseSetting("huddleFirebaseAppId")
val firebaseKey = firebaseSetting("huddleFirebaseApiKey")
val firebaseSender = firebaseSetting("huddleFirebaseSenderId")
val firebaseConfigured = listOf(firebaseProject, firebaseApp, firebaseKey, firebaseSender).all { it.isNotBlank() }
require(localUrl.endsWith("/")) { "huddleLocalUrl must end with /" }
require(deployedUrl.startsWith("https://") && deployedUrl.endsWith("/")) {
    "huddleDeployedUrl must use HTTPS and end with /"
}

android {
    namespace = "com.example.huddle"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.huddle"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "FIREBASE_CONFIGURED", firebaseConfigured.toString())
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"$firebaseProject\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"$firebaseApp\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"$firebaseKey\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"$firebaseSender\"")
    }
    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"$localUrl\"")
        }
        release {
            buildConfigField("String", "BASE_URL", "\"$deployedUrl\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("androidx.work:work-runtime-ktx:2.10.4")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("io.socket:socket.io-client:2.1.2") {
        exclude(group = "org.json", module = "json")
    }
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
