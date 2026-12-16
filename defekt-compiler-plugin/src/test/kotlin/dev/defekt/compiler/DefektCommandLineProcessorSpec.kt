package dev.defekt.compiler

import dev.defekt.api.Suppressor
import dev.defekt.core.findings.FindingsStorage
import dev.defekt.test.utils.DefektTestCompiler
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.compiler.plugin.CliOptionProcessingException
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

// tests exercise ExperimentalCompilerApi CommandLineProcessor and CompilerPluginRegistrar directly
@OptIn(ExperimentalCompilerApi::class)
class DefektCommandLineProcessorSpec {

    @Test
    fun `parses all supported CLI options into CompilerConfiguration`() {
        val processor = DefektCommandLineProcessor()
        val configuration = CompilerConfiguration.create()

        fun apply(name: String, value: String) {
            val option = processor.pluginOptions.first { it.optionName == name }
            processor.processOption(option, value, configuration)
        }

        apply("enabled", "true")
        apply("config", "/tmp/a.yml")
        apply("config", "/tmp/b.yml")
        apply("buildUponDefaultConfig", "false")
        apply("allRules", "true")
        apply("baseline", "/tmp/baseline.xml")
        apply("findingsDir", "/tmp/findings")
        apply("basePath", "/tmp/project")
        apply("error", "RuleA")
        apply("error", "RuleB")
        apply("warning", "RuleC")
        apply("info", "RuleD")
        apply("disable", "RuleE")
        apply("allErrors", "true")
        apply("ignoreFailures", "true")
        apply("debug", "true")

        assertThat(configuration.get(DefektConfigurationKeys.ENABLED)).isTrue()
        assertThat(configuration.get(DefektConfigurationKeys.CONFIG_PATHS)).containsExactly("/tmp/a.yml", "/tmp/b.yml")
        assertThat(configuration.get(DefektConfigurationKeys.BUILD_UPON_DEFAULT_CONFIG)).isFalse()
        assertThat(configuration.get(DefektConfigurationKeys.ALL_RULES)).isTrue()
        assertThat(configuration.get(DefektConfigurationKeys.BASELINE_PATH)).isEqualTo("/tmp/baseline.xml")
        assertThat(configuration.get(DefektConfigurationKeys.FINDINGS_DIR)).isEqualTo("/tmp/findings")
        assertThat(configuration.get(DefektConfigurationKeys.BASE_PATH)).isEqualTo("/tmp/project")
        assertThat(configuration.get(DefektConfigurationKeys.ERROR_RULES)).containsExactly("RuleA", "RuleB")
        assertThat(configuration.get(DefektConfigurationKeys.WARNING_RULES)).containsExactly("RuleC")
        assertThat(configuration.get(DefektConfigurationKeys.INFO_RULES)).containsExactly("RuleD")
        assertThat(configuration.get(DefektConfigurationKeys.DISABLED_RULES)).containsExactly("RuleE")
        assertThat(configuration.get(DefektConfigurationKeys.ALL_ERRORS)).isTrue()
        assertThat(configuration.get(DefektConfigurationKeys.IGNORE_FAILURES)).isTrue()
        assertThat(configuration.get(DefektConfigurationKeys.DEBUG)).isTrue()
    }

    @Test
    fun `rejects non-boolean values for boolean CLI options`() {
        val processor = DefektCommandLineProcessor()
        val configuration = CompilerConfiguration.create()
        val enabledOption = processor.pluginOptions.first { it.optionName == "enabled" }

        val _ = assertThatThrownBy {
            processor.processOption(enabledOption, "yes", configuration)
        }.isInstanceOf(CliOptionProcessingException::class.java)
    }

    @Test
    fun `skips FIR extension registration when enabled is false`() {
        val registrar = DefektCompilerPluginRegistrar(explicitRuleSetProviders = listOf(TestRuleSetProvider()))
        val configuration = CompilerConfiguration.create().apply {
            put(DefektConfigurationKeys.ENABLED, false)
        }
        val storage = CompilerPluginRegistrar.ExtensionStorage()
        with(registrar) {
            storage.registerExtensions(configuration)
        }

        assertThat(storage.registeredExtensions).isEmpty()
    }

    @Test
    fun `runs both Common and Platform checkers and combines recorded findings without clobbering`(
        @TempDir tempDir: Path,
    ) {
        val configFile = tempDir.resolve("defekt.yml").apply {
            writeText(
                """
                testrules:
                  ForbiddenCall:
                    active: true
                  UnsafeNotNull:
                    active: true
                """.trimIndent()
            )
        }
        val findingsDir = tempDir.resolve("findings")
        val registrar = DefektCompilerPluginRegistrar(explicitRuleSetProviders = listOf(TestRuleSetProvider()))
        val configuration = CompilerConfiguration.create().apply {
            put(DefektConfigurationKeys.CONFIG_PATHS, listOf(configFile.toAbsolutePath().toString()))
            put(DefektConfigurationKeys.FINDINGS_DIR, findingsDir.toAbsolutePath().toString())
            put(DefektConfigurationKeys.BASE_PATH, tempDir.toAbsolutePath().toString())
        }
        val storage = CompilerPluginRegistrar.ExtensionStorage()
        with(registrar) {
            storage.registerExtensions(configuration)
        }
        val firRegistrars = storage[FirExtensionRegistrarAdapter].filterIsInstance<FirExtensionRegistrar>()

        val result = DefektTestCompiler.compileFir(
            content = """
                fun demo(input: String?): Int {
                    println(input)
                    return input!!.length
                }
            """.trimIndent(),
            extensionRegistrars = firRegistrars,
        )

        val diagnosticNames = result.diagnostics.map { it.factoryName }
        assertThat(diagnosticNames).contains("FORBIDDENCALL", "UNSAFENOTNULL")

        val recorded = FindingsStorage.readAll(findingsDir)
        assertThat(recorded.map { it.ruleId }).containsExactlyInAnyOrder("ForbiddenCall", "UnsafeNotNull")
    }

    @Test
    fun `applies custom Suppressor factories injected via suppressorProvider`(@TempDir tempDir: Path) {
        val configFile = tempDir.resolve("defekt.yml").apply {
            writeText(
                """
                testrules:
                  ForbiddenCall:
                    active: true
                """.trimIndent()
            )
        }
        val registrar = DefektCompilerPluginRegistrar(
            explicitRuleSetProviders = listOf(TestRuleSetProvider()),
            defaultSuppressorProvider = { _ ->
                listOf(Suppressor { finding, _ -> finding.message.contains("println") })
            },
        )
        val configuration = CompilerConfiguration.create().apply {
            put(DefektConfigurationKeys.CONFIG_PATHS, listOf(configFile.toAbsolutePath().toString()))
        }
        val storage = CompilerPluginRegistrar.ExtensionStorage()
        with(registrar) {
            storage.registerExtensions(configuration)
        }
        val firRegistrars = storage[FirExtensionRegistrarAdapter].filterIsInstance<FirExtensionRegistrar>()

        val result = DefektTestCompiler.compileFir(
            content = """
                fun demo() {
                    println("suppressed by custom suppressor")
                }
            """.trimIndent(),
            extensionRegistrars = firRegistrars,
        )

        assertThat(result.diagnostics.map { it.factoryName }).doesNotContain("FORBIDDENCALL")
    }
}
