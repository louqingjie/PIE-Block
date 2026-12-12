import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "asia.pieblock"
version = "0.1.0"

dependencies {
    implementation(compose.desktop.currentOs)
    // 显式锁定 Material3 版本：CMP 的 compose.material3 快捷别名并不指向
    // 1.13.0（会解析到 1.9.0），而 M3E 的 stable 组件在 Material3 1.13.0
    // （基于 Jetpack Material3 1.5.0）里才可用。
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    // Material Icons 从 Compose 1.8 起冻结在 1.7.x，仍可用官方矢量图标。
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

compose.desktop {
    application {
        mainClass = "asia.pieblock.demo.MainKt"
        jvmArgs += listOf("-Dapple.awt.application.appearance=system")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "pieblock-m3e-demo"
            packageVersion = "1.0.0"
            description = "PIE-Block Material 3 Expressive UI 设计验证 Demo"
        }
    }
}
