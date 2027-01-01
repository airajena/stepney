// What every service has in common. A service may use only the shared modules, never the code of another service.
// Above all, the two banks must not fail for the same reason (NFR-10).

import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    id("stepney.rules-conventions")
}

pitest {
    // stepney-main keeps its rules in io.github.airajena.stepney.main.rules, and so on.
    targetClasses = listOf("io.github.airajena.stepney.${project.name.removePrefix("stepney-")}.rules.*")
    // Until every service has its rules.
    failWhenNoMutations = false
}

dependencies {
    "implementation"(project(":stepney-permit"))
    "testImplementation"(testFixtures(project(":stepney-permit")))
}

val checkModuleBoundaries = tasks.register<CheckModuleBoundaries>("checkModuleBoundaries") {
    description = "Fails if this service uses the code of another service, directly or through a library"
    service = path.substringBeforeLast(":")
    allowed = setOf(":stepney-contract", ":stepney-permit")
    for (classpath in listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath")) {
        used.addAll(configurations.named(classpath).flatMap(::projectsIn))
    }
}

fun projectsIn(classpath: Configuration): Provider<Set<String>> =
    classpath.incoming.artifacts.resolvedArtifacts.map { artifacts ->
        artifacts.map { it.id.componentIdentifier }
            .filterIsInstance<ProjectComponentIdentifier>()
            .map { it.projectPath }
            .toSet()
    }

// Before compiling, so that the message about the boundary comes before any other.
tasks.withType<JavaCompile>().configureEach {
    dependsOn(checkModuleBoundaries)
}
