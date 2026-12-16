package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.fir.utils.hasComments
import dev.defekt.fir.utils.isCommentNode
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports empty classes. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyClassBlock(config: Config) : EmptyRule(config) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        val tree = lightTree ?: return
        val source = regularClass.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val body = tree.firstChildOfType(source.lighterASTNode, KtNodeTypes.CLASS_BODY) ?: return
        if (tree.hasComments(body)) return

        val hasMemberContent = tree.children(body).any { child ->
            val type = child.tokenType
            type != KtTokens.LBRACE &&
                type != KtTokens.RBRACE &&
                type != KtTokens.WHITE_SPACE &&
                type != TokenType.WHITE_SPACE &&
                type != KtTokens.SEMICOLON &&
                !tree.isCommentNode(child)
        }
        if (!hasMemberContent) {
            report(
                Finding(
                    Entity.from(body, fileContext),
                    "The class or object ${regularClass.name.asString()} is empty.",
                )
            )
        }
    }
}
