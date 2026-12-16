package dev.defekt.compiler

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.Severity
import dev.defekt.api.Suppressor
import dev.defekt.core.baseline.DefaultBaseline
import dev.defekt.core.config.AllRulesConfig
import dev.defekt.core.config.CompositeConfig
import dev.defekt.core.config.DefaultConfigProvider
import dev.defekt.core.config.SeverityResolver
import dev.defekt.core.config.YamlConfig
import dev.defekt.core.config.validation.DeprecatedRule
import dev.defekt.core.config.validation.loadDeprecations
import dev.defekt.core.resolveRules
import dev.defekt.suppressors.buildSuppressors
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * Kotlin 2.5.0 K2 [CompilerPluginRegistrar] wiring defekt's rule resolution, YAML configuration,
 * baseline filtering, and FIR file checkers into `kotlinc`.
 */
// CompilerPluginRegistrar is annotated with ExperimentalCompilerApi in kotlin-compiler-embeddable
@OptIn(ExperimentalCompilerApi::class)
class DefektCompilerPluginRegistrar(
    private val explicitRuleSetProviders: List<RuleSetProvider>? = null,
    private val defaultSuppressorProvider: (Rule) -> List<Suppressor> = ::buildSuppressors,
) : CompilerPluginRegistrar() {

    /**
     * Zero-argument constructor invoked by `kotlinc`'s [ServiceLoader] plugin discovery.
     */
    constructor() : this(explicitRuleSetProviders = null)

    override val pluginId: String = DefektConfigurationKeys.PLUGIN_ID

    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val enabled = configuration.get(DefektConfigurationKeys.ENABLED, true)
        if (!enabled) return

        val providers = resolveRuleSetProviders(configuration)
        val config = buildConfig(configuration)
        val severityResolver = buildSeverityResolver(configuration, providers)
        val activeRules = resolveRules(providers, config, severityResolver)
            .filter { it.ruleInstance.active }

        val baselinePath = configuration.get(DefektConfigurationKeys.BASELINE_PATH)?.takeIf { it.isNotBlank() }?.let(::Path)
        val baseline = baselinePath
            ?.takeIf { it.exists() && it.isRegularFile() }
            ?.let(DefaultBaseline::load)

        val findingsDir = configuration.get(DefektConfigurationKeys.FINDINGS_DIR)?.takeIf { it.isNotBlank() }?.let(::Path)
        val basePath = configuration.get(DefektConfigurationKeys.BASE_PATH)?.takeIf { it.isNotBlank() }?.let(::Path)
            ?: Path(System.getProperty("user.dir"))
        val suppressorProvider = configuration.get(DefektConfigurationKeys.SUPPRESSOR_PROVIDER)
            ?: defaultSuppressorProvider

        val diagnostics = DefektDiagnostics(activeRules)
        val runtime = DefektRuntime(
            activeRules = activeRules,
            diagnostics = diagnostics,
            baseline = baseline,
            findingsDir = findingsDir,
            basePath = basePath,
            suppressorProvider = suppressorProvider,
        )

        FirExtensionRegistrarAdapter.registerExtension(DefektFirExtensionRegistrar(runtime))
    }

    private fun resolveRuleSetProviders(configuration: CompilerConfiguration): List<RuleSetProvider> {
        val configured = configuration.get(DefektConfigurationKeys.RULE_SET_PROVIDERS)
        if (configured != null) return configured
        if (explicitRuleSetProviders != null) return explicitRuleSetProviders
        return ServiceLoader.load(RuleSetProvider::class.java, javaClass.classLoader).toList()
    }

    private fun buildConfig(configuration: CompilerConfiguration): Config {
        val buildUponDefault = configuration.get(DefektConfigurationKeys.BUILD_UPON_DEFAULT_CONFIG, true)
        var layered: Config = if (buildUponDefault) {
            DefaultConfigProvider(javaClass.classLoader).load()
        } else {
            Config.empty
        }

        val configPaths = configuration.get(DefektConfigurationKeys.CONFIG_PATHS).orEmpty()
        for (rawPath in configPaths) {
            val path = Path(rawPath)
            val userConfig = Files.newBufferedReader(path, StandardCharsets.UTF_8).use(YamlConfig::load)
            layered = CompositeConfig(lookFirst = userConfig, lookSecond = layered)
        }

        if (configuration.get(DefektConfigurationKeys.ALL_RULES, false)) {
            layered = AllRulesConfig(
                wrapped = layered,
                deprecatedRules = loadDeprecations().filterIsInstance<DeprecatedRule>().toSet(),
            )
        }

        val disabled = configuration.get(DefektConfigurationKeys.DISABLED_RULES).orEmpty()
        if (disabled.isNotEmpty()) {
            layered = DisabledRulesConfig(layered, disabled.mapTo(mutableSetOf()) { it.lowercase() })
        }

        return layered
    }

    private fun buildSeverityResolver(
        configuration: CompilerConfiguration,
        providers: List<RuleSetProvider>,
    ): SeverityResolver {
        val rulesByRuleSetLower = providers.associate { provider ->
            provider.ruleSetId.value.lowercase() to provider.instance().rules.keys.map { it.value }
        }

        val ruleSetOverrides = linkedMapOf<String, Severity>()
        val ruleOverrides = linkedMapOf<String, Severity>()

        fun applyEntries(entries: List<String>, severity: Severity) {
            for (entry in entries) {
                val matchedRuleSet = rulesByRuleSetLower[entry.lowercase()]
                if (matchedRuleSet != null) {
                    matchedRuleSet.forEach { ruleId -> ruleSetOverrides[ruleId] = severity }
                } else {
                    ruleOverrides[entry] = severity
                }
            }
        }

        applyEntries(configuration.get(DefektConfigurationKeys.INFO_RULES).orEmpty(), Severity.Info)
        applyEntries(configuration.get(DefektConfigurationKeys.WARNING_RULES).orEmpty(), Severity.Warning)
        applyEntries(configuration.get(DefektConfigurationKeys.ERROR_RULES).orEmpty(), Severity.Error)

        val combinedOverrides = LinkedHashMap<String, Severity>(ruleSetOverrides.size + ruleOverrides.size)
        combinedOverrides.putAll(ruleSetOverrides)
        combinedOverrides.putAll(ruleOverrides)

        return SeverityResolver(
            cliOverrides = combinedOverrides,
            allErrors = configuration.get(DefektConfigurationKeys.ALL_ERRORS, false),
            ignoreFailures = configuration.get(DefektConfigurationKeys.IGNORE_FAILURES, false),
            defaultSeverity = Severity.Warning,
        )
    }
}

private class DisabledRulesConfig(
    private val wrapped: Config,
    private val disabledLower: Set<String>,
    override val parent: Config? = null,
    private val key: String? = null,
) : Config {

    override fun subConfig(key: String): Config =
        DisabledRulesConfig(wrapped.subConfig(key), disabledLower, this, key)

    override fun subConfigKeys(): Set<String> = wrapped.subConfigKeys()

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? {
        if (key == Config.ACTIVE_KEY && isDisabled()) {
            return type.cast(false)
        }
        return wrapped.valueOrNull(key, type)
    }

    private fun isDisabled(): Boolean {
        val currentKey = key ?: return false
        val lower = currentKey.lowercase()
        val baseLower = lower.substringBefore("/")
        return lower in disabledLower || baseLower in disabledLower
    }
}
