package dev.defekt.core.config.validation

import dev.defekt.api.Config
import dev.defekt.api.Notification
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider
import dev.defekt.core.config.YamlConfig
import java.util.ServiceLoader

/**
 * Validates exhaustiveness of a [YamlConfig] when `config.checkExhaustiveness` is enabled,
 * reporting missing rule sets or rules present in [baseline].
 */
class MissingRulesConfigValidator(
    private val baseline: YamlConfig,
    private val excludePatterns: Set<Regex>,
    private val ruleSetIds: List<RuleSetId> = loadRuleSetIds(),
) : AbstractYamlConfigValidator() {

    override val id: String = "MissingRulesConfigValidator"

    override fun validate(configToValidate: YamlConfig, settings: ValidationSettings): Collection<Notification> {
        if (!settings.checkExhaustiveness) {
            return emptyList()
        }
        return ruleSetIds.flatMap { ruleSet -> validateRuleSet(ruleSet, configToValidate) }
    }

    private fun validateRuleSet(ruleSet: RuleSetId, configToValidate: YamlConfig): List<Notification> {
        val ruleSetConfigToValidate = configToValidate.getSubMapOrNull(ruleSet)
        val ruleSetConfigFromBaseline = baseline.getSubMapOrNull(ruleSet)
        return when {
            ruleSetConfigFromBaseline == null -> emptyList()
            ruleSetConfigToValidate == null -> listOf(ruleSetMissing(ruleSet))
            else -> checkForMissingRules(ruleSet, ruleSetConfigToValidate, ruleSetConfigFromBaseline)
        }
    }

    private fun checkForMissingRules(
        ruleSetName: RuleSetId,
        ruleSetConfigToValidate: Map<String, Any>,
        ruleSetConfigFromBaseline: Map<String, Any>,
    ): List<Notification> {
        if (ruleSetConfigToValidate[Config.ACTIVE_KEY] == false) {
            return emptyList()
        }

        return ruleSetConfigFromBaseline.keys
            .filter { ruleNameCandidate -> excludePatterns.none { it.matches("$ruleSetName>$ruleNameCandidate") } }
            .filter { ruleName -> !ruleSetConfigToValidate.containsKey(ruleName) }
            .map { ruleName -> ruleMissing(ruleName, ruleSetName) }
    }

    private fun ruleMissing(ruleName: String, ruleSetName: RuleSetId): Notification =
        Notification(
            "Rule '$ruleName' from the '$ruleSetName' rule set is missing in the configuration.",
            Notification.Level.Warning,
        )

    private fun ruleSetMissing(ruleSetName: RuleSetId): Notification =
        Notification(
            "Rule set '$ruleSetName' is missing in the configuration.",
            Notification.Level.Warning,
        )

    private fun YamlConfig.getSubMapOrNull(ruleSetId: RuleSetId): Map<String, Any>? {
        // yaml sections under a rule set key are maps with string keys
        @Suppress("UNCHECKED_CAST")
        return properties[ruleSetId.value] as? Map<String, Any>
    }

    companion object {
        private fun loadRuleSetIds(): List<RuleSetId> =
            ServiceLoader.load(
                RuleSetProvider::class.java,
                MissingRulesConfigValidator::class.java.classLoader,
            ).map { it.ruleSetId }
    }
}
