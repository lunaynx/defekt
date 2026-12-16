package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule verifies spacing between package and import statements as well as between import statements and top
 * level declarations.
 *
 * <noncompliant>
 * package foo
 * import a.b
 * class Bar { }
 * </noncompliant>
 *
 * <compliant>
 * package foo
 *
 * import a.b
 *
 * class Bar { }
 * </compliant>
 */
class SpacingAfterPackageAndImports(config: Config) :
    Rule(config, "Violation of the package and import statements declaration style detected.") {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        val packageDirective = tree.firstChildOfType(tree.root, KtNodeTypes.PACKAGE_DIRECTIVE) ?: return
        if (tree.textOf(packageDirective).isEmpty()) return

        val importList = tree.firstChildOfType(tree.root, KtNodeTypes.IMPORT_LIST) ?: return
        if (tree.childrenOfType(importList, KtNodeTypes.IMPORT_DIRECTIVE).isEmpty()) return

        checkPackageDeclaration(tree, importList)
        checkTopLevelDeclaration(tree, importList)
    }

    private fun checkPackageDeclaration(tree: LightTreeContext, importList: LighterASTNode) {
        val prevSibling = tree.previousSibling(importList) ?: return
        if (isNonEmptyPackageDirective(tree, prevSibling) || prevSibling.isWhiteSpace()) {
            checkLinebreakAfterElement(
                tree,
                prevSibling,
                "There should be exactly one empty line in between the " +
                    "package declaration and the list of imports.",
            )
        }
    }

    private fun isNonEmptyPackageDirective(tree: LightTreeContext, node: LighterASTNode): Boolean =
        node.tokenType == KtNodeTypes.PACKAGE_DIRECTIVE && tree.textOf(node).isNotEmpty()

    private fun checkTopLevelDeclaration(tree: LightTreeContext, importList: LighterASTNode) {
        val siblings = tree.children(tree.root)
        val importIndex = siblings.indexOf(importList)
        if (importIndex < 0 || importIndex + 1 >= siblings.size) return

        val declaration = siblings.subList(importIndex + 1, siblings.size)
            .firstOrNull { !tree.isWhitespaceOrComment(it) && it.tokenType != KtTokens.SEMICOLON }
            ?: return

        val nextSibling = siblings[importIndex + 1]
        if (nextSibling.isWhiteSpace() || !tree.isWhitespaceOrComment(nextSibling)) {
            val name = declarationName(tree, declaration) ?: "the declaration"
            checkLinebreakAfterElement(
                tree,
                nextSibling,
                "There should be exactly one empty line in between the " +
                    "list of imports and the declaration of $name.",
            )
        }
    }

    private fun declarationName(tree: LightTreeContext, node: LighterASTNode): String? {
        if (node.tokenType !in NAMED_DECLARATION_TYPES) return null
        return tree.firstChildOfType(node, KtTokens.IDENTIFIER)?.let(tree::textOf)
    }

    private fun checkLinebreakAfterElement(tree: LightTreeContext, node: LighterASTNode, message: String) {
        val count = tree.textOf(node).count { it == '\n' }
        if (count != 2) {
            report(Finding(Entity.from(node, fileContext), message))
        }
    }

    private fun LighterASTNode.isWhiteSpace(): Boolean =
        tokenType == KtTokens.WHITE_SPACE || tokenType == TokenType.WHITE_SPACE

    companion object {
        private val NAMED_DECLARATION_TYPES = setOf(
            KtNodeTypes.CLASS,
            KtNodeTypes.OBJECT_DECLARATION,
            KtNodeTypes.FUN,
            KtNodeTypes.PROPERTY,
            KtNodeTypes.TYPEALIAS,
        )
    }
}
