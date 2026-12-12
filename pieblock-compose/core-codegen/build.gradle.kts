plugins {
    kotlin("jvm")
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-expression"))
    testImplementation(kotlin("test"))
}
