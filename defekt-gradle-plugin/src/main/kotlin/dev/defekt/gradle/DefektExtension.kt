package dev.defekt.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * Gradle DSL extension for configuring the defekt Kotlin compiler plugin.
 */
abstract class DefektExtension {

    /**
     * Controls whether the defekt compiler plugin is active for Kotlin compilations in this project.
     */
    abstract val enabled: Property<Boolean>

    /**
     * YAML configuration files passed to the defekt compiler plugin.
     */
    abstract val config: ConfigurableFileCollection

    /**
     * Whether user configuration files layer on top of defekt's default configuration.
     */
    abstract val buildUponDefaultConfig: Property<Boolean>

    /**
     * Whether to enable all available rules regardless of default activation status.
     */
    abstract val allRules: Property<Boolean>

    /**
     * Optional XML baseline file used to suppress known findings during compilation.
     */
    abstract val baseline: RegularFileProperty

    /**
     * Rule or rule set identifiers promoted to compiler errors.
     */
    abstract val errors: SetProperty<String>

    /**
     * Rule or rule set identifiers forced to compiler warnings.
     */
    abstract val warnings: SetProperty<String>

    /**
     * Rule or rule set identifiers reported as compiler info diagnostics.
     */
    abstract val infos: SetProperty<String>

    /**
     * Rule or rule set identifiers disabled during compilation.
     */
    abstract val disabled: SetProperty<String>

    /**
     * Promotes all enabled rules to compiler errors.
     */
    abstract val allErrors: Property<Boolean>

    /**
     * Downgrades compiler errors from defekt rules to warnings so compilation can succeed.
     */
    abstract val ignoreFailures: Property<Boolean>

    /**
     * Enables verbose debug logging inside the defekt compiler plugin.
     */
    abstract val debug: Property<Boolean>

    /**
     * Base directory used to relativize source paths in findings and reports.
     */
    abstract val basePath: DirectoryProperty

    /**
     * Optional output location for the generated SARIF 2.1.0 report.
     */
    abstract val sarifReport: RegularFileProperty

    /**
     * Promotes the given [rules] or rule sets to compiler errors.
     */
    fun error(vararg rules: String) {
        errors.addAll(*rules)
    }

    /**
     * Configures the given [rules] or rule sets to report as compiler warnings.
     */
    fun warning(vararg rules: String) {
        warnings.addAll(*rules)
    }

    /**
     * Configures the given [rules] or rule sets to report as compiler info diagnostics.
     */
    fun info(vararg rules: String) {
        infos.addAll(*rules)
    }

    /**
     * Disables the given [rules] or rule sets.
     */
    fun disable(vararg rules: String) {
        disabled.addAll(*rules)
    }
}
