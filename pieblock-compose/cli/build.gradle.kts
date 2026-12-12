plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-codegen"))
    implementation(project(":core-validation"))
    implementation(project(":core-proposal"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("asia.pieblock.cli.MainKt")
}
