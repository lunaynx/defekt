package dev.defekt.core.config.validation

import dev.defekt.utils.openSafeStream
import java.util.Properties

/**
 * Marker interface for deprecated rule and property entries loaded from `deprecation.properties`.
 */
sealed interface Deprecation

/**
 * Represents a deprecated rule identified by [ruleSetId] and [ruleName].
 */
data class DeprecatedRule(val ruleSetId: String, val ruleName: String, val description: String) : Deprecation

/**
 * Represents a deprecated rule property identified by [ruleSetId], [ruleName], and [propertyName].
 */
data class DeprecatedProperty(
    val ruleSetId: String,
    val ruleName: String,
    val propertyName: String,
    val description: String,
) : Deprecation

/**
 * Loads deprecation entries from `deprecation.properties` on [classLoader].
 */
fun loadDeprecations(
    classLoader: ClassLoader = ValidationSettings::class.java.classLoader,
): Set<Deprecation> {
    val resource = classLoader.getResource("deprecation.properties") ?: return emptySet()
    return resource.openSafeStream().use { inputStream ->
        Properties()
            .apply { load(inputStream) }
            .toDeprecations()
    }
}

private fun Properties.toDeprecations(): Set<Deprecation> =
    entries
        .map { deprecationFromPath(it.key as String, it.value as String) }
        .toSet()

private fun deprecationFromPath(path: String, description: String): Deprecation {
    val pathElements = path.split(">")
    return when (pathElements.size) {
        RULE_PATH_SEGMENTS -> DeprecatedRule(
            ruleSetId = pathElements[0],
            ruleName = pathElements[1],
            description = description,
        )
        PROPERTY_PATH_SEGMENTS -> DeprecatedProperty(
            ruleSetId = pathElements[0],
            ruleName = pathElements[1],
            propertyName = pathElements[2],
            description = description,
        )
        else -> error("Invalid deprecation file. Element '$path' is neither a rule nor a rule property.")
    }
}

private const val RULE_PATH_SEGMENTS = 2
private const val PROPERTY_PATH_SEGMENTS = 3
