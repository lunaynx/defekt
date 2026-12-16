package dev.defekt.rules.ruleauthors

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.typeArgumentList
import dev.defekt.fir.utils.unwrappedType
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.renderReadable
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.types.typeContext
import org.jetbrains.kotlin.fir.types.withNullability
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Detects when lambdas passed to `analyze {}` return types implementing `KaSession` or `KaLifetimeOwner`.
 *
 * These objects are lifetime-scoped to the analysis block and will cause runtime errors if they
 * escape. Return a plain data class, primitive, or `KaSymbolPointer` instead.
 *
 * <noncompliant>
 * val type = analyze(element) {
 *     element.expressionType // returns KaType which implements KaLifetimeOwner
 * }
 * </noncompliant>
 *
 * <compliant>
 * val typeName = analyze(element) {
 *     element.expressionType?.toString() // returns a String instead
 * }
 * </compliant>
 */
class LeakingSessionBoundType(config: Config = Config.empty) :
    Rule(
        config,
        "Lambda passed to `analyze {}` returns a lifetime-scoped type." +
            " These objects are scoped to the analysis block and will cause errors outside it." +
            " Return a plain data class, primitive, or `KaSymbolPointer` instead.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val resolved = functionCall.calleeSymbol() ?: return
        if (resolved.callableId != ANALYZE_CALLABLE_ID) return

        val lambdaArg = functionCall.argumentListExpressions()
            .filterIsInstance<FirAnonymousFunctionExpression>()
            .lastOrNull() ?: return

        val returnType = functionCall.resolvedType
        if (returnType.usesBannedType()) {
            report(
                Finding(
                    entity = Entity.from(lambdaArg, fileContext),
                    message = "analyze {} returns lifetime-scoped type '${returnType.renderReadable()}'. " +
                        "Return a plain data class or primitive instead.",
                ),
            )
        }
    }

    private fun ConeKotlinType.usesBannedType(): Boolean {
        val unwrapped = unwrappedType.withNullability(nullable = false, session.typeContext)
        val id = unwrapped.classId
        if (id != null && id in ALLOWED_WRAPPER_TYPES) return false
        if (id != null && id in BANNED_RETURN_TYPES) return true
        if (BANNED_RETURN_TYPES.any { unwrapped.isSubtypeOf(it, session) }) return true
        return unwrapped.typeArgumentList().any { projection ->
            projection.type?.usesBannedType() == true
        }
    }

    companion object {
        private val ANALYZE_CALLABLE_ID = CallableId(
            FqName("org.jetbrains.kotlin.analysis.api"),
            Name.identifier("analyze"),
        )

        private val BANNED_RETURN_TYPES = setOf(
            ClassId(FqName("org.jetbrains.kotlin.analysis.api"), FqName("KaSession"), false),
            ClassId(FqName("org.jetbrains.kotlin.analysis.api.lifetime"), FqName("KaLifetimeOwner"), false),
        )

        private val ALLOWED_WRAPPER_TYPES = setOf(
            ClassId(
                FqName("org.jetbrains.kotlin.analysis.api.symbols.pointers"),
                FqName("KaSymbolPointer"),
                false,
            ),
        )
    }
}
