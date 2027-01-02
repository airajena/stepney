// Shared by all services: who may answer, until when, and how wrong the backup may be. And the record in etcd.

plugins {
    id("stepney.rules-conventions")
    `java-test-fixtures`
}

dependencies {
    implementation(project(":stepney-contract"))
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.jackson.databind)
    implementation(libs.micrometer.core)
    implementation(libs.slf4j.api)

    testFixturesApi(libs.archunit)
    testFixturesApi(platform(libs.junit.bom))
    testFixturesApi(libs.junit.jupiter)
    testFixturesApi(libs.testcontainers)
    testFixturesCompileOnly(libs.jspecify)
}

pitest {
    targetClasses = listOf("io.github.airajena.stepney.permit.*")
    // Needs a real etcd, and this is not a place for rules.
    excludedClasses = listOf("io.github.airajena.stepney.permit.etcd.*")
    excludedTestClasses = listOf("io.github.airajena.stepney.permit.etcd.*")
}

tasks.test {
    usesDocker()
}
