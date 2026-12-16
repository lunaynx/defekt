package dev.defekt.rules.ruleauthors

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * If a rule [report]s issues using [Entity.from] with a `FirDeclaration` or `DefektFileContext.nameSourceOf`,
 * then it can be replaced with [Entity.atName] for more semantic code and better baseline support.
 */
@ActiveByDefault("1.22.0")
class UseEntityAtName(config: Config) :
    Rule(config, "Prefer Entity.atName to Entity.from(declaration, ...) or Entity.from(...nameSourceOf(...), ...).") {

    private var ruleScopeDepth: Int = 0

    override fun visitRegularClass(regularClass: FirRegularClass) {
        val isRuleClass = regularClass.superTypeRefs.any { it.coneType.isSubtypeOf(RULE_CLASS_ID, session) }
        if (isRuleClass) ruleScopeDepth++
        super.visitRegularClass(regularClass)
        if (isRuleClass) ruleScopeDepth--
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        val isRuleReceiver = namedFunction.receiverParameter
            ?.typeRef
            ?.coneType
            ?.isSubtypeOf(RULE_CLASS_ID, session) == true
        if (isRuleReceiver) ruleScopeDepth++
        super.visitNamedFunction(namedFunction)
        if (isRuleReceiver) ruleScopeDepth--
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (!isEntityFromCall(functionCall)) return
        val arguments = functionCall.argumentListExpressions()
        if (arguments.size != 2) return

        val firstArg = arguments[0]
        val contextArg = arguments[1]
        val target = findNameSourceArgument(firstArg)
            ?: firstArg.takeIf { ruleScopeDepth > 0 && it.resolvedType.isSubtypeOf(FIR_DECLARATION_CLASS_ID, session) }
            ?: return

        val targetText = lightTree?.sourceTextOf(target)?.trim() ?: return
        val contextText = lightTree?.sourceTextOf(contextArg)?.trim() ?: return
        val reportSource = functionCall.calleeReference.source ?: functionCall.source ?: return
        report(
            Finding(
                Entity.from(reportSource, fileContext),
                "Recommended to use Entity.atName($targetText, $contextText) instead.",
            ),
        )
    }

    private fun findNameSourceArgument(expression: FirExpression): FirExpression? =
        when (expression) {
            is FirCheckNotNullCall -> expression.argumentList.arguments.singleOrNull()?.let(::findNameSourceArgument)
            is FirElvisExpression -> findNameSourceArgument(expression.lhs)
            is FirSafeCallExpression -> (expression.selector as? FirExpression)?.let(::findNameSourceArgument)
            is FirFunctionCall -> {
                if (expression.calleeReference.name.asString() == "nameSourceOf") {
                    expression.argumentListExpressions().singleOrNull()
                } else {
                    null
                }
            }

            else -> null
        }

    private fun isEntityFromCall(call: FirFunctionCall): Boolean {
        val resolvedId = call.calleeSymbol()?.callableId
        if (resolvedId != null) {
            return resolvedId == ENTITY_FROM_CALLABLE_ID
        }
        if (call.calleeReference.name.asString() != "from") return false
        val receiverText = call.explicitReceiver?.let { lightTree?.sourceTextOf(it)?.trim() }
        return receiverText == "Entity"
    }

    companion object {
        private val RULE_CLASS_ID = ClassId(FqName("dev.defekt.api"), FqName("Rule"), false)
        private val FIR_DECLARATION_CLASS_ID = ClassId(
            FqName("org.jetbrains.kotlin.fir.declarations"),
            FqName("FirDeclaration"),
            false,
        )
        private val ENTITY_FROM_CALLABLE_ID = CallableId(
            ClassId(FqName("dev.defekt.api"), FqName("Entity.Companion"), false),
            Name.identifier("from"),
        )
    }
}
