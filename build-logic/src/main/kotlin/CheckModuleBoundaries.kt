import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "It only compares two small sets")
abstract class CheckModuleBoundaries : DefaultTask() {

    @get:Input
    abstract val service: Property<String>

    @get:Input
    abstract val allowed: SetProperty<String>

    @get:Input
    abstract val used: SetProperty<String>

    @TaskAction
    fun check() {
        val forbidden = used.get() - allowed.get() - service.get()
        if (forbidden.isNotEmpty()) {
            throw GradleException("${service.get()} must not use ${forbidden.sorted().joinToString()} (NFR-10)")
        }
    }
}
