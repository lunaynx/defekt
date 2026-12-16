package dev.defekt.gradle

import dev.defekt.gradle.internal.BuildConfig
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.PathSensitivity
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

/**
 * Gradle plugin that registers the defekt Kotlin 2.5.0 compiler plugin across all Kotlin targets
 * (JVM, Android, Multiplatform, JS, Wasm, and Native) along with baseline, config, and SARIF tasks.
 */
class DefektGradlePlugin : KotlinCompilerPluginSupportPlugin {

    override fun apply(target: Project) {
        val extension = target.extensions.create(EXTENSION_NAME, DefektExtension::class.java)
        extension.enabled.convention(true)
        extension.buildUponDefaultConfig.convention(true)
        extension.allRules.convention(false)
        extension.allErrors.convention(false)
        extension.ignoreFailures.convention(
            target.providers.gradleProperty(IGNORE_FAILURES_PROPERTY)
                .map { it.toBoolean() }
                .orElse(false)
        )
        extension.debug.convention(false)
        extension.basePath.convention(target.layout.projectDirectory)

        val defektPlugins = target.configurations.dependencyScope(DEFEKT_PLUGINS_CONFIGURATION)
        target.configurations.configureEach { configuration ->
            if (isCompilerPluginClasspathConfiguration(configuration.name)) {
                val _ = configuration.extendsFrom(defektPlugins.get())
            }
        }

        val _ = target.tasks.register(BASELINE_TASK_NAME, DefektCreateBaselineTask::class.java) { task ->
            task.group = VERIFICATION_GROUP
            task.description = "Generates or updates the defekt XML baseline from compiler findings."
            task.baselineFile.convention(
                extension.baseline.orElse(target.layout.projectDirectory.file(DEFAULT_BASELINE_PATH))
            )
        }

        val _ = target.tasks.register(GENERATE_CONFIG_TASK_NAME, DefektGenerateConfigTask::class.java) { task ->
            task.group = VERIFICATION_GROUP
            task.description = "Generates a default defekt YAML configuration file."
            task.configFile.convention(target.layout.projectDirectory.file(DEFAULT_CONFIG_PATH))
        }

        val _ = target.tasks.register(SARIF_REPORT_TASK_NAME, DefektSarifReportTask::class.java) { task ->
            task.group = VERIFICATION_GROUP
            task.description = "Generates a SARIF 2.1.0 report from compiler findings."
            task.outputFile.convention(
                extension.sarifReport.orElse(target.layout.buildDirectory.file(DEFAULT_SARIF_REPORT_PATH))
            )
        }
    }

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean {
        val extension = kotlinCompilation.target.project.extensions.findByType(DefektExtension::class.java)
        return extension?.enabled?.get() ?: true
    }

    override fun getCompilerPluginId(): String = COMPILER_PLUGIN_ID

    override fun getPluginArtifact(): SubpluginArtifact =
        SubpluginArtifact(
            groupId = DEFEKT_GROUP_ID,
            artifactId = COMPILER_PLUGIN_ARTIFACT_ID,
            version = BuildConfig.DEFEKT_VERSION,
        )

    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        val extension = project.extensions.getByType(DefektExtension::class.java)
        val targetName = kotlinCompilation.target.name.ifBlank { kotlinCompilation.platformType.name }
        val findingsDir = project.layout.buildDirectory.dir(
            "defekt/$targetName/${kotlinCompilation.compilationName}/findings"
        )

        val ignoreFailuresProperty = project.providers.gradleProperty(IGNORE_FAILURES_PROPERTY)
            .map { it.toBoolean() }
            .orElse(false)
        val effectiveIgnoreFailures = extension.ignoreFailures.zip(ignoreFailuresProperty) { ext, prop ->
            ext || prop
        }

        val baselineInputFiles = extension.baseline.map { file ->
            if (file.asFile.exists()) listOf(file.asFile) else emptyList()
        }.orElse(emptyList())

        kotlinCompilation.compileTaskProvider.configure { compileTask ->
            val _ = compileTask.inputs.files(extension.config)
                .withPropertyName("defektConfig")
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .optional()
            val _ = compileTask.inputs.files(baselineInputFiles)
                .withPropertyName("defektBaseline")
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .optional()
            val _ = compileTask.inputs.property("defektEnabled", extension.enabled)
            val _ = compileTask.inputs.property("defektBuildUponDefaultConfig", extension.buildUponDefaultConfig)
            val _ = compileTask.inputs.property("defektAllRules", extension.allRules)
            val _ = compileTask.inputs.property("defektAllErrors", extension.allErrors)
            val _ = compileTask.inputs.property("defektIgnoreFailures", effectiveIgnoreFailures)
            val _ = compileTask.inputs.property("defektDebug", extension.debug)
            val _ = compileTask.inputs.property("defektErrors", extension.errors)
            val _ = compileTask.inputs.property("defektWarnings", extension.warnings)
            val _ = compileTask.inputs.property("defektInfos", extension.infos)
            val _ = compileTask.inputs.property("defektDisabled", extension.disabled)
            val _ = compileTask.outputs.dir(findingsDir)
                .withPropertyName("defektFindingsDir")
        }

