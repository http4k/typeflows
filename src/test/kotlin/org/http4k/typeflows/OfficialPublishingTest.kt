package org.http4k.typeflows

import com.natpryce.hamkrest.assertion.assertThat
import com.natpryce.hamkrest.containsSubstring
import com.natpryce.hamkrest.equalTo
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.writeText

class OfficialPublishingTest {

    @ParameterizedTest
    @ValueSource(strings = ["http4kLts", "mavenCentral"])
    fun `publishes an official release version to an official repository`(repository: String, @TempDir dir: Path) {
        projectIn(dir, "6.55.0.0", repository).gradle("publishAllPublicationsTo${repository.capitalized()}Repository").build()

        assertThat(dir.publishedTo(repository, "6.55.0.0"), equalTo(true))
    }

    @ParameterizedTest
    @ValueSource(strings = ["6.55.0.0", "6.70.0.0-ee", "6.12.0.0-lts"])
    fun `refuses to publish an official release version to any other repository`(version: String, @TempDir dir: Path) {
        val result = projectIn(dir, version, "Axlotl").gradle("publishAllPublicationsToAxlotlRepository").buildAndFail()

        assertThat(
            result.output,
            containsSubstring(
                "Publishing official http4k release version $version is restricted to official http4k repositories [http4kLts, mavenCentral]. " +
                    "To publish to 'Axlotl', please use your own version scheme, for example $version-yourorg.1."
            )
        )
        assertThat(dir.publishedTo("Axlotl", version), equalTo(false))
    }

    @ParameterizedTest
    @ValueSource(strings = ["6.55.0.0-acme.1", "6.55.0.0-SNAPSHOT", "1.0", "LOCAL"])
    fun `publishes any other version to any repository`(version: String, @TempDir dir: Path) {
        projectIn(dir, version, "Axlotl").gradle("publishAllPublicationsToAxlotlRepository").build()

        assertThat(dir.publishedTo("Axlotl", version), equalTo(true))
    }

    @Test
    fun `publishes an official release version to maven local`(@TempDir dir: Path) {
        projectIn(dir, "6.55.0.0", "Axlotl").gradle("publishToMavenLocal", "-Dmaven.repo.local=${dir.resolve("m2")}").build()

        assertThat(dir.resolve("m2/org/example/example/6.55.0.0/example-6.55.0.0.jar").exists(), equalTo(true))
    }

    @Test
    fun `applies the same rule when the configuration cache is reused`(@TempDir dir: Path) {
        val project = projectIn(dir, "6.55.0.0", "http4kLts", "Axlotl")

        repeat(2) {
            project.gradle("publishAllPublicationsToHttp4kLtsRepository", "--configuration-cache").build()
            project.gradle("publishAllPublicationsToAxlotlRepository", "--configuration-cache").buildAndFail()
        }

        assertThat(dir.publishedTo("http4kLts", "6.55.0.0"), equalTo(true))
        assertThat(dir.publishedTo("Axlotl", "6.55.0.0"), equalTo(false))
    }

    // a snapshot's jar carries a timestamp in its name, so look for any jar of the version
    private fun Path.publishedTo(repository: String, version: String) =
        resolve("build/$repository/org/example/example/$version").toFile().listFiles().orEmpty().any { it.name.endsWith(".jar") }

    private fun String.capitalized() = replaceFirstChar { it.uppercase() }

    private fun projectIn(dir: Path, version: String, vararg repositories: String): Path {
        dir.resolve("settings.gradle.kts").writeText("""rootProject.name = "example"""")
        dir.resolve("src/main/java/example").toFile().mkdirs()
        dir.resolve("src/main/java/example/Example.java").writeText("package example; public class Example {}")
        dir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                `java-library`
                `maven-publish`
                id("org.http4k.build")
            }
            group = "org.example"
            version = "$version"
            publishing {
                publications { create<MavenPublication>("maven") { from(components["java"]) } }
                repositories {
                    ${repositories.joinToString("\n") { """maven { name = "$it"; url = uri(layout.buildDirectory.dir("$it")) }""" }}
                }
            }
            """.trimIndent()
        )
        return dir
    }

    private fun Path.gradle(vararg args: String) = GradleRunner.create()
        .withProjectDir(toFile())
        .withPluginClasspath()
        .withEnvironment(System.getenv() - "GITHUB_ACTIONS")
        .withArguments(*args)
}
