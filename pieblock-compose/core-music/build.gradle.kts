plugins {
    kotlin("jvm")
}

dependencies {
    implementation(project(":core-model"))
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}
