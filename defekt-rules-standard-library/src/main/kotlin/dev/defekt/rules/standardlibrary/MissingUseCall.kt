package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isFlexible
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isNothing
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.resolvedCallableSymbol
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirAnonymousObjectExpression
import org.jetbrains.kotlin.fir.expressions.FirArgumentList
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isNullableNothing
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.typeContext
import org.jetbrains.kotlin.fir.types.withNullability
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * Prefer using the `use` function with `Closeable` or `AutoCloseable`. As `use` function ensures proper closure of
 * `Closable`. It also properly handles exceptions if raised while closing the resource.
 *
 * <noncompliant>
 * val myCloseable = MyCloseable()
 * // do stuff with myCloseable
 *
 * MyClosable().doStuff()
 *
 * functionThatReturnsClosable().doStuff()
 * </noncompliant>
 *
 * <compliant>
 * MyCloseable().use {
 *     // do stuff with myCloseable
 * }
 *
 * MyClosable().use { it.doStuff() }
 *
 * functionThatReturnsClosable().use { it.doStuff() }
 * </compliant>
 */
class MissingUseCall(config: Config) :
    Rule(
        config,
        "Usage of `Closeable` detected without `use` call. Using `Closeable` without `use` " +
            "can be problematic as closing `Closeable` may throw exception.",
    ) {

    @Configuration(
        "List of fully qualified class names that should be" +
            " excluded from this rule (treated as not-closable)."
    )
    private val ignoreClass: List<String> by config(
        listOf(
            "java.io.ByteArrayInputStream",
            "java.io.ByteArrayOutputStream",
        )
    )

    private val parentStack: ArrayDeque<FirElement> = ArrayDeque()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        element.acceptChildren(this)
        val _ = parentStack.removeLast()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        checkAndReport(functionCall)
        visitElement(functionCall)
    }

    override fun visitAnonymousObjectExpression(anonymousObjectExpression: FirAnonymousObjectExpression) {
        checkAndReport(anonymousObjectExpression)
        visitElement(anonymousObjectExpression)
    }

    private fun checkAndReport(expression: FirExpression) {
        if (!isCloseableType(expression.resolvedType)) return
        if (!shouldReport(expression)) return

        val name = when (expression) {
            is FirFunctionCall -> expression.calleeReference.name.asString()
            else -> lightTree?.sourceTextOf(expression) ?: "object"
        }
        report(expression, "$name doesn't call `use` to access the `Closeable`")
    }

    private fun isCloseableType(type: ConeKotlinType): Boolean {
        if (type.isFlexible) return false
        val expanded = type.fullyExpandedType(session)
        if (expanded.isNothing(session) || expanded.isNullableNothing) return false
        val nonNull = expanded.withNullability(nullable = false, session.typeContext)
        val fqn = nonNull.fqName
        if (fqn != null && fqn in ignoreClass) return false
        return nonNull.isSubtypeOf(AUTO_CLOSEABLE_CLASS_ID, session) ||
            nonNull.isSubtypeOf(CLOSEABLE_CLASS_ID, session)
    }

    private fun shouldReport(expression: FirExpression): Boolean {
        val ancestors = parentStack.toList()
        val chainTop = findReceiverChainTop(expression, ancestors)

        if (chainTop.hasUseCall) return false

        val topParent = ancestors.getOrNull(chainTop.parentIndex)
        if (topParent is FirProperty) {
            val propertyParent = ancestors.getOrNull(chainTop.parentIndex - 1)
            if (propertyParent is FirClass) return false
            if (propertyParent is FirBlock && isPropertyUsedWithUse(topParent, propertyParent)) return false
        }

        if (chainTop.chainSteps > 0) {
            // multi-step chains (e.g. a.buffered().lines()) are ignored; only single direct calls on a call receiver report
            return chainTop.chainSteps == 1 && expression is FirFunctionCall && expression.explicitReceiver == null
        }

        if (expression is FirFunctionCall && expression.explicitReceiver != null) {
            if (expression.isUseCall()) return false
            val receiver = expression.explicitReceiver
            if (receiver is FirFunctionCall && receiver.explicitReceiver != null) {
                return false
            }
        }

        val ifExprIndex = findEnclosingIfReturningCloseableIndex(expression, ancestors)
        if (ifExprIndex != null) {
            return !isIfExpressionUsedWithUse(ancestors[ifExprIndex] as FirWhenExpression, ifExprIndex, ancestors)
        }

        if (isParentFunctionReturningCloseable(ancestors)) return false
        if (isParamForCloseableReturningCall(expression, ancestors)) return false

        return true
    }

    private data class ReceiverChainTop(
        val topElement: FirElement,
        val parentIndex: Int,
        val chainSteps: Int,
        val hasUseCall: Boolean,
    )

    private fun findReceiverChainTop(expression: FirExpression, ancestors: List<FirElement>): ReceiverChainTop {
        var current: FirElement = expression
        var parentIdx = ancestors.lastIndex
        var chainSteps = 0

        while (parentIdx >= 0) {
            val parent = ancestors[parentIdx]
            when {
                parent is FirArgumentList && ancestors.getOrNull(parentIdx - 1) is FirCheckNotNullCall -> {
                    current = ancestors[parentIdx - 1]
                    parentIdx -= 2
                }

                parent is FirCheckNotNullCall && parent.argument === current -> {
                    current = parent
                    parentIdx--
                }

                parent is FirSafeCallExpression && (parent.receiver === current || parent.selector === current) -> {
                    if (parent.receiver === current) {
                        val selectorCall = parent.selector as? FirFunctionCall
                        if (selectorCall != null && selectorCall.isUseCall()) {
                            return ReceiverChainTop(parent, parentIdx - 1, chainSteps + 1, hasUseCall = true)
                        }
                        chainSteps++
                    }
                    current = parent
                    parentIdx--
                }

                parent is FirFunctionCall && parent.explicitReceiver === current -> {
                    if (parent.isUseCall()) {
                        return ReceiverChainTop(parent, parentIdx - 1, chainSteps + 1, hasUseCall = true)
                    }
                    chainSteps++
                    current = parent
                    parentIdx--
                }

                parent is FirQualifiedAccessExpression && parent.explicitReceiver === current -> {
                    chainSteps++
                    current = parent
                    parentIdx--
                }

                else -> break
            }
        }
        return ReceiverChainTop(current, parentIdx, chainSteps, hasUseCall = false)
    }

    private fun findEnclosingIfReturningCloseableIndex(
        expression: FirExpression,
        ancestors: List<FirElement>,
    ): Int? {
        var current: FirElement = expression
        var idx = ancestors.lastIndex
        // unwrap single-expression branch block if present
        if (idx >= 0 && ancestors[idx] is FirBlock) {
            val block = ancestors[idx] as FirBlock
            if (block.statements.lastOrNull() !== current) return null
            current = block
            idx--
        }
        if (idx < 0 || ancestors[idx] !is FirWhenBranch) return null
        val branch = ancestors[idx] as FirWhenBranch
        if (branch.result !== current) return null
        idx--
        val whenExpr = ancestors.getOrNull(idx) as? FirWhenExpression ?: return null
        if (!whenExpr.isIfExpression) return null
        val lastExpr = branch.result.statements.lastOrNull() as? FirExpression ?: return null
        if (!isCloseableType(lastExpr.resolvedType)) return null
        return idx
    }

    private fun isIfExpressionUsedWithUse(
        ifExpr: FirWhenExpression,
        ifExprIndex: Int,
        ancestors: List<FirElement>,
    ): Boolean {
        val parentAncestors = ancestors.subList(0, ifExprIndex)
        val chainTop = findReceiverChainTop(ifExpr, parentAncestors)
        if (chainTop.hasUseCall) return true

        val parent = parentAncestors.getOrNull(chainTop.parentIndex)
        if (parent is FirProperty) {
            val block = parentAncestors.getOrNull(chainTop.parentIndex - 1) as? FirBlock ?: return false
            return isPropertyUsedWithUse(parent, block)
        }
        return false
    }

    private fun isParentFunctionReturningCloseable(ancestors: List<FirElement>): Boolean {
        for (index in ancestors.lastIndex downTo 0) {
            when (val ancestor = ancestors[index]) {
                is FirNamedFunction -> {
                    val returnType = ancestor.returnTypeRef.coneTypeOrNull ?: return false
                    return isCloseableType(returnType)
                }

                is FirAnonymousFunction, is FirAnonymousInitializer, is FirClass -> return false
            }
        }
        return false
    }

    private fun isParamForCloseableReturningCall(expression: FirExpression, ancestors: List<FirElement>): Boolean {
        var idx = ancestors.lastIndex
        var current: FirElement = expression
        while (idx >= 0 && ancestors[idx] is FirWrappedArgumentExpression) {
            current = ancestors[idx]
            idx--
        }
        if (idx >= 0 && ancestors[idx] is FirArgumentList) {
            idx--
        }
        val call = ancestors.getOrNull(idx) as? FirFunctionCall ?: return false
        if (call.explicitReceiver === current) return false
        return isCloseableType(call.resolvedType)
    }

    private fun isPropertyUsedWithUse(property: FirProperty, block: FirBlock): Boolean {
        val propertyIndex = block.statements.indexOfFirst { it === property }
        if (propertyIndex < 0) return false
        val propertySymbol = property.symbol

        for (index in (propertyIndex + 1) until block.statements.size) {
            val statement = block.statements[index]
            val candidate = extractTopExpression(statement) ?: continue
            if (isUseCallOnProperty(candidate, propertySymbol)) {
                return true
            }
        }
        return false
    }

    private fun extractTopExpression(statement: FirElement): FirExpression? =
        when (statement) {
            is FirReturnExpression -> statement.result
            is FirProperty -> statement.initializer
            is FirExpression -> statement
            else -> null
        }

    private fun isUseCallOnProperty(expression: FirExpression, propertySymbol: Any): Boolean {
        val receiver = when (expression) {
            is FirFunctionCall -> {
                if (!expression.isUseCall()) return false
                expression.explicitReceiver
            }

            is FirSafeCallExpression -> {
                val selector = expression.selector as? FirFunctionCall ?: return false
                if (!selector.isUseCall()) return false
                expression.receiver
            }

            else -> return false
        }
        val unwrappedReceiver = when (receiver) {
            is FirCheckNotNullCall -> receiver.argument
            else -> receiver
        }
        val propAccess = unwrappedReceiver as? FirPropertyAccessExpression ?: return false
        return propAccess.resolvedCallableSymbol() == propertySymbol
    }

    private fun FirFunctionCall.isUseCall(): Boolean {
        val fqName = calleeSymbol()?.fqName() ?: return false
        return fqName in USE_FQ_NAMES
    }

    companion object {
        private val AUTO_CLOSEABLE_CLASS_ID = ClassId.topLevel(FqName("java.lang.AutoCloseable"))
        private val CLOSEABLE_CLASS_ID = ClassId.topLevel(FqName("java.io.Closeable"))
        private val USE_FQ_NAMES = setOf(
            "kotlin.io.use",
            "kotlin.use",
        )
    }
}
