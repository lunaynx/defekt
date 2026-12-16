package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.hasModifier
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule ensures class contents are ordered as follows as recommended by the Kotlin
 * [Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html#class-layout):
 * - Property declarations and initializer blocks
 * - Secondary constructors
 * - Method declarations
 * - Companion object
 *
 * <noncompliant>
 * class OutOfOrder {
 *     companion object {
 *         const val IMPORTANT_VALUE = 3
 *     }
 *
 *     fun returnX(): Int {
 *         return x
 *     }
 *
 *     private val x = 2
 * }
 * </noncompliant>
 *
 * <compliant>
 * class InOrder {
 *     private val x = 2
 *
 *     fun returnX(): Int {
 *         return x
 *     }
 *
 *     companion object {
 *         const val IMPORTANT_VALUE = 3
 *     }
 * }
 * </compliant>
 */
class ClassOrdering(config: Config) :
    Rule(
        config,
        "Class contents should be in this order: Property declarations/initializer blocks; secondary constructors; " +
            "method declarations then companion objects.",
    ) {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.CLASS_BODY) {
                checkClassBody(tree, node)
            }
        }
    }

    private fun checkClassBody(tree: LightTreeContext, classBody: LighterASTNode) {
        val declarations = tree.children(classBody).filter { it.isClassBodyDeclaration() }
        if (declarations.isEmpty()) return

        val (violatingDeclarationWithSections, increasingDeclarationWithSections) =
            getMinimalNumberOfViolations(tree, declarations) ?: return

        violatingDeclarationWithSections.forEach { (violatingDeclaration, violatingSection) ->
            val increasingDeclarationsBeforeViolatingElement =
                declarations.takeWhile { it !== violatingDeclaration }
            val increasingDeclarationSectionBeforeViolatingElement =
                increasingDeclarationWithSections.takeWhile {
                    it.declaration in increasingDeclarationsBeforeViolatingElement
                }
            // only consider already-preceding sections when deciding whether to move before or after
            val (directionMsg, anchorSection) = increasingDeclarationSectionBeforeViolatingElement
                .find { it.section.priority > violatingSection.priority }
                ?.let { "before" to it }
                ?: run {
                    "after" to increasingDeclarationWithSections
                        .findLast { it.section.priority < violatingSection.priority }
                }
            anchorSection ?: return@forEach

            val message =
                "${violatingDeclaration.toDescription(tree)} should be declared $directionMsg " +
                    "${anchorSection.section.toDescription()}."
            report(
                Finding(
                    entity = Entity.from(violatingDeclaration, fileContext),
                    message = message,
                    references = listOf(Entity.from(classBody, fileContext)),
                ),
            )
        }
    }

    private fun getMinimalNumberOfViolations(
        tree: LightTreeContext,
        declarations: List<LighterASTNode>,
    ): Pair<List<DeclarationWithSection>, List<DeclarationWithSection>>? {
        val declarationWithSectionList = declarations.mapNotNull { declaration ->
            declaration.toSection(tree)?.let { DeclarationWithSection(declaration, it) }
        }
        val dp = IntArray(declarationWithSectionList.size) { 1 }
        val backTrack = IntArray(declarationWithSectionList.size) { it }
        for (i in dp.indices) {
            for (j in 0..<i) {
                if (
                    declarationWithSectionList[i].section.priority >=
                    declarationWithSectionList[j].section.priority &&
                    dp[i] < dp[j] + 1
                ) {
                    dp[i] = dp[j] + 1
                    backTrack[i] = j
                }
            }
        }

        var index = dp.indices.maxByOrNull { dp[it] } ?: return null

        val listOfIncreasingSection = buildList {
            var oldIndex: Int
            do {
                add(declarationWithSectionList[index])
                oldIndex = index
                index = backTrack[index]
            } while (index != oldIndex)
        }.reversed()

        return declarationWithSectionList.minus(listOfIncreasingSection.toSet()) to listOfIncreasingSection
    }

    private fun LighterASTNode.isClassBodyDeclaration(): Boolean =
        tokenType == KtNodeTypes.PROPERTY ||
            tokenType == KtNodeTypes.CLASS_INITIALIZER ||
            tokenType == KtNodeTypes.SECONDARY_CONSTRUCTOR ||
            tokenType == KtNodeTypes.FUN ||
            tokenType == KtNodeTypes.OBJECT_DECLARATION ||
            tokenType == KtNodeTypes.CLASS ||
            tokenType == KtNodeTypes.TYPEALIAS ||
            tokenType == KtNodeTypes.ENUM_ENTRY

    private fun LighterASTNode.declarationName(tree: LightTreeContext): String =
        tree.firstChildOfType(this, KtTokens.IDENTIFIER)
            ?.let { tree.textOf(it).removeSurrounding("`") }
            .orEmpty()

    private fun LighterASTNode.toDescription(tree: LightTreeContext): String =
        when (tokenType) {
            KtNodeTypes.PROPERTY -> "property `${declarationName(tree)}`"
            KtNodeTypes.CLASS_INITIALIZER -> "initializer blocks"
            KtNodeTypes.SECONDARY_CONSTRUCTOR -> "secondary constructor"
            KtNodeTypes.FUN -> "method `${declarationName(tree)}()`"
            KtNodeTypes.OBJECT_DECLARATION if tree.hasModifier(this, KtTokens.COMPANION_KEYWORD) -> "companion object"
            else -> ""
        }

    private fun LighterASTNode.toSection(tree: LightTreeContext): Section? =
        when (tokenType) {
            KtNodeTypes.PROPERTY -> Section(0)
            KtNodeTypes.CLASS_INITIALIZER -> Section(0)
            KtNodeTypes.SECONDARY_CONSTRUCTOR -> Section(1)
            KtNodeTypes.FUN -> Section(2)
            KtNodeTypes.OBJECT_DECLARATION if tree.hasModifier(this, KtTokens.COMPANION_KEYWORD) -> Section(3)
            else -> null
        }

    private data class DeclarationWithSection(val declaration: LighterASTNode, val section: Section)

    private class Section(val priority: Int) : Comparable<Section> {

        init {
            require(priority in 0..3)
        }

        fun toDescription(): String =
            when (priority) {
                0 -> "property declarations and initializer blocks"
                1 -> "secondary constructors"
                2 -> "method declarations"
                3 -> "companion object"
                else -> ""
            }

        override fun compareTo(other: Section): Int = priority.compareTo(other.priority)
    }
}
