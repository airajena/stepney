import org.gradle.api.tasks.testing.Test

/** For tests with deadlines: they wait for everything that keeps all processors busy for a long time. */
fun Test.runAfterHeavyWork() {
    mustRunAfter(
        ":stepney-backup:pitest", ":stepney-main:pitest", ":stepney-permit:pitest", ":stepney-referee:pitest",
        ":stepney-router:pitest", ":stepney-sim:test",
    )
}
