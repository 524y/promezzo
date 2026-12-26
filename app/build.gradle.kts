plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.promezzo"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.promezzo"
        minSdk = 33
        targetSdk = 37
        // Actions では実行番号を使い、ビルドのたびに増やす。ローカルのビルドは 1 になる。
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.2.0-beta.1"
    }

    // CI では GitHub の Secret から復元した専用の鍵で署名する。どのビルドも同じ鍵で署名されるので、
    // 新しい APK を上書きインストールできる。鍵がない環境（ローカルなど）ではデバッグ鍵で署名する。
    val keystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // release ビルドは debuggable ではないため、音声処理が実機と同じ速度で動く。
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        // 端末の設定の「アプリの言語」に、日本語と英語を出す（values の言語は res/resources.properties に書く）
        generateLocaleConfig = true
        // ライブラリだけがほかの言語に対応していると、その言語の端末で文言の言語が混ざる
        localeFilters += listOf("en", "ja")
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Media3 の Player を使うクラスのテストで、android.jar の空のメソッドが例外を出さないようにする
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.androidx.work.runtime.ktx)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
}
