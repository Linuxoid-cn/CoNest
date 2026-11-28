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

/** 本机私有值优先，其次是入库的 gradle.properties，最后交给调用方兜底。 */
val localApiBaseUrl: String? = localProperties.getProperty("conest.apiBaseUrl")?.takeIf { it.isNotBlank() }
val localMockApi: String? = localProperties.getProperty("conest.mockApi")?.takeIf { it.isNotBlank() }

/** 真实后端基地址（唯一真相）：末尾补 "/"，Mock 模式下不生效。 */
val apiBaseUrl: String =
    (localApiBaseUrl ?: providers.gradleProperty("conest.apiBaseUrl").orNull ?: "http://127.0.0.1:8080/api/v1/")
        .trim()
        .let { if (it.endsWith("/")) it else "$it/" }

/** 是否走本地 Mock（默认 false：连自建服务端）。 */
val mockApi: Boolean =
    (localMockApi ?: providers.gradleProperty("conest.mockApi").orNull ?: "false").toBoolean()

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
        versionCode = 1
        versionName = "1.0.0"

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
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
