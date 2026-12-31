pluginManagement {
    repositories {
        google()
        mavenLocal()
        mavenCentral()
        maven("https://reposilite.astrainteractive.ru/releases") {
            content { includeGroupAndSubgroups("ru.astrainteractive") }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenLocal()
        mavenCentral()
        maven("https://reposilite.astrainteractive.ru/releases") {
            content { includeGroupAndSubgroups("ru.astrainteractive") }
        }
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

// Project info
rootProject.name = "MiKro"

// Subprojects
include(":mikro-core")
include(":mikro-platform")
include(":mikro-validation")
include(":mikro-locale")
include(":mikro-extensions")
