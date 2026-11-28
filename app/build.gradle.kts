plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// ---------------------------------------------------------------------------
// 接口层开关：只改这里（或 gradle.properties 里的 conest.* 属性），不改代码。
//   conest.mockApi    = true  → 走本地 Mock 数据源（默认，离线可跑）
//   conest.mockApi    = false → 走真实后端（此时 conest.apiBaseUrl 必须可用）
//   conest.apiBaseUrl = 真实后端网关地址，必须以 "/" 结尾
// ---------------------------------------------------------------------------
val mockApi: Boolean = (providers.gradleProperty("conest.mockApi").orNull ?: "true").toBoolean()
val apiBaseUrl: String = providers.gradleProperty("conest.apiBaseUrl").orNull
    ?: "https://api.example.com/api/v1/"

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
