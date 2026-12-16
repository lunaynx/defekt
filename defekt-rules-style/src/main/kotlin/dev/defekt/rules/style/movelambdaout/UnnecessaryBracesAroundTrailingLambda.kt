package dev.defekt.rules.style.movelambdaout

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isFunctionType
import dev.defekt.fir.utils.isSuspendFunctionType
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.typeArgumentList
import dev.defekt.fir.utils.unwrappedType
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirImplicitInvokeCall
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.isExtensionFunctionType
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * In Kotlin functions the last lambda parameter of a function is a function then a lambda expression passed as the
 * corresponding argument can be placed outside the parentheses.
 * see [Passing trailing lambdas](https://kotlinlang.org/docs/lambdas.html#passing-trailing-lambdas).
 * Prefer the usage of trailing lambda.
 * <noncompliant>
 * fun test() {
 *     repeat(10, {
 *         println(it)
 *     })
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun test() {
 *     repeat(10) {
 *         println(it)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class UnnecessaryBracesAroundTrailingLambda(config: Config) :
    Rule(
        config,
        "Braces around trailing lambda is unnecessary."
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        checkFunctionCall(functionCall)
    }

    override fun visitImplicitInvokeCall(implicitInvokeCall: FirImplicitInvokeCall) {
        super.visitImplicitInvokeCall(implicitInvokeCall)
        checkFunctionCall(implicitInvokeCall)
    }

    private fun checkFunctionCall(functionCall: FirFunctionCall) {
        val tree = lightTree ?: return
        val source = functionCall.source ?: return
        val callNode = source.lighterASTNode
        if (callNode.tokenType != KtNodeTypes.CALL_EXPRESSION) return

        if (canMoveLambdaOutsideParentheses(tree, callNode, functionCall)) {
            val issueNode = getIssueNode(tree, callNode)
            report(
                Finding(
                    Entity.from(issueNode, fileContext),
                    "Braces around trailing lambda can be removed.",
                )
            )
        }
    }

    private fun canMoveLambdaOutsideParentheses(
        tree: LightTreeContext,
        callNode: LighterASTNode,
        functionCall: FirFunctionCall,
    ): Boolean {
        if (tree.firstChildOfType(callNode, KtNodeTypes.LAMBDA_ARGUMENT) != null) return false
        if (hasAncestorOfType(tree, callNode, KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY)) return false

        val argListNode = tree.firstChildOfType(callNode, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return false
        val valueArgs = tree.childrenOfType(argListNode, KtNodeTypes.VALUE_ARGUMENT)
        val lastArg = valueArgs.lastOrNull() ?: return false
        if (tree.firstChildOfType(lastArg, KtNodeTypes.VALUE_ARGUMENT_NAME) != null) return false

        val argExpressions = valueArgs.mapNotNull { argumentExpression(tree, it) }
        val lambdaArgumentCount = argExpressions.count { unpackFunctionLiteral(tree, it) != null }
        if (lambdaArgumentCount > 1) return false

        val lastArgExpr = argumentExpression(tree, lastArg) ?: return false
        val lastLambda = unpackFunctionLiteral(tree, lastArgExpr) ?: return false
        if (hasDoubleLabel(tree, lastLambda)) return false

        val calleeNode = firstSignificantChild(tree, callNode)
        if (calleeNode?.tokenType != KtNodeTypes.REFERENCE_EXPRESSION) {
            return true
        }

        val referenceArgumentCount = argExpressions.count { it.tokenType == KtNodeTypes.CALLABLE_REFERENCE_EXPRESSION }
        val paramTypes = resolveParameterTypes(functionCall) ?: return false
        val lastParamType = paramTypes.lastOrNull() ?: return false
        return lastParamType.isFunctionOrSuspendingFunctionOrGenericType() &&
            paramTypes.count { it.isFunctionOrSuspendingFunctionOrGenericType() } ==
            lambdaArgumentCount + referenceArgumentCount
    }

    private fun resolveParameterTypes(functionCall: FirFunctionCall): List<ConeKotlinType>? {
        if (functionCall is FirImplicitInvokeCall) {
            val receiverType = functionCall.dispatchReceiver?.resolvedType
            if (receiverType != null && (receiverType.isFunctionType(session) || receiverType.isSuspendFunctionType(session))) {
                val argsWithoutReturn = receiverType.typeArgumentList().dropLast(1).mapNotNull { it.type }
                return if (receiverType.isExtensionFunctionType) {
                    argsWithoutReturn.drop(1)
                } else {
                    argsWithoutReturn
                }
            }
        }
        val functionSymbol = functionCall.calleeSymbol() as? FirFunctionSymbol<*> ?: return null
        val params = functionSymbol.valueParameterSymbols
        if (params.lastOrNull()?.isVararg != false) return null
        return params.map { it.resolvedReturnType }
    }

    private fun ConeKotlinType.isFunctionOrSuspendingFunctionOrGenericType(): Boolean =
        isFunctionType(session) || isSuspendFunctionType(session) || unwrappedType is ConeTypeParameterType

    private fun getIssueNode(tree: LightTreeContext, callNode: LighterASTNode): LighterASTNode {
        val callee = firstSignificantChild(tree, callNode)
        return if (callee?.tokenType == KtNodeTypes.REFERENCE_EXPRESSION) callee else callNode
    }

    private fun argumentExpression(tree: LightTreeContext, valueArgument: LighterASTNode): LighterASTNode? =
        tree.children(valueArgument).lastOrNull {
            !tree.isWhitespaceOrComment(it) &&
                it.tokenType != KtNodeTypes.VALUE_ARGUMENT_NAME &&
                it.tokenType != KtTokens.EQ &&
                it.tokenType != KtTokens.MUL
        }

    private fun unpackFunctionLiteral(tree: LightTreeContext, expression: LighterASTNode): LighterASTNode? {
        var current: LighterASTNode? = expression
        while (current != null) {
            when (current.tokenType) {
                KtNodeTypes.LAMBDA_EXPRESSION -> return current

                KtNodeTypes.PARENTHESIZED -> {
                    current = tree.children(current).firstOrNull {
                        !tree.isWhitespaceOrComment(it) && it.tokenType != KtTokens.LPAR && it.tokenType != KtTokens.RPAR
                    }
                }

                KtNodeTypes.LABELED_EXPRESSION -> {
                    current = tree.children(current).lastOrNull {
                        !tree.isWhitespaceOrComment(it) && it.tokenType != KtNodeTypes.LABEL_QUALIFIER
                    }
                }

                else -> return null
            }
        }
        return null
    }

    private fun hasDoubleLabel(tree: LightTreeContext, lambdaNode: LighterASTNode): Boolean {
        val parentLabel = tree.parent(lambdaNode)?.takeIf { it.tokenType == KtNodeTypes.LABELED_EXPRESSION }
            ?: return false
        return tree.parent(parentLabel)?.tokenType == KtNodeTypes.LABELED_EXPRESSION
    }

    private fun hasAncestorOfType(
        tree: LightTreeContext,
        node: LighterASTNode,
        type: IElementType,
    ): Boolean {
        var current = tree.parent(node)
        while (current != null) {
            if (current.tokenType == type) return true
            current = tree.parent(current)
        }
        return false
    }

    private fun firstSignificantChild(tree: LightTreeContext, node: LighterASTNode): LighterASTNode? =
        tree.children(node).firstOrNull { !tree.isWhitespaceOrComment(it) }
}
