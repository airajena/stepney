pluginManagement {
    includeBuild("build-logic")
}

plugins {
    // Downloads the JDK that the build asks for, if the machine does not have it.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "stepney"

include(
    "stepney-backup",
    "stepney-contract",
    "stepney-main",
    "stepney-permit",
    "stepney-referee",
    "stepney-router",
    "stepney-sim",
    "stepney-system",
)
