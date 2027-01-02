// Tests of the whole system: real services, real etcd, and a payment network that never slows down.

plugins {
    id("stepney.java-conventions")
}

dependencies {
    testImplementation(project(":stepney-contract"))
    testImplementation(project(":stepney-permit"))
    testImplementation(project(":stepney-referee"))
    testImplementation(project(":stepney-router"))
    testImplementation(project(":stepney-sim"))
    testImplementation(testFixtures(project(":stepney-permit")))
    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(libs.spring.boot.actuator)
    testImplementation(libs.spring.boot.webmvc)
}

tasks.test {
    // These measure time. Nothing else may run beside them.
    runAfterHeavyWork()
    mustRunAfter(":stepney-permit:test", ":stepney-referee:test", ":stepney-router:test")
    testLogging { showStandardStreams = true }
}
