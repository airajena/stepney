// The main bank: accounts, payments and the official ledger.

plugins {
    id("stepney.boot-conventions")
}

dependencies {
    implementation(libs.flyway.postgresql)
    implementation(libs.spring.boot.flyway)
    implementation(libs.spring.boot.jdbc)
    runtimeOnly(libs.postgresql)
}
