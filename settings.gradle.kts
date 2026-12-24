pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "Yomika"
include(":app")
include(":ui-kit")
include(":core-reader-model")
include(":yomika-lib")
include(":yomika-data")
include(":translator")
include(":core-log")
include(":image-loader")
include(":feature-tts")
include(":feature-reader")

include(":manga-vision")
include(":manga-engine")
include(":manga-translate")
