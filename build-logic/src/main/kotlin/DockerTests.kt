import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.testing.Test

/** Something that only one task can have at a time. */
abstract class OneAtATime : BuildService<BuildServiceParameters.None>

/**
 * For tests with real servers in Docker. Calls to them have deadlines, so these tests wait for everything that keeps all
 * processors busy. And they wait for each other, because Docker often has little memory.
 */
fun Test.usesDocker() {
    mustRunAfter(
        ":stepney-backup:pitest", ":stepney-main:pitest", ":stepney-permit:pitest", ":stepney-referee:pitest",
        ":stepney-router:pitest", ":stepney-sim:test",
    )
    usesService(
        project.gradle.sharedServices.registerIfAbsent("docker", OneAtATime::class.java) {
            maxParallelUsages.set(1)
        },
    )
}
