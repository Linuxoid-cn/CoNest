import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// ---------------------------------------------------------------------------
// 接口层开关：后端地址全局只认一个变量，代码里没有任何硬编码的地址。
//
//   优先级：local.properties  →  gradle.properties  →  兜底值
//   1) local.properties（本机私有，已 git 忽略）—— 日常换服务器只改这一行：
//        conest.apiBaseUrl=http://192.168.1.20:8080/api/v1/
//   2) gradle.properties（入库的出厂默认值，给别人的仓库用）
//   3) 兜底 http://127.0.0.1:8080/api/v1/
//
//   末尾漏写 "/" 会自动补上；然后注入 BuildConfig.API_BASE_URL，
//   由 core/config/AppConfig.kt 读取，最终交给 Retrofit 与 WebSocket。
// ---------------------------------------------------------------------------
val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { stream -> localProperties.load(stream) }
}

/** 本机私有值优先，其次是 CI 环境变量，再其次是入库的 gradle.properties，最后交给调用方兜底。 */
val localApiBaseUrl: String? = localProperties.getProperty("conest.apiBaseUrl")?.takeIf { it.isNotBlank() }
val localMockApi: String? = localProperties.getProperty("conest.mockApi")?.takeIf { it.isNotBlank() }

/**
 * CI（GitHub Actions）用环境变量注入后端地址：仓库变量 `CONEST_API_BASE_URL`。
 *
 * 优先级比 `local.properties` 低（本机开发永远以本机为准），但比 `gradle.properties` 高，
 * 这样流水线打出来的 APK 不会连到出厂默认的 `127.0.0.1`。
 */
val envApiBaseUrl: String? = System.getenv("CONEST_API_BASE_URL")?.takeIf { it.isNotBlank() }

/** 真实后端基地址（唯一真相）：末尾补 "/"，Mock 模式下不生效。 */
val apiBaseUrl: String =
    (localApiBaseUrl
        ?: envApiBaseUrl
        ?: providers.gradleProperty("conest.apiBaseUrl").orNull
        ?: "http://127.0.0.1:8080/api/v1/")
        .trim()
        .let { if (it.endsWith("/")) it else "$it/" }

/** 是否走本地 Mock（默认 false：连自建服务端）。 */
val mockApi: Boolean =
    (localMockApi ?: providers.gradleProperty("conest.mockApi").orNull ?: "false").toBoolean()

/**
 * 正式签名（可选）：`local.properties` / 环境变量二选一。
 *
 *   conest.keystore=release.jks
 *   conest.keystore.password=…
 *   conest.key.alias=conest
 *   conest.key.password=…
 *
 * 没配就没有 `release` 签名配置，release 构建自动回退到 debug 签名（仍然能装）。
 */
val keystorePath: String? = (
    localProperties.getProperty("conest.keystore")
        ?: System.getenv("CONEST_KEYSTORE_FILE")
    )?.takeIf { it.isNotBlank() }

android {
    namespace = "com.kernixdev.conest"

    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.kernixdev.conest"
        minSdk = 26
        targetSdk = 37
        // P18：1.1.0 = 多语言 + 设置页 + 更新通道（客户端更新弹窗 / 后台发布）
        versionCode = 2
        versionName = "1.1.0"

        buildConfigField("boolean", "MOCK_API", mockApi.toString())
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
    }

    buildTypes {
        debug {
            // 默认使用 debug 签名，可直接构建并安装 Debug APK
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            /**
             * 签名（P18）：
             * - 本机 / CI 配了 keystore（`local.properties` 的 `conest.keystore.*` 或环境变量
             *   `CONEST_KEYSTORE_FILE` 等）→ 用正式签名；
             * - 没配 → 回退到 debug 签名，保证 `assembleRelease` 也能产出一个**能装**的 APK。
             *   GitHub Actions 的「构建最新 APK」就是走这条路径，产物在 Release 附件里。
             */
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = rootProject.file(keystorePath)
                storePassword = localProperties.getProperty("conest.keystore.password")
                    ?: System.getenv("CONEST_KEYSTORE_PASSWORD")
                keyAlias = localProperties.getProperty("conest.key.alias")
                    ?: System.getenv("CONEST_KEY_ALIAS")
                keyPassword = localProperties.getProperty("conest.key.password")
                    ?: System.getenv("CONEST_KEY_PASSWORD")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)

    implementation(libs.miuix.ui)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.icons)

    // 网络头像（P11）：Coil 3 + OkHttp 网络层；本地 file:// 头像仍走 BitmapFactory
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // token 持久化：官方 DataStore（协程/Flow 原生，替代 SharedPreferences；P1 登录态需要）
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.retrofit)
    implementation(libs.okhttp)
    // 日志拦截器在 NetworkModule 里按 BuildConfig.DEBUG 开关，所以放主源集
    implementation(libs.okhttp.logging)

    debugImplementation(libs.androidx.compose.ui.tooling)

    // 纯 JVM 单元测试：版本链 canonical/hash、金额「元↔分」、学期区间校验
    testImplementation(libs.junit)
}
