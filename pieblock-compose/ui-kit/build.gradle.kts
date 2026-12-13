plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    // Material Color Utilities (JVM)：从壁纸/自定义种子生成 M3/M3E 色板。
    implementation("com.materialkolor:material-color-utilities-jvm:6.1.0")
    testImplementation(kotlin("test"))
}
