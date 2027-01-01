// The main bank: accounts, payments and the official ledger.

plugins {
    id("stepney.service-conventions")
}

dependencies {
    implementation(project(":stepney-permit"))
}
