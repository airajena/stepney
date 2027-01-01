// For modules with rules: small, planted changes to the rules must be noticed by the tests (NFR-12).

plugins {
    id("stepney.java-conventions")
    id("info.solidsoft.pitest")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun version(alias: String): String = libs.findVersion(alias).orElseThrow().requiredVersion

pitest {
    pitestVersion = version("pitest")
    junit5PluginVersion = version("pitestJunit")
    mutators = listOf("STRONGER")
    mutationThreshold = 85
    threads = 2
    outputFormats = listOf("HTML", "XML")
    timestampedReports = false
}

tasks.named("check") {
    dependsOn(tasks.named("pitest"))
}
