package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports lambda parameter names that do not follow the specified naming convention.
 */
class LambdaParameterNaming(config: Config) :
    Rule(config, "Lambda parameter names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val parameterPattern: Regex by config("[a-z][A-Za-z0-9]*|_", String::toRegex)

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        super.visitAnonymousFunction(anonymousFunction)

        if (!anonymousFunction.isLambda) {
            return
        }
        val tree = lightTree ?: return

        anonymousFunction.valueParameters
            .asSequence()
            .mapNotNull { parameter -> parameter.source?.takeIf { it.kind is KtRealSourceElementKind }?.lighterASTNode }
            .flatMap { node -> identifierNodesOf(node) }
            .forEach { identifierNode ->
                val identifier = tree.textOf(identifierNode)
                if (!identifier.matches(parameterPattern)) {
                    report(
                        Finding(
                            Entity.from(identifierNode, fileContext),
                            message = "Lambda parameter names should match the pattern: $parameterPattern",
                        ),
                    )
                }
            }
    }

    private fun identifierNodesOf(parameterNode: LighterASTNode): List<LighterASTNode> {
        val tree = lightTree ?: return emptyList()
        val destructuringNode = if (parameterNode.tokenType == KtNodeTypes.DESTRUCTURING_DECLARATION) {
            parameterNode
        } else {
            tree.firstChildOfType(parameterNode, KtNodeTypes.DESTRUCTURING_DECLARATION)
        }
        return if (destructuringNode != null) {
            tree.childrenOfType(destructuringNode, KtNodeTypes.DESTRUCTURING_DECLARATION_ENTRY)
                .mapNotNull { entry -> tree.firstChildOfType(entry, KtTokens.IDENTIFIER) }
        } else {
            listOfNotNull(tree.firstChildOfType(parameterNode, KtTokens.IDENTIFIER))
        }
    }
}
