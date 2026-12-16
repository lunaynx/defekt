package dev.defekt.rules.style.optional

import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.resolvedCallableSymbol
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.config.AnalysisFlags
import org.jetbrains.kotlin.config.ExplicitApiMode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCall
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirSingleExpressionBlock
import org.jetbrains.kotlin.fir.expressions.isExhaustive
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isUnit
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * It is not necessary to define a return type of `Unit` on functions or to specify a lone Unit statement.
 * This rule detects and reports instances where the `Unit` return type is specified on functions and the occurrences
 * of a lone Unit statement.
 *
 * <noncompliant>
 * fun foo(): Unit {
 *     return Unit
 * }
 * fun foo() = Unit
 *
 * fun doesNothing() {
 *     Unit
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() { }
 *
 * // overridden no-op functions are allowed
 * override fun foo() = Unit
 * </compliant>
 */
class OptionalUnit(config: Config) :
    Rule(
        config,
        "Return type of `Unit` is unnecessary and can be safely removed.",
    ) {

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        element.acceptChildren(this)
        val _ = parentStack.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        val returnTypeSource = namedFunction.returnTypeRef.source
        if (returnTypeSource != null && returnTypeSource.kind == KtRealSourceElementKind) {
            checkFunctionWithExplicitReturnType(namedFunction)
        } else if (!namedFunction.isOverride) {
            checkFunctionWithInferredReturnType(namedFunction)
        }
        visitElement(namedFunction)
    }

    override fun visitBlock(block: FirBlock) {
        val blockSource = block.source
        val isRealBlock = blockSource != null &&
            blockSource.kind == KtRealSourceElementKind &&
            blockSource.elementType == KtNodeTypes.BLOCK &&
            block !is FirSingleExpressionBlock

        if (isRealBlock) {
            checkBlockStatements(block)
        }
        visitElement(block)
    }

    private fun checkBlockStatements(block: FirBlock) {
        val statements = block.statements
        val lastStatement = statements.lastOrNull() ?: return
        val blockUsedAsExpression = isBlockResultUsedAsExpression(block)

        for (index in statements.indices) {
            val statement = statements[index]
            val unwrapped = unwrapImplicitReturn(statement)
            if (!isLoneUnitReference(unwrapped)) continue

            val shouldReport = when {
                statement !== lastStatement -> true
                !blockUsedAsExpression -> true
                else -> {
                    val prev = statements.getOrNull(index - 1) as? FirExpression
                    prev != null &&
                        prev.resolvedType.classId == StandardClassIds.Unit &&
                        prev.canBeUsedAsValue()
                }
            }
            if (shouldReport) {
                report(block, "A single Unit expression is unnecessary and can safely be removed.")
            }
        }
    }

    private fun unwrapImplicitReturn(statement: FirStatement): FirStatement =
        if (statement is FirReturnExpression && statement.source?.kind != KtRealSourceElementKind) {
            statement.result
        } else {
            statement
        }

    private fun isLoneUnitReference(statement: FirStatement): Boolean {
        if (statement !is FirResolvedQualifier) return false
        val source = statement.source ?: return false
        if (source.kind != KtRealSourceElementKind) return false
        return lightTree?.textOf(source.lighterASTNode) == UNIT
    }

    private fun isBlockResultUsedAsExpression(block: FirBlock): Boolean =
        isElementUsedAsExpression(block, parentStack.size - 1)

    private fun isElementUsedAsExpression(element: FirElement, parentIndex: Int): Boolean {
        if (parentIndex < 0) return false
        return when (val parent = parentStack[parentIndex]) {
            is FirAnonymousFunction -> parent.returnTypeRef.coneTypeOrNull?.isUnit != true
            is FirFunction, is FirAnonymousInitializer, is FirPropertyAccessor -> false
            is FirLoop -> parent.condition === element
            is FirBlock -> {
                val last = parent.statements.lastOrNull()
                val isLast = last === element || (last is FirReturnExpression && last.result === element)
                isLast && isElementUsedAsExpression(parent, parentIndex - 1)
            }
            is FirWhenBranch -> parent.condition === element ||
                (parent.result === element && isElementUsedAsExpression(parent, parentIndex - 1))
            is FirWhenExpression -> parent.subjectVariable?.initializer === element ||
                isElementUsedAsExpression(parent, parentIndex - 1)
            is FirTryExpression -> parent.finallyBlock !== element &&
                isElementUsedAsExpression(parent, parentIndex - 1)
            is FirCatch -> isElementUsedAsExpression(parent, parentIndex - 1)
            is FirReturnExpression -> parent.result === element &&
                (parent.source?.kind == KtRealSourceElementKind || isElementUsedAsExpression(parent, parentIndex - 1))
            is FirThrowExpression -> parent.exception === element
            is FirVariable -> parent.initializer === element || parent.delegate === element
            is FirVariableAssignment -> parent.rValue === element
            is FirCall, is FirQualifiedAccessExpression, is FirExpression -> true
            else -> false
        }
    }

    private fun FirExpression.canBeUsedAsValue(): Boolean {
        if (this !is FirWhenExpression) return true
        if (isIfExpression) {
            val tree = lightTree ?: return false
            val node = source?.lighterASTNode ?: return false
            return tree.ifExpressionHasElse(node)
        }
        return isExhaustive
    }

    private fun LightTreeContext.ifExpressionHasElse(node: LighterASTNode): Boolean {
        val elseNode = firstChildOfType(node, KtNodeTypes.ELSE) ?: return false
        val nestedIf = firstChildOfType(elseNode, KtNodeTypes.IF)
        return if (nestedIf != null) ifExpressionHasElse(nestedIf) else true
    }

    private fun isExplicitApiModeActive(): Boolean {
        val flag = languageVersionSettings.getFlag(AnalysisFlags.explicitApiMode)
        return flag != ExplicitApiMode.DISABLED
    }

    private fun checkFunctionWithExplicitReturnType(function: FirNamedFunction) {
        val returnTypeSource = function.returnTypeRef.source ?: return
        val typeText = lightTree?.textOf(returnTypeSource.lighterASTNode) ?: return
        if (typeText != UNIT) return

        val initializer = function.expressionBodyOrNull()
        if (initializer != null) {
            if (initializer.isGenericOrNothingType()) return
            // explicit api mode requires explicit return types on public expression-body functions
            if (isExplicitApiModeActive() && function.isPublic) return
        }
        report(returnTypeSource, createMessage(function))
    }

    private fun checkFunctionWithInferredReturnType(function: FirNamedFunction) {
        val initializer = function.expressionBodyOrNull() ?: return
        if (isLoneUnitReference(initializer)) {
            report(initializer, createMessage(function))
        }
    }

    private fun FirNamedFunction.expressionBodyOrNull(): FirExpression? {
        val singleBlock = body as? FirSingleExpressionBlock ?: return null
        val statement = singleBlock.statement
        return (statement as? FirReturnExpression)?.result ?: statement as? FirExpression
    }

    private fun createMessage(function: FirNamedFunction): String =
        "The function ${function.name.asString()} defines a return type of Unit. " +
            "This is unnecessary and can safely be removed."

    private fun FirExpression.isGenericOrNothingType(): Boolean {
        val callableSymbol = (this as? FirQualifiedAccessExpression)?.resolvedCallableSymbol()
        val isGenericType = callableSymbol?.resolvedReturnType is ConeTypeParameterType
        val isNothingType = resolvedType.classId == StandardClassIds.Nothing
        // either the initializer returns Nothing or it is a generic function receiving Unit, but not both
        return (isGenericType && !isNothingType) || (isNothingType && !isGenericType)
    }

    private companion object {
        const val UNIT = "Unit"
    }
}
