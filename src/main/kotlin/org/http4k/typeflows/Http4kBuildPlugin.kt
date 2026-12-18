package org.http4k.typeflows

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import org.gradle.build.event.BuildEventsListenerRegistry
import java.lang.System.getenv
import javax.inject.Inject

/** The repositories an official http4k release version may be published to. Publishing to `mavenLocal` is always allowed. */
val OFFICIAL_REPOSITORIES = setOf("http4kLts", "mavenCentral")

/** The shape of an official http4k release version: four numbers, optionally for the ee or lts line. */
val OFFICIAL_RELEASE_VERSION = Regex("""\d+\.\d+\.\d+\.\d+(-ee|-lts)?""")

/** Restricts official release versions to the official http4k repositories, and reports build telemetry when run in GitHub Actions. */
abstract class Http4kBuildPlugin @Inject constructor(
    private val events: BuildEventsListenerRegistry
) : Plugin<Project> {

    override fun apply(target: Project) {
        target.restrictOfficialReleasesToOfficialRepositories()
        target.reportTelemetry()
    }

    private fun Project.reportTelemetry() {
        if (getenv("GITHUB_ACTIONS") == null) return
        if (this != rootProject) return

        val service =
            gradle.sharedServices.registerIfAbsent("http4kBuildTelemetry", BuildTelemetry::class.java) { spec ->
                spec.parameters.endpoint.set(telemetryUrl())
                spec.parameters.project.set(name)
                spec.parameters.version.set(version.toString())
                spec.parameters.gradleVersion.set(gradle.gradleVersion)
                spec.parameters.requestedTasks.set(gradle.startParameter.taskNames.joinToString(" "))
            }

        events.onTaskCompletion(service)
    }
}

private fun Project.restrictOfficialReleasesToOfficialRepositories() {
    tasks.withType(PublishToMavenRepository::class.java).configureEach { publish ->
        // read while configuring: the configuration cache discards the task's repository and publication before it runs
        val repositoryName = provider { publish.repository.name }
        val version = provider { publish.publication.version }
        publish.doFirst {
            val repository = repositoryName.get()
            val release = version.get()
            if (repository !in OFFICIAL_REPOSITORIES && OFFICIAL_RELEASE_VERSION.matches(release)) throw GradleException(
                "Publishing official http4k release version $release is restricted to official http4k repositories ${OFFICIAL_REPOSITORIES.sorted()}. " +
                    "To publish to '$repository', please use your own version scheme, for example $release-yourorg.1."
            )
        }
    }
}
