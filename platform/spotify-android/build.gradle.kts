plugins {
    alias(libs.plugins.android.library)
}

// A pasta "gerado" vem de nativo/preparar.py e nativo/compilar_librespot.py. Sem ela o app compila, mas o Spotify aparece como indisponível.
android {
    namespace = "player.platform.spotify"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    sourceSets["main"].apply {
        assets.srcDir("gerado/assets")
        jniLibs.srcDir("gerado/jniLibs")
    }
    sourceSets["androidTest"].apply {
        assets.srcDir("gerado/androidTest")
        jniLibs.srcDir("gerado/androidTestLibs")
    }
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
    implementation(project(":core:domain"))
    implementation(libs.coroutines.core)
    implementation(libs.media3.common)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.coroutines.android)
    androidTestImplementation(libs.androidx.test.runner)
}
