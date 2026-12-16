package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirDesugaredAssignmentValueReferenceExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol

/**
 * Reports postfix expressions (++, --) which are unused and thus unnecessary.
 * This leads to confusion as a reader of the code might think the value will be incremented/decremented.
 * However, the value is replaced with the original value which might lead to bugs.
 *
 * <noncompliant>
 * var i = 0
 * i = i--
 * i = 1 + i++
 * i = i++ + 1
 *
 * fun foo(): Int {
 *     var i = 0
 *     // ...
 *     return i++
 * }
 * </noncompliant>
 *
 * <compliant>
 * var i = 0
 * i--
 * i = i + 2
 * i = i + 2
 *
 * fun foo(): Int {
 *     var i = 0
 *     // ...
 *     i++
 *     return i
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UselessPostfixExpression(config: Config) :
    Rule(config, "The incremented or decremented value is unused. This value is replaced with the original value.") {

    override fun visitReturnExpression(returnExpression: FirReturnExpression) {
        for (postfix in collectDirectPostfixBlocks(returnExpression.result)) {
            val targetSymbol = postfix.incrementedVariableSymbol()
            if (targetSymbol is FirPropertySymbol && targetSymbol.isLocal) {
                reportPostfix(postfix)
            }
        }
        super.visitReturnExpression(returnExpression)
    }

    override fun visitVariableAssignment(variableAssignment: FirVariableAssignment) {
        // skip synthetic assignments generated inside desugared postfix ++/-- blocks
        if (variableAssignment.source?.elementType == KtNodeTypes.BINARY_EXPRESSION) {
            val lhsSymbol = variableAssignment.lValue.unwrapDesugaredReference().resolvedVariableSymbol()
            if (lhsSymbol != null) {
                for (postfix in collectDirectPostfixBlocks(variableAssignment.rValue)) {
                    if (postfix.incrementedVariableSymbol() == lhsSymbol) {
                        reportPostfix(postfix)
                    }
                }
            }
        }
        super.visitVariableAssignment(variableAssignment)
    }

    private fun collectDirectPostfixBlocks(expression: FirExpression): List<FirBlock> {
        if (expression.isPostfixIncOrDecBlock()) {
            return listOf(expression as FirBlock)
        }
        if (expression is FirFunctionCall) {
            val result = mutableListOf<FirBlock>()
            expression.explicitReceiver?.let { receiver ->
                if (receiver.isPostfixIncOrDecBlock()) {
                    val _ = result.add(receiver as FirBlock)
                }
            }
            for (arg in expression.argumentList.arguments) {
                if (arg.isPostfixIncOrDecBlock()) {
                    val _ = result.add(arg as FirBlock)
                }
            }
            return result
        }
        return emptyList()
    }

    private fun FirExpression.isPostfixIncOrDecBlock(): Boolean {
        if (this !is FirBlock) return false
        val kind = source?.kind
        return kind is KtFakeSourceElementKind.DesugaredIncrementOrDecrement.PostfixInc ||
            kind is KtFakeSourceElementKind.DesugaredIncrementOrDecrement.PostfixDec
    }

    private fun FirBlock.incrementedVariableSymbol(): FirCallableSymbol<*>? {
        val fromAssignment = statements
            .filterIsInstance<FirVariableAssignment>()
            .firstOrNull()
            ?.lValue
            ?.unwrapDesugaredReference()
            ?.resolvedVariableSymbol()
        if (fromAssignment != null) return fromAssignment
        return statements
            .filterIsInstance<FirProperty>()
            .firstOrNull()
            ?.initializer
            ?.unwrapDesugaredReference()
            ?.resolvedVariableSymbol()
    }

    private fun FirExpression.unwrapDesugaredReference(): FirExpression =
        if (this is FirDesugaredAssignmentValueReferenceExpression) expressionRef.value else this

    private fun FirExpression.resolvedVariableSymbol(): FirCallableSymbol<*>? =
        (this as? FirQualifiedAccessExpression)?.resolvedCallableSymbol()

    private fun reportPostfix(postfixBlock: FirBlock) {
        val text = postfixBlock.source?.let { lightTree?.textOf(it.lighterASTNode) } ?: postfixBlock.toString()
        report(
            postfixBlock,
            "The result of the postfix expression: $text will not be used and is therefore useless.",
        )
    }
}
