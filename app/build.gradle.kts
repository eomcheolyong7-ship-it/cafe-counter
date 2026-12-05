plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.cafecounter"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.cafecounter"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        // 고정된 디버그 키로 서명한다 (keystore/debug.keystore, 저장소에 포함됨).
        // 매번 빌드할 때마다 서명이 바뀌면 새 APK를 기존 앱 위에 덮어 설치할 수
        // 없어서(삭제 후 재설치해야 함), 서명을 고정해 "덮어쓰기 업데이트"가
        // 되게 하기 위함. 디버그 전용 키라 민감 정보 아님 — 커밋해도 안전.
        getByName("debug") {
            storeFile = file("${rootProject.projectDir}/keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
