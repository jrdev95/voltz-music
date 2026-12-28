pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "VoltzMusic"

include(
    ":app-android",
    ":core:domain",
    ":core:data",
    ":core:dsp",
    ":platform:audio-android",
    ":platform:library-android",
    ":design-system",
    ":features",
)
include(":lab-soloist")
