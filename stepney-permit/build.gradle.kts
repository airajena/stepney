// Shared by all services: who may answer, until when, and how wrong the backup may be.

plugins {
    id("stepney.rules-conventions")
    `java-test-fixtures`
}

dependencies {
    testFixturesApi(libs.archunit)
    testFixturesCompileOnly(libs.jspecify)
}

pitest {
    targetClasses = listOf("io.github.airajena.stepney.permit.*")
}