        project.tasks.named(BASELINE_TASK_NAME, DefektCreateBaselineTask::class.java).configure { task ->
            val _ = task.dependsOn(kotlinCompilation.compileTaskProvider)
            val _ = task.findingsDirs.from(findingsDir)
        }

        project.tasks.named(SARIF_REPORT_TASK_NAME, DefektSarifReportTask::class.java).configure { task ->
            val _ = task.dependsOn(kotlinCompilation.compileTaskProvider)
            val _ = task.findingsDirs.from(findingsDir)
        }

        val configFiles = extension.config
        val enabled = extension.enabled
        val buildUponDefaultConfig = extension.buildUponDefaultConfig
        val allRules = extension.allRules
        val baseline = extension.baseline
        val basePath = extension.basePath
        val errors = extension.errors
        val warnings = extension.warnings
        val infos = extension.infos
        val disabled = extension.disabled
        val allErrors = extension.allErrors
        val ignoreFailures = effectiveIgnoreFailures
        val debug = extension.debug

        return project.provider {
            buildList {
                val _ = add(SubpluginOption(OPTION_ENABLED, enabled.get().toString()))
                configFiles.files
                    .sortedBy { it.absolutePath }
                    .forEach { file ->
                        val _ = add(SubpluginOption(OPTION_CONFIG, file.absolutePath))
                    }
                val _ = add(SubpluginOption(OPTION_BUILD_UPON_DEFAULT_CONFIG, buildUponDefaultConfig.get().toString()))
                val _ = add(SubpluginOption(OPTION_ALL_RULES, allRules.get().toString()))
                baseline.orNull?.let { baselineFile ->
                    val _ = add(SubpluginOption(OPTION_BASELINE, baselineFile.asFile.absolutePath))
                }
                val _ = add(SubpluginOption(OPTION_FINDINGS_DIR, findingsDir.get().asFile.absolutePath))
                val _ = add(SubpluginOption(OPTION_BASE_PATH, basePath.get().asFile.absolutePath))
                errors.get().sorted().forEach { rule ->
                    val _ = add(SubpluginOption(OPTION_ERROR, rule))
                }
                warnings.get().sorted().forEach { rule ->
                    val _ = add(SubpluginOption(OPTION_WARNING, rule))
                }
                infos.get().sorted().forEach { rule ->
                    val _ = add(SubpluginOption(OPTION_INFO, rule))
                }
                disabled.get().sorted().forEach { rule ->
                    val _ = add(SubpluginOption(OPTION_DISABLE, rule))
                }
                val _ = add(SubpluginOption(OPTION_ALL_ERRORS, allErrors.get().toString()))
                val _ = add(SubpluginOption(OPTION_IGNORE_FAILURES, ignoreFailures.get().toString()))
                val _ = add(SubpluginOption(OPTION_DEBUG, debug.get().toString()))
            }
        }
    }

    private fun isCompilerPluginClasspathConfiguration(name: String): Boolean =
        name.startsWith("kotlinCompilerPluginClasspath") ||
            name.startsWith("kotlinNativeCompilerPluginClasspath")

    companion object {
        const val COMPILER_PLUGIN_ID: String = "dev.defekt"
        const val DEFEKT_GROUP_ID: String = "dev.defekt"
        const val COMPILER_PLUGIN_ARTIFACT_ID: String = "defekt-compiler-plugin"
        const val EXTENSION_NAME: String = "defekt"
        const val DEFEKT_PLUGINS_CONFIGURATION: String = "defektPlugins"
        const val BASELINE_TASK_NAME: String = "defektBaseline"
        const val GENERATE_CONFIG_TASK_NAME: String = "defektGenerateConfig"
        const val SARIF_REPORT_TASK_NAME: String = "defektSarifReport"
        const val IGNORE_FAILURES_PROPERTY: String = "defekt.ignoreFailures"

        private const val VERIFICATION_GROUP = "verification"
        private const val DEFAULT_BASELINE_PATH = "config/defekt/baseline.xml"
        private const val DEFAULT_CONFIG_PATH = "config/defekt/defekt.yml"
        private const val DEFAULT_SARIF_REPORT_PATH = "reports/defekt/defekt.sarif"

        const val OPTION_ENABLED: String = "enabled"
        const val OPTION_CONFIG: String = "config"
        const val OPTION_BUILD_UPON_DEFAULT_CONFIG: String = "buildUponDefaultConfig"
        const val OPTION_ALL_RULES: String = "allRules"
        const val OPTION_BASELINE: String = "baseline"
        const val OPTION_FINDINGS_DIR: String = "findingsDir"
        const val OPTION_BASE_PATH: String = "basePath"
        const val OPTION_ERROR: String = "error"
        const val OPTION_WARNING: String = "warning"
        const val OPTION_INFO: String = "info"
        const val OPTION_DISABLE: String = "disable"
        const val OPTION_ALL_ERRORS: String = "allErrors"
        const val OPTION_IGNORE_FAILURES: String = "ignoreFailures"
        const val OPTION_DEBUG: String = "debug"
    }
}
