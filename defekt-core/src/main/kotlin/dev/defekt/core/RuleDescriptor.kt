package dev.defekt.core

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleInstance
import dev.defekt.api.RuleName
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.internal.DefaultRuleSetProvider
import dev.defekt.api.internal.whichDefekt
import dev.defekt.api.valueOrDefault
import dev.defekt.core.config.SeverityResolver
import dev.defekt.utils.PathFilters
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.relativeTo

/**
 * Resolved rule factory bound to its configuration slice and [RuleInstance] metadata.
 */
data class RuleDescriptor(
    val ruleProvider: (Config) -> Rule,
    val config: Config,
    val ruleInstance: RuleInstance,
)

/**
 * Resolves all rules contributed by [ruleSetProviders] against [config] and [severityResolver].
 */
fun resolveRules(
    ruleSetProviders: List<RuleSetProvider>,
    config: Config,
    severityResolver: SeverityResolver = SeverityResolver(),
): List<RuleDescriptor> =
    ruleSetProviders.flatMap { provider ->
        val ruleSetConfig = config.subConfig(provider.ruleSetId.value)
        val urlGenerator: (Rule) -> URI? =
            if (provider is DefaultRuleSetProvider || provider.ruleSetId.value in externalFirstPartyRuleSets) {
                { rule -> rule.url ?: generateDefaultUrl(provider.ruleSetId, rule.ruleName) }
            } else {
                { rule -> rule.url }
            }
        provider.instance().resolveRules(ruleSetConfig, severityResolver, urlGenerator)
    }

private fun RuleSet.resolveRules(
    ruleSetConfig: Config,
    severityResolver: SeverityResolver,
    urlGenerator: (Rule) -> URI?,
): List<RuleDescriptor> {
    val configuredRuleIds = ruleSetConfig.subConfigKeys()
        .mapNotNull { key -> extractRuleName(key)?.let { key to it } }
        .filter { (_, ruleName) -> rules.containsKey(ruleName) }

    val configuredRuleNames = configuredRuleIds.mapTo(mutableSetOf()) { (_, ruleName) -> ruleName }
    val unconfiguredEntries = rules.keys
        .filterNot { it in configuredRuleNames }
        .map { it.value to it }

    val ruleSetActive = ruleSetConfig.isActiveOrDefault(true)

    return (configuredRuleIds + unconfiguredEntries).mapNotNull { (ruleId, ruleName) ->
        val ruleProvider = rules[ruleName] ?: return@mapNotNull null
        val sampleRule = ruleProvider(Config.empty)
        val ruleConfig = ruleSetConfig.subConfig(ruleId)
        val active = ruleSetActive && ruleConfig.isActiveOrDefault(false)
        RuleDescriptor(
            ruleProvider = ruleProvider,
            config = ruleConfig,
            ruleInstance = RuleInstance(
                id = ruleId,
                ruleSetId = id,
                url = urlGenerator(sampleRule),
                description = sampleRule.description,
                severity = severityResolver.resolve(ruleId, ruleConfig),
                active = active,
            ),
        )
    }
}

/**
 * Extracts the base [RuleName] from a config key that may carry a `/suffix` discriminator.
 */
fun extractRuleName(key: String): RuleName? = runCatching { RuleName(key.substringBefore("/")) }.getOrNull()

/**
 * Returns whether this [Config] section is active, falling back to [default].
 */
fun Config.isActiveOrDefault(default: Boolean): Boolean = valueOrDefault(Config.ACTIVE_KEY, default)

/**
 * Returns `true` when [filePath] (relative to [basePath]) is not excluded by this [Config]'s `includes`/`excludes`.
 */
fun Config.shouldAnalyzePath(filePath: Path, basePath: Path): Boolean {
    val includes = valueOrDefault(Config.INCLUDES_KEY, emptyList<String>())
    val excludes = valueOrDefault(Config.EXCLUDES_KEY, emptyList<String>())
    val filters = PathFilters.of(includes, excludes) ?: return true
    val relative = Path(".", filePath.toAbsolutePath().normalize().relativeTo(basePath.toAbsolutePath().normalize()).toString())
    return !filters.isIgnored(relative)
}

private fun generateDefaultUrl(ruleSetId: RuleSetId, ruleName: RuleName): URI =
    URI(
        "https://github.com/lunaynx/defekt/tree/${whichDefekt()}/docs/rules/" +
            "${ruleSetId.value.lowercase()}#${ruleName.value.lowercase()}"
    )

private val externalFirstPartyRuleSets = setOf(
    "ruleauthors",
    "libraries",
)
