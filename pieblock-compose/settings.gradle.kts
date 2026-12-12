pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "pieblock-compose"

include(
    "core-model",
    "core-expression",
    "core-music",
    "core-codegen",
    "core-validation",
    "core-proposal",
    "toolchain",
    "hid",
    "ui-kit",
    "app",
    "cli",
)
