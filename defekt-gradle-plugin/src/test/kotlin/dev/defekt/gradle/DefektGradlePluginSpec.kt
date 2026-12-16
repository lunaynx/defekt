package dev.defekt.gradle

import dev.defekt.gradle.internal.BuildConfig
import org.assertj.core.api.Assertions.assertThat
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DefektGradlePluginSpec {

    private fun createKotlinJvmProject(
        tempDir: Path,
        gradleProperties: Map<String, String> = emptyMap(),
    ): Project {
        if (gradleProperties.isNotEmpty()) {
            tempDir.resolve("gradle.properties").toFile().writeText(
                gradleProperties.entries.joinToString("\n") { (key, value) -> "$key=$value" }
            )
        }
        val project = ProjectBuilder.builder()
            .withProjectDir(tempDir.toFile())
            .build()
        project.pluginManager.apply("org.jetbrains.kotlin.jvm")
        project.pluginManager.apply("dev.defekt")
        return project
    }

    @Test
    fun `exposes expected compiler plugin id and artifact coordinates`() {
        val plugin = DefektGradlePlugin()
        assertThat(plugin.getCompilerPluginId()).isEqualTo("dev.defekt")

        val artifact = plugin.getPluginArtifact()
        assertThat(artifact.groupId).isEqualTo("dev.defekt")
        assertThat(artifact.artifactId).isEqualTo("defekt-compiler-plugin")
        assertThat(artifact.version).isEqualTo(BuildConfig.DEFEKT_VERSION)
    }

    @Test
    fun `registers extension with defaults and tasks`(@TempDir tempDir: Path) {
        val project = createKotlinJvmProject(tempDir)
        val extension = project.extensions.getByType(DefektExtension::class.java)

        assertThat(extension.enabled.get()).isTrue()
        assertThat(extension.buildUponDefaultConfig.get()).isTrue()
        assertThat(extension.allRules.get()).isFalse()
        assertThat(extension.allErrors.get()).isFalse()
        assertThat(extension.ignoreFailures.get()).isFalse()
        assertThat(extension.debug.get()).isFalse()
        assertThat(extension.basePath.get().asFile).isEqualTo(tempDir.toFile())
        assertThat(extension.baseline.isPresent).isFalse()
        assertThat(extension.sarifReport.isPresent).isFalse()

        assertThat(project.tasks.findByName("defektBaseline")).isInstanceOf(DefektCreateBaselineTask::class.java)
        assertThat(project.tasks.findByName("defektGenerateConfig")).isInstanceOf(DefektGenerateConfigTask::class.java)
        assertThat(project.tasks.findByName("defektSarifReport")).isInstanceOf(DefektSarifReportTask::class.java)
    }

    @Test
    fun `honors defekt ignoreFailures gradle property`(@TempDir tempDir: Path) {
        val project = createKotlinJvmProject(tempDir, mapOf("defekt.ignoreFailures" to "true"))
        val extension = project.extensions.getByType(DefektExtension::class.java)
        assertThat(extension.ignoreFailures.get()).isTrue()
    }

    @Test
    fun `overrides explicit ignoreFailures false when gradle property is true`(@TempDir tempDir: Path) {
        val project = createKotlinJvmProject(tempDir, mapOf("defekt.ignoreFailures" to "true"))
        val plugin = project.plugins.getPlugin(DefektGradlePlugin::class.java)
        val extension = project.extensions.getByType(DefektExtension::class.java)
        extension.ignoreFailures.set(false)

        val kotlin = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
        val mainCompilation = kotlin.target.compilations.getByName("main")
        val options = plugin.applyToCompilation(mainCompilation).get()
        val byKey = options.groupBy({ it.key }, { it.value })

        assertThat(byKey["ignoreFailures"]).containsExactly("true")
    }

    @Test
    fun `wires defektPlugins into compiler plugin classpaths`(@TempDir tempDir: Path) {
        val project = createKotlinJvmProject(tempDir)
        val nativeClasspath = project.configurations.getByName("kotlinNativeCompilerPluginClasspath")
        val defektPlugins = project.configurations.getByName("defektPlugins")

        assertThat(defektPlugins.isCanBeResolved).isFalse()
        assertThat(defektPlugins.isCanBeConsumed).isFalse()

        val mainPluginClasspath = project.configurations.getByName("kotlinCompilerPluginClasspathMain")
        val testPluginClasspath = project.configurations.getByName("kotlinCompilerPluginClasspathTest")

        assertThat(mainPluginClasspath.extendsFrom).contains(defektPlugins)
        assertThat(testPluginClasspath.extendsFrom).contains(defektPlugins)
        assertThat(nativeClasspath.extendsFrom).contains(defektPlugins)
    }

    @Test
    fun `honors enabled flag and emits exact SubpluginOptions for compilation`(@TempDir tempDir: Path) {
        val project = createKotlinJvmProject(tempDir)
        val plugin = project.plugins.getPlugin(DefektGradlePlugin::class.java)
        val extension = project.extensions.getByType(DefektExtension::class.java)

        val configA = tempDir.resolve("config/a.yml").toFile()
        val configB = tempDir.resolve("config/b.yml").toFile()
        val baselineFile = tempDir.resolve("config/baseline.xml").toFile()

        extension.config.from(configB, configA)
        extension.buildUponDefaultConfig.set(false)
        extension.allRules.set(true)
        extension.baseline.set(baselineFile)
        extension.error("MagicNumber", "bugs")
        extension.warning("MaxLineLength")
        extension.info("TodoComment")
        extension.disable("WildcardImport")
        extension.allErrors.set(true)
        extension.ignoreFailures.set(true)
        extension.debug.set(true)

        val kotlin = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
        val mainCompilation = kotlin.target.compilations.getByName("main")

        assertThat(plugin.isApplicable(mainCompilation)).isTrue()

        val options = plugin.applyToCompilation(mainCompilation).get()
        val byKey = options.groupBy({ it.key }, { it.value })

        assertThat(byKey["enabled"]).containsExactly("true")
        assertThat(byKey["config"]).containsExactly(configA.absolutePath, configB.absolutePath)
        assertThat(byKey["buildUponDefaultConfig"]).containsExactly("false")
        assertThat(byKey["allRules"]).containsExactly("true")
        assertThat(byKey["baseline"]).containsExactly(baselineFile.absolutePath)
        assertThat(byKey["findingsDir"]).containsExactly(
            tempDir.resolve("build/defekt/jvm/main/findings").toFile().absolutePath
        )
        assertThat(byKey["basePath"]).containsExactly(tempDir.toFile().absolutePath)
        assertThat(byKey["error"]).containsExactly("MagicNumber", "bugs")
        assertThat(byKey["warning"]).containsExactly("MaxLineLength")
        assertThat(byKey["info"]).containsExactly("TodoComment")
        assertThat(byKey["disable"]).containsExactly("WildcardImport")
        assertThat(byKey["allErrors"]).containsExactly("true")
        assertThat(byKey["ignoreFailures"]).containsExactly("true")
        assertThat(byKey["debug"]).containsExactly("true")

        val baselineTask = project.tasks.named("defektBaseline", DefektCreateBaselineTask::class.java).get()
        assertThat(baselineTask.findingsDirs.files)
            .contains(tempDir.resolve("build/defekt/jvm/main/findings").toFile())

        val sarifTask = project.tasks.named("defektSarifReport", DefektSarifReportTask::class.java).get()
        assertThat(sarifTask.findingsDirs.files)
            .contains(tempDir.resolve("build/defekt/jvm/main/findings").toFile())

        extension.enabled.set(false)
        assertThat(plugin.isApplicable(mainCompilation)).isFalse()
    }
}
