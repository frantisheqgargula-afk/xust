import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// release 签名从 keystore.properties 读。证书与口令都只留在本机，两个文件都在 .gitignore 里。
// 文件不存在时就不配 release 签名（debug 构建照常能跑），免得在别的机器上 clone 下来直接编不过。
val keystorePropsFile = rootProject.file("keystore.properties")
val hasReleaseSigning = keystorePropsFile.exists()
val keystoreProps = Properties().apply {
    if (hasReleaseSigning) FileInputStream(keystorePropsFile).use { load(it) }
}

android {
    namespace = "com.zhou.kebiao"
    compileSdk {
        /*
         * 37.1 而非 36.1：PrismalAGSL v1.0.8 的 AAR 声明
         * "requires libraries and applications that depend on it to compile against
         * version 37 or later"，低于 37 会在 checkDebugAarMetadata 阶段直接失败。
         * targetSdk 仍保持 36，避免无意中切到 37 的新运行时行为。
         */
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.xust.helper"
        minSdk = 26
        targetSdk = 36
        versionCode = 48
        versionName = "2.4.11"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                // storeFile 相对工程根目录写，避免与 app 模块的路径搞混
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 没开 R8：开了能显著减小体积，但 PDFBox 与 kotlinx.serialization 都需要 keep 规则，
            // 不实机跑一遍就不敢开 —— 那会把「打包成功」误当成「功能正常」。
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        // 界面需要显示版本号，用于确认"装的到底是不是新包"
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.pdfbox.android)
    implementation(libs.okhttp)
    implementation(libs.zxing.embedded)
    implementation(libs.alipay.sdk)
    implementation(libs.androidx.security.crypto)
    // 液态玻璃（实验）：Compose 原生 AGSL 实现，替代此前失败的 GLES 方案
    implementation(libs.prismal)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
