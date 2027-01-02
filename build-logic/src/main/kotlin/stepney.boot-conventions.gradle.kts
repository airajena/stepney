// A service that runs as a program of its own.

plugins {
    id("stepney.service-conventions")
    id("org.springframework.boot")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun library(alias: String) = libs.findLibrary(alias).orElseThrow()

dependencies {
    "implementation"(project(":stepney-contract"))
    "implementation"(platform(library("spring-boot-bom")))
    "implementation"(library("spring-boot-actuator"))
    "implementation"(library("spring-boot-webmvc"))
    "runtimeOnly"(library("micrometer-prometheus"))

    "testImplementation"(library("spring-boot-test"))
    "testImplementation"(library("testcontainers"))
}

tasks.named<Test>("test") {
    usesDocker()
    // Most of the time goes into starting Spring on a cold JVM, so compile quickly instead of well.
    jvmArgs("-XX:TieredStopAtLevel=1")
    // Like the banks themselves, see MainApplication.
    systemProperty("user.timezone", "UTC")
}
