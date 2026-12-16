package dev.defekt.core.config.validation

import dev.defekt.api.Notification
import dev.defekt.core.config.YamlConfig

/**
 * Validates a [YamlConfig] and reports warnings for any configured deprecated properties.
 */
class DeprecatedPropertiesConfigValidator(
    private val deprecatedProperties: Set<DeprecatedProperty>,
) : AbstractYamlConfigValidator() {

    override val id: String = "DeprecatedPropertiesConfigValidator"

    override fun validate(configToValidate: YamlConfig, settings: ValidationSettings): Collection<Notification> {
        val configAsMap = configToValidate.properties
        return deprecatedProperties
            .filter { hasValue(configAsMap, it) }
            .map { createNotification(it) }
    }

    private fun hasValue(configAsMap: Map<String, Any>, deprecatedProperty: DeprecatedProperty): Boolean {
        val ruleSetSubMap = configAsMap[deprecatedProperty.ruleSetId] as? Map<*, *> ?: return false
        val ruleSubMap = ruleSetSubMap[deprecatedProperty.ruleName] as? Map<*, *> ?: return false
        return ruleSubMap.containsKey(deprecatedProperty.propertyName)
    }

    private fun createNotification(foundProperty: DeprecatedProperty): Notification {
        val propertyPath = "${foundProperty.ruleSetId}>${foundProperty.ruleName}>${foundProperty.propertyName}"
        return Notification(
            "Property '$propertyPath' is deprecated. ${foundProperty.description}.",
            Notification.Level.Warning,
        )
    }
}
