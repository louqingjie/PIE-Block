plugins {
    kotlin("jvm")
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-expression"))
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}
