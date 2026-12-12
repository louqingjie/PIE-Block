plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

dependencies {
    implementation(project(":ui-kit"))
    implementation(project(":core-model"))
    implementation(project(":core-expression"))
    implementation(project(":core-music"))
    implementation(project(":core-codegen"))
    implementation(project(":core-validation"))
    implementation(project(":core-proposal"))
    implementation(project(":toolchain"))
    implementation(project(":hid"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        mainClass = "asia.pieblock.app.MainKt"
        nativeDistributions {
            packageName = "pieblock"
            packageVersion = "0.1.0"
        }
    }
}
