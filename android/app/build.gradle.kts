plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.fornalha.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.fornalha.app"
        minSdk = 26
        targetSdk = 34
        versionCode = run
        versionName = "1.$run"
    }
    val chave = file("fornalha.jks")
    val temChave = chave.exists() && !System.getenv("KS_PASS").isNullOrEmpty()
    signingConfigs {
        if (temChave) create("fixa") {
            storeFile = file("fornalha.jks")
            storePassword = System.getenv("KS_PASS")
            keyAlias = "fornalha"
            keyPassword = System.getenv("KS_PASS")
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            // Sem a chave fixa (secrets KS_B64 e KS_PASS), assina com a chave de depuração.
            signingConfig = signingConfigs.getByName(if (temChave) "fixa" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
