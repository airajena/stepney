// The rules of all services together, on a simulated clock: crashes, freezes, late messages, and the answer key.

plugins {
    id("stepney.java-conventions")
}

dependencies {
    implementation(project(":stepney-backup"))
    implementation(project(":stepney-contract"))
    implementation(project(":stepney-main"))
    implementation(project(":stepney-permit"))
    implementation(project(":stepney-referee"))
    testImplementation(libs.archunit)
}

tasks.register<JavaExec>("simulate") {
    group = "application"
    description = "Checks the guarantees: --args=\"--seed 42\" for one run, --args=\"--seeds 100000\" for many"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "io.github.airajena.stepney.sim.Simulate"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

tasks.register<JavaExec>("compare") {
    group = "application"
    description = "Experiment E1: compares Stepney with three simpler backups"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "io.github.airajena.stepney.sim.Compare"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

tasks.register<JavaExec>("network") {
    group = "application"
    description = "Sends payments to running routers: --args=\"127.0.0.1:7001 50\""
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "io.github.airajena.stepney.sim.live.RunNetwork"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

tasks.register<JavaExec>("mistakes") {
    group = "verification"
    description = "Counts how many of 1,000 random runs notice each planted mistake"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "io.github.airajena.stepney.sim.CountMistakes"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

tasks.withType<JavaExec>().configureEach {
    // Otherwise a Windows console shows a question mark for ₹.
    jvmArgs("-Dstdout.encoding=UTF-8")
}

tasks.test {
    // Twelve threads that count the same lines make the runs four times slower, and this is not product code.
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
}
