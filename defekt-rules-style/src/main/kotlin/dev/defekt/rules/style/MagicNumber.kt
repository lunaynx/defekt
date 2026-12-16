package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.hasModifier
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens
import java.util.Locale

/**
 * This rule detects and reports usages of magic numbers in the code. Prefer defining constants with clear names
 * describing what the magic number means.
 *
 * <noncompliant>
 * class User {
 *
 *     fun checkName(name: String) {
 *         if (name.length > 42) {
 *             throw IllegalArgumentException("username is too long")
 *         }
 *         // ...
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 *
 * class User {
 *
 *     fun checkName(name: String) {
 *         if (name.length > MAX_USERNAME_SIZE) {
 *             throw IllegalArgumentException("username is too long")
 *         }
 *         // ...
 *     }
 *
 *     companion object {
 *         private const val MAX_USERNAME_SIZE = 42
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class MagicNumber(config: Config) :
    Rule(
        config,
        "Report magic numbers. Magic number is a numeric literal that is not defined as a constant " +
            "and hence it's unclear what the purpose of this number is. " +
            "It's better to declare such numbers as constants and give them a proper name. " +
            "By default, -1, 0, 1, and 2 are not considered to be magic numbers.",
    ) {

    @Configuration("numbers which do not count as magic numbers")
    private val ignoreNumbers: List<Double> by config(listOf("-1", "0", "1", "2")) { numbers ->
        numbers.map(::parseAsDouble).sorted()
    }

    @Configuration("whether magic numbers in hashCode functions should be ignored")
    private val ignoreHashCodeFunction: Boolean by config(true)

    @Configuration("whether magic numbers in property declarations should be ignored")
    private val ignorePropertyDeclaration: Boolean by config(true)

    @Configuration("whether magic numbers in local variable declarations should be ignored")
    private val ignoreLocalVariableDeclaration: Boolean by config(true)

    @Configuration("whether magic numbers in constant declarations should be ignored")
    private val ignoreConstantDeclaration: Boolean by config(true)

    @Configuration("whether magic numbers in companion object declarations should be ignored")
    private val ignoreCompanionObjectPropertyDeclaration: Boolean by config(true)

    @Configuration("whether magic numbers in annotations should be ignored")
    private val ignoreAnnotation: Boolean by config(false)

    @Configuration("whether magic numbers in named arguments should be ignored")
    private val ignoreNamedArgument: Boolean by config(true)

    @Configuration("whether magic numbers in enums should be ignored")
    private val ignoreEnums: Boolean by config(false)

    @Configuration("whether magic numbers in ranges should be ignored")
    private val ignoreRanges: Boolean by config(false)

    @Configuration("whether magic numbers as subject of an extension function should be ignored")
    private val ignoreExtensionFunctions: Boolean by config(true)

    init {
        // eagerly validate configured numeric literals so invalid entries fail before compiler analysis
        val _ = ignoreNumbers
    }

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            val type = node.tokenType
            if (type == KtNodeTypes.INTEGER_CONSTANT || type == KtNodeTypes.FLOAT_CONSTANT) {
                checkNumericLiteral(tree, node)
            }
        }
    }

    private fun checkNumericLiteral(tree: LightTreeContext, node: LighterASTNode) {
        if (isIgnoredByConfig(tree, node) ||
            isPartOfFunctionReturnConstant(tree, node) ||
            isPartOfConstructorOrFunctionConstant(tree, node)
        ) {
            return
        }

        val parent = tree.parent(node)
        val rawNumber = if (parent != null && hasUnaryMinusPrefix(tree, parent)) {
            tree.textOf(parent)
        } else {
            tree.textOf(node)
        }

        val number = parseAsDoubleOrNull(rawNumber)
        if (number != null && !ignoreNumbers.contains(number)) {
            report(
                Finding(
                    Entity.from(node, fileContext),
                    "This expression contains a magic number. Consider defining it to a well named constant.",
                ),
            )
        }
    }

    private fun isIgnoredByConfig(tree: LightTreeContext, node: LighterASTNode): Boolean =
        when {
            ignorePropertyDeclaration && isProperty(tree, node) -> true
            ignoreLocalVariableDeclaration && isLocalProperty(tree, node) -> true
            ignoreConstantDeclaration && isConstantProperty(tree, node) -> true
            ignoreCompanionObjectPropertyDeclaration && isCompanionObjectProperty(tree, node) -> true
            ignoreAnnotation && findAncestor(tree, node, KtNodeTypes.ANNOTATION_ENTRY) != null -> true
            ignoreHashCodeFunction && isPartOfHashCode(tree, node) -> true
            ignoreEnums && findAncestor(tree, node, KtNodeTypes.ENUM_ENTRY) != null -> true
            ignoreNamedArgument && isNamedArgument(tree, node) -> true
            ignoreRanges && isPartOfRange(tree, node) -> true
            ignoreExtensionFunctions && isSubjectOfExtensionFunction(tree, node) -> true
            else -> false
        }

    private fun parseAsDoubleOrNull(rawToken: String): Double? =
        try {
            parseAsDouble(rawToken)
        } catch (_: NumberFormatException) {
            null
        }

    private fun parseAsDouble(rawNumber: String): Double {
        val normalizedText = normalizeForParsingAsDouble(rawNumber)
        val sign = if (normalizedText.startsWith("-")) "-" else ""
        val unsignedText = normalizedText.removePrefix("-").removePrefix("+").trimStart()
        return when {
            unsignedText.startsWith("0x") -> (sign + unsignedText.substring(2)).toLong(HEX_RADIX).toDouble()
            unsignedText.startsWith("0b") -> (sign + unsignedText.substring(2)).toLong(BINARY_RADIX).toDouble()
            else -> (sign + unsignedText).toDouble()
        }
    }

    private fun normalizeForParsingAsDouble(text: String): String =
        text.trim()
            .lowercase(Locale.US)
            .replace("_", "")
            // remove ul before l/u so unsigned long suffixes are stripped cleanly
            .removeSuffix("ul")
            .removeSuffix("l")
            .removeSuffix("d")
            .removeSuffix("f")
            .removeSuffix("u")

    private fun isNamedArgument(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val valueArgument = findAncestor(tree, node, KtNodeTypes.VALUE_ARGUMENT) ?: return false
        if (tree.firstChildOfType(valueArgument, KtNodeTypes.VALUE_ARGUMENT_NAME) == null) return false
        return hasAnyAncestor(tree, valueArgument, CALL_ELEMENT_TYPES)
    }

    private fun isPartOfFunctionReturnConstant(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val parent = tree.parent(node) ?: return false
        if (parent.tokenType == KtNodeTypes.FUN) return true
        if (parent.tokenType != KtNodeTypes.RETURN) return false
        val grandParent = tree.parent(parent) ?: return false
        // match psi behavior where return is the sole statement in its enclosing container
        val meaningfulChildren = tree.children(grandParent).count { child ->
            !tree.isWhitespaceOrComment(child) && child.tokenType !in CONTAINER_PUNCTUATION
        }
        return meaningfulChildren == 1
    }

    private fun isPartOfConstructorOrFunctionConstant(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val parent = tree.parent(node) ?: return false
        if (parent.tokenType != KtNodeTypes.VALUE_PARAMETER) return false
        val paramList = tree.parent(parent) ?: return false
        val owner = tree.parent(paramList) ?: return false
        return owner.tokenType in PARAMETER_OWNER_TYPES
    }

    private fun isPartOfRange(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val parent = tree.parent(node) ?: return false
        if (parent.tokenType == KtNodeTypes.BINARY_EXPRESSION) {
            return isRangeBinaryExpression(tree, parent)
        }
        if (hasUnaryMinusPrefix(tree, parent)) {
            val grandParent = tree.parent(parent) ?: return false
            if (grandParent.tokenType == KtNodeTypes.BINARY_EXPRESSION) {
                return isRangeBinaryExpression(tree, grandParent)
            }
        }
        return false
    }

    private fun isRangeBinaryExpression(tree: LightTreeContext, binaryExpr: LighterASTNode): Boolean {
        val opRef = tree.firstChildOfType(binaryExpr, KtNodeTypes.OPERATION_REFERENCE) ?: return false
        if (tree.firstChildOfType(opRef, KtTokens.RANGE) != null) return true
        return tree.textOf(opRef) in RANGE_OPERATORS
    }

    private fun isSubjectOfExtensionFunction(tree: LightTreeContext, node: LighterASTNode): Boolean =
        tree.parent(node)?.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION

    private fun isPartOfHashCode(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val funNode = findAncestor(tree, node, KtNodeTypes.FUN) ?: return false
        val nameNode = tree.firstChildOfType(funNode, KtTokens.IDENTIFIER) ?: return false
        if (tree.textOf(nameNode) != "hashCode") return false
        val paramList = tree.firstChildOfType(funNode, KtNodeTypes.VALUE_PARAMETER_LIST) ?: return false
        if (tree.firstChildOfType(paramList, KtNodeTypes.VALUE_PARAMETER) != null) return false
        // reject extension functions such as Foo.hashCode()
        val hasReceiver = tree.children(funNode)
            .takeWhile { it != nameNode }
            .any { it.tokenType == KtNodeTypes.TYPE_REFERENCE }
        return !hasReceiver
    }

    private fun isLocalProperty(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val property = findAncestor(tree, node, KtNodeTypes.PROPERTY) ?: return false
        return isLocalPropertyNode(tree, property)
    }

    private fun isProperty(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val property = findAncestor(tree, node, KtNodeTypes.PROPERTY) ?: return false
        return !isLocalPropertyNode(tree, property)
    }

    private fun isConstantProperty(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val property = findAncestor(tree, node, KtNodeTypes.PROPERTY) ?: return false
        return !isLocalPropertyNode(tree, property) && tree.hasModifier(property, KtTokens.CONST_KEYWORD)
    }

    private fun isCompanionObjectProperty(tree: LightTreeContext, node: LighterASTNode): Boolean {
        if (!isProperty(tree, node)) return false
        val objectDecl = findAncestor(tree, node, KtNodeTypes.OBJECT_DECLARATION) ?: return false
        return tree.hasModifier(objectDecl, KtTokens.COMPANION_KEYWORD)
    }

    private fun isLocalPropertyNode(tree: LightTreeContext, property: LighterASTNode): Boolean {
        val parent = tree.parent(property)
        return parent != tree.root &&
            parent?.tokenType != KtNodeTypes.CLASS_BODY &&
            parent?.tokenType != KtNodeTypes.SCRIPT
    }

    private fun hasUnaryMinusPrefix(tree: LightTreeContext, node: LighterASTNode): Boolean {
        if (node.tokenType != KtNodeTypes.PREFIX_EXPRESSION) return false
        val opRef = tree.children(node).firstOrNull { !tree.isWhitespaceOrComment(it) } ?: return false
        if (opRef.tokenType != KtNodeTypes.OPERATION_REFERENCE) return false
        return tree.firstChildOfType(opRef, KtTokens.MINUS) != null
    }

    private fun findAncestor(
        tree: LightTreeContext,
        start: LighterASTNode,
        targetType: IElementType,
    ): LighterASTNode? {
        var current: LighterASTNode? = start
        while (current != null) {
            if (current.tokenType == targetType) return current
            current = tree.parent(current)
        }
        return null
    }

    private fun hasAnyAncestor(
        tree: LightTreeContext,
        start: LighterASTNode,
        targetTypes: Set<IElementType>,
    ): Boolean {
        var current: LighterASTNode? = start
        while (current != null) {
            if (current.tokenType in targetTypes) return true
            current = tree.parent(current)
        }
        return false
    }

    companion object {
        private const val HEX_RADIX = 16
        private const val BINARY_RADIX = 2
        private val RANGE_OPERATORS = setOf("downTo", "until", "step")
        private val PARAMETER_OWNER_TYPES = setOf(
            KtNodeTypes.FUN,
            KtNodeTypes.PRIMARY_CONSTRUCTOR,
            KtNodeTypes.SECONDARY_CONSTRUCTOR,
        )
        private val CALL_ELEMENT_TYPES = setOf(
            KtNodeTypes.CALL_EXPRESSION,
            KtNodeTypes.ANNOTATION_ENTRY,
            KtNodeTypes.SUPER_TYPE_CALL_ENTRY,
            KtNodeTypes.CONSTRUCTOR_DELEGATION_CALL,
            KtNodeTypes.ENUM_ENTRY_SUPERCLASS_REFERENCE_EXPRESSION,
        )
        private val CONTAINER_PUNCTUATION = setOf(
            KtTokens.LBRACE,
            KtTokens.RBRACE,
            KtTokens.SEMICOLON,
            KtTokens.ARROW,
        )
    }
}
