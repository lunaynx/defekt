package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.hasModifier
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens
import java.util.Locale

/**
 * This rule detects and reports long base 10 numbers which should be separated with underscores
 * for readability. For `Serializable` classes or objects, the field `serialVersionUID` is
 * explicitly ignored. For floats and doubles, anything to the right of the decimal point is ignored.
 *
 * <noncompliant>
 * const val DEFAULT_AMOUNT = 1000000
 * </noncompliant>
 *
 * <compliant>
 * const val DEFAULT_AMOUNT = 1_000_000
 * </compliant>
 */
class UnderscoresInNumericLiterals(config: Config) :
    Rule(
        config,
        "Report missing or invalid underscores in base 10 numbers. Numeric literals " +
            "should be underscore separated to increase readability."
    ) {

    @Configuration("Maximum number of consecutive digits that a numeric literal can have without using an underscore")
    private val acceptableLength: Int by config(4)

    @Configuration("If set to false, groups of exactly three digits must be used. If set to true, 100_00 is allowed.")
    private val allowNonStandardGrouping: Boolean by config(false)

    private val nonCompliantRegex: Regex = """\d{${acceptableLength + 1},}""".toRegex()

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType == KtNodeTypes.INTEGER_CONSTANT || node.tokenType == KtNodeTypes.FLOAT_CONSTANT) {
                val normalizedText = normalizeForMatching(tree.textOf(node))
                checkNormalized(tree, normalizedText, node)
            }
        }
    }

    private fun checkNormalized(tree: LightTreeContext, normalizedText: String, node: LighterASTNode) {
        if (isNotDecimalNumber(normalizedText)) {
            return
        }
        if (isSerialUidProperty(tree, node)) {
            return
        }

        val numberString = normalizedText.split('.').first()

        if (!allowNonStandardGrouping && numberString.hasNonStandardGrouping()) {
            doReport(node, "The number contains a non standard grouping.")
            return
        }

        if (numberString.contains(nonCompliantRegex)) {
            doReport(
                node,
                "This number should be separated by underscores in order to increase readability.",
            )
        }
    }

    private fun isNotDecimalNumber(rawText: String): Boolean =
        rawText.replace("_", "").toDoubleOrNull() == null ||
            rawText.startsWith(HEX_PREFIX) ||
            rawText.startsWith(BIN_PREFIX)

    private fun isSerialUidProperty(tree: LightTreeContext, node: LighterASTNode): Boolean {
        var propertyCandidate = tree.parent(node)
        if (propertyCandidate?.tokenType == KtNodeTypes.PREFIX_EXPRESSION) {
            propertyCandidate = tree.parent(propertyCandidate)
        }
        if (propertyCandidate?.tokenType != KtNodeTypes.PROPERTY) return false
        val propertyName = tree.firstChildOfType(propertyCandidate, KtTokens.IDENTIFIER)?.let(tree::textOf)
        return propertyName == SERIAL_UID_PROPERTY_NAME && isSerializable(tree, propertyCandidate)
    }

    private fun isSerializable(tree: LightTreeContext, propertyNode: LighterASTNode): Boolean {
        var enclosing = findContainingClassOrObject(tree, propertyNode) ?: return false
        if (enclosing.tokenType == KtNodeTypes.OBJECT_DECLARATION && tree.hasModifier(enclosing, KtTokens.COMPANION_KEYWORD)) {
            enclosing = findContainingClassOrObject(tree, enclosing) ?: return false
        }
        val superTypeList = tree.firstChildOfType(enclosing, KtNodeTypes.SUPER_TYPE_LIST) ?: return false
        return tree.children(superTypeList).any { entry ->
            entry.tokenType in SUPER_TYPE_ENTRY_TYPES && tree.textOf(entry) == SERIALIZABLE
        }
    }

    private fun findContainingClassOrObject(tree: LightTreeContext, node: LighterASTNode): LighterASTNode? {
        var current = tree.parent(node)
        while (current != null) {
            if (current.tokenType == KtNodeTypes.CLASS || current.tokenType == KtNodeTypes.OBJECT_DECLARATION) {
                return current
            }
            current = tree.parent(current)
        }
        return null
    }

    private fun normalizeForMatching(text: String): String =
        text.trim()
            .lowercase(Locale.ROOT)
            .removeSuffix("l")
            .removeSuffix("d")
            .removeSuffix("f")

    private fun doReport(node: LighterASTNode, message: String) {
        report(Finding(Entity.from(node, fileContext), message))
    }

    private fun String.hasNonStandardGrouping(): Boolean = contains('_') && !matches(HAS_ONLY_STANDARD_GROUPING)

    companion object {
        private val HAS_ONLY_STANDARD_GROUPING = """\d{1,3}(?:_\d{3})*""".toRegex()
        private const val HEX_PREFIX = "0x"
        private const val BIN_PREFIX = "0b"
        private const val SERIALIZABLE = "Serializable"
        private const val SERIAL_UID_PROPERTY_NAME = "serialVersionUID"
        private val SUPER_TYPE_ENTRY_TYPES = setOf(
            KtNodeTypes.SUPER_TYPE_ENTRY,
            KtNodeTypes.SUPER_TYPE_CALL_ENTRY,
            KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY,
        )
    }
}
