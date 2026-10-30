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
        versionCode = 41
        versionName = "3.10.0"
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
