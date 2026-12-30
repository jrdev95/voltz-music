plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "player.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // Definitivo: mudar equivale a criar outro app.
        applicationId = "app.voltz.music"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 16
        versionName = "0.6.2"
    }
    buildTypes {
        // Assinada com a chave de teste para instalar por cima. A chave definitiva vem antes da distribuição.
        release {
            signingConfig = signingConfigs.getByName("debug")
            // Sem otimizar, o Compose perde quadros nas animações.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "regras-r8.pro")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // O Android só deixa executar programas que ele mesmo extraiu do APK, e o Soloist depende de um.
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:domain"))
    implementation(project(":core:dsp"))
    implementation(project(":design-system"))
    implementation(project(":features"))
    implementation(project(":platform:audio-android"))
    implementation(project(":platform:library-android"))
    implementation(project(":platform:spotify-android"))
    implementation(libs.activity.compose)
    implementation(libs.koin.android)
    implementation(libs.media3.common)
}
