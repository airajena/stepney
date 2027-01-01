// The backup bank: answers payments while the main bank cannot.

plugins {
    id("stepney.service-conventions")
}

dependencies {
    implementation(project(":stepney-permit"))
}
