import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// 读取发布签名凭据（keystore.properties，已 gitignore）；正式构建缺少专用密钥时拒绝继续
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val hasReleaseSigning = keystoreProperties.isNotEmpty()

android {
    namespace = "com.example.accountbook"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.accountbook"
        minSdk = 26
        targetSdk = 35
        versionCode = 63
        versionName = "1.0.1"
        // 通知诊断入口（2026-10-06）：**只在测试版启用**；正式版不带这个排查入口
        buildConfigField("boolean", "NOTIFICATION_DIAGNOSTICS", "false")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 开启混淆与资源压缩，提高逆向门槛（安全加固）
            isMinifyEnabled = true
            isShrinkResources = true
            // 正式发布必须使用专用 release 密钥，禁止回退到 debug 签名
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// assembleDebug 不需要 release 密钥；一旦请求正式打包而缺少签名配置，就在任务执行前明确失败。
if (!hasReleaseSigning) {
    gradle.taskGraph.whenReady {
        val releasePackagingTasks = setOf("assembleRelease", "bundleRelease", "packageRelease")
        if (allTasks.any { it.project == project && it.name in releasePackagingTasks }) {
            throw GradleException("发布构建缺少 keystore.properties，或其中的签名配置不完整；请先配置专用 release 签名")
        }
    }
}

// 导出 Room 数据库结构，用于后续迁移与版本校验
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
