plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.joao.echolauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.joao.echolauncher"
        minSdk = 26
        targetSdk = 34
        versionCode = 19
        versionName = "3.1.1"
        // O Echo é 32 bits: só a biblioteca nativa armeabi-v7a do Vosk entra no APK
        ndk { abiFilters += "armeabi-v7a" }
    }

    // Chave fixa: todo APK sai com a mesma assinatura, então dá para
    // atualizar por cima com "adb install -r" sem desinstalar.
    signingConfigs {
        create("echo") {
            storeFile = file("echo.keystore")
            storePassword = "echolauncher"
            keyAlias = "echo"
            keyPassword = "echolauncher"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("echo")
        }
        debug {
            signingConfig = signingConfigs.getByName("echo")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // App pessoal: avisos do lint não devem impedir a geração do APK
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Reconhecimento de voz offline (assistente da 3.1)
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
}
