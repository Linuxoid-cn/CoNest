// 服务端：纯 Kotlin/JVM，暂用 JDK 自带 HttpServer（零三方依赖，离线可构建）。
// 契约见 docs/api.md；共享规则来自 :shared（版本链哈希、金额与分摊规则）。
// 插件版本由根构建统一提供，这里只声明 id。
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

application {
    mainClass.set("com.kernixdev.conest.server.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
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

sourceSets {
    main {
        resources {
            // 学校名单复用客户端的 assets（25 862 + 3 308 条），避免仓库里存两份
            srcDir(rootProject.file("app/src/main/assets"))
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
