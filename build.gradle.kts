plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 の組み込み Kotlin が使う Kotlin Gradle Plugin のバージョンを Compose コンパイラと揃える
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
