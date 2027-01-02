// What every Java module of Stepney has in common: the JDK, the checks that fail the build, and the test tools.

import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    java
    jacoco
    id("com.diffplug.spotless")
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
}

group = "io.github.airajena.stepney"
version = "0.1.0-SNAPSHOT"

// Precompiled scripts have no generated "libs", so the catalog is read by name.
val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun library(alias: String) = libs.findLibrary(alias).orElseThrow()

fun version(alias: String): String = libs.findVersion(alias).orElseThrow().requiredVersion

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    errorprone(library("errorprone-core"))
    errorprone(library("nullaway"))
    compileOnly(library("jspecify"))
    testCompileOnly(library("jspecify"))

    testImplementation(platform(library("junit-bom")))
    testImplementation(library("junit-jupiter"))
    testImplementation(library("jqwik"))
    testImplementation(library("assertj"))
    testRuntimeOnly(library("junit-platform-launcher"))
}

nullaway {
    onlyNullMarked = true
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
    options.errorprone {
        nullaway {
            severity = CheckSeverity.ERROR
        }
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    // The same sources give the same bytes.
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
    finalizedBy(tasks.named("jacocoTestReport"))
}

jacoco {
    toolVersion = version("jacoco")
}

tasks.named<JacocoReport>("jacocoTestReport") {
    reports {
        xml.required = true
        html.required = true
    }
}

spotless {
    java {
        // Not the generated code in build/.
        target("src/*/java/**/*.java")
        palantirJavaFormat(version("palantirJavaFormat"))
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        trimTrailingWhitespace()
        endWithNewline()
    }
}
