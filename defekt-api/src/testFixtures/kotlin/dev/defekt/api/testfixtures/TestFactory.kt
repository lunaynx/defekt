package dev.defekt.api.testfixtures

import dev.defekt.api.Config
import dev.defekt.api.Issue
import dev.defekt.api.RuleInstance
import dev.defekt.api.RuleSetId
import dev.defekt.api.Severity
import dev.defekt.api.SourceLocation
import dev.defekt.api.TextLocation
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * Creates a test [Issue] with sensible defaults.
 */
fun createIssue(
    ruleInstance: RuleInstance = createRuleInstance(),
    entity: Issue.Entity = createIssueEntity(),
    message: String = "TestMessage",
    severity: Severity = ruleInstance.severity,
    suppressReasons: List<String> = emptyList(),
    references: List<Issue.Entity> = emptyList(),
): Issue = Issue(
    ruleInstance = ruleInstance,
    entity = entity,
    references = references,
    message = message,
    severity = severity,
    suppressReasons = suppressReasons,
)

/**
 * Creates a test [RuleInstance] with sensible defaults.
 */
fun createRuleInstance(
    id: String = "TestRule",
    ruleSetId: RuleSetId = RuleSetId("test"),
    url: URI? = URI("https://example.org/$id"),
    description: String = "Description $id",
    severity: Severity = Severity.Warning,
    active: Boolean = true,
): RuleInstance = RuleInstance(
    id = id,
    ruleSetId = ruleSetId,
    url = url,
    description = description,
    severity = severity,
    active = active,
)

/**
 * Creates a test [Issue.Entity] with sensible defaults.
 */
fun createIssueEntity(
    signature: String = "TestSignature",
    location: Issue.Location = createIssueLocation(),
): Issue.Entity = Issue.Entity(signature = signature, location = location)

/**
 * Creates a test [Issue.Location] with sensible defaults.
 */
fun createIssueLocation(
    path: String = "TestFile.kt",
    position: Pair<Int, Int> = 1 to 1,
    endPosition: Pair<Int, Int> = position,
    text: IntRange = 0..0,
): Issue.Location = Issue.Location(
    source = SourceLocation(position.first, position.second),
    endSource = SourceLocation(endPosition.first, endPosition.second),
    text = TextLocation(text.first, text.last),
    path = Path(path),
)

/**
 * Minimal in-memory [Config] implementation backed by a map for tests.
 */
class TestConfig(
    private val values: Map<String, Any> = emptyMap(),
    override val parent: Config? = null,
) : Config {
    constructor(vararg pairs: Pair<String, Any>) : this(pairs.toMap())

    override fun subConfig(key: String): Config {
        val nested = values[key] as? Map<*, *> ?: return TestConfig(emptyMap(), this)
        @Suppress("UNCHECKED_CAST")
        return TestConfig(nested as Map<String, Any>, this)
    }

    override fun subConfigKeys(): Set<String> = values.keys

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? {
        val value = values[key] ?: return null
        return type.cast(value)
    }
}
