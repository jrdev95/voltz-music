plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Experimento da etapa 1: o Soloist oficial tocando dentro de um app Android.
// Antes de compilar, rode nativo/preparar.py, que gera a pasta "gerado".
android {
    namespace = "player.lab.soloist"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "player.prova.soloist"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 2
        versionName = "0.1.1"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    sourceSets["main"].apply {
        assets.srcDir("gerado/assets")
        jniLibs.srcDir("gerado/jniLibs")
    }
    packaging.jniLibs {
        // O carregador precisa existir como arquivo para ser executado.
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":design-system"))
    implementation(libs.activity.compose)
    implementation(libs.coroutines.core)
    implementation(libs.okhttp)
}
