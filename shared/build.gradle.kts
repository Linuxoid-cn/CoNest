// 共享模块：纯 Kotlin 契约与规则（不含 Android 依赖），客户端与服务端共用。
// 插件版本由根构建（app 的 Kotlin/AGP）统一提供，这里只声明 id，避免版本冲突。
plugins {
    kotlin("jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.junit)
}
