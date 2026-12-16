package dev.defekt.rules.performance

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isFunctionType
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.isWhenExpression
import dev.defekt.fir.utils.resolvedCallableSymbol
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.contracts.description.LogicOperationKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.utils.fromPrimaryConstructor
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.coneType

/**
 * Detects subjectless `when` expressions with type checks against one stable value that can be
 * rewritten as a subject `when` and compiled as a JVM invokedynamic type switch.
 *
 * A subject `when` evaluates its subject once and supports type and `null` labels. This rule only
 * reports checks against stable references, avoiding suggestions that could change behavior by
 * evaluating a getter or function call fewer times.
 *
 * <noncompliant>
 * fun classify(value: Any?) = when {
 *     value is String -> 1
 *     value is Number -> 2
 *     value == null -> 3
 *     else -> 4
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun classify(value: Any?) = when (value) {
 *     is String -> 1
 *     is Number -> 2
 *     null -> 3
 *     else -> 4
 * }
 * </compliant>
 */
class UnnecessarySubjectlessWhen(config: Config) :
    Rule(
        config,
        "A subjectless `when` expression with type checks against one stable value can use a subject to enable " +
            "JVM invokedynamic type-switch compilation.",
    ) {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)
        if (!whenExpression.isWhenExpression) return
        val candidate = whenExpression.directCandidate() ?: return

        report(
            Finding(
                Entity.from(whenExpression, fileContext),
                "Rewrite this as `when (${candidate.subject})` to enable JVM invokedynamic type-switch " +
                    "compilation for its ${candidate.labels.joinToString()} checks.",
            ),
        )
    }

    private fun FirWhenExpression.directCandidate(): SubjectTypeTests? {
        if (subjectVariable != null) return null
        val tests = directTests() ?: return null
        return tests.combinedForOneSubject()
            ?.takeIf { it.labels.distinct().size >= MINIMUM_TYPE_LABELS }
    }

    private fun FirWhenExpression.directTests(): List<SubjectTypeTests>? {
        val nonElseBranches = branches.filterNot { it.condition is FirElseIfTrueCondition }
        if (nonElseBranches.isEmpty() || nonElseBranches.any { it.hasGuard }) return null
        val results = mutableListOf<SubjectTypeTests>()
        for (branch in nonElseBranches) {
            val test = branch.condition.directTypeTests() ?: return null
            val _ = results.add(test)
        }
        return results
    }

    private fun FirExpression.directTypeTests(): SubjectTypeTests? =
        when (val expr = unwrapSmartCast()) {
            is FirTypeOperatorCall -> expr.toSubjectTypeTests()

            is FirBooleanOperatorExpression -> {
                if (expr.kind == LogicOperationKind.OR) expr.combineBinarySides() else null
            }

            is FirEqualityOperatorCall -> {
                if (expr.operation == FirOperation.EQ || expr.operation == FirOperation.IDENTITY) {
                    expr.nullCheck()
                } else {
                    null
                }
            }

            else -> null
        }

    private fun FirTypeOperatorCall.toSubjectTypeTests(): SubjectTypeTests? {
        if (operation != FirOperation.IS) return null
        if (conversionTypeRef.isUnsupportedTypeCheck()) return null
        val target = arguments.singleOrNull() ?: return null
        val subject = target.stableSubjectText() ?: return null
        val typeText = lightTree?.sourceTextOf(conversionTypeRef)?.trim() ?: return null
        return SubjectTypeTests(subject, listOf(typeText))
    }

    private fun FirBooleanOperatorExpression.combineBinarySides(): SubjectTypeTests? {
        val leftTests = leftOperand.directTypeTests() ?: return null
        val rightTests = rightOperand.directTypeTests() ?: return null
        if (leftTests.subject != rightTests.subject) return null
        return SubjectTypeTests(leftTests.subject, leftTests.labels + rightTests.labels)
    }

    private fun FirEqualityOperatorCall.nullCheck(): SubjectTypeTests? {
        val args = arguments
        if (args.size != 2) return null
        val left = args[0]
        val right = args[1]
        return when {
            left.isNullLiteral -> right.stableSubjectText()?.let { SubjectTypeTests(it, listOf(NULL_LABEL)) }
            right.isNullLiteral -> left.stableSubjectText()?.let { SubjectTypeTests(it, listOf(NULL_LABEL)) }
            else -> null
        }
    }

    private fun List<SubjectTypeTests>.combinedForOneSubject(): SubjectTypeTests? {
        val first = firstOrNull() ?: return null
        if (any { it.subject != first.subject }) return null
        return SubjectTypeTests(first.subject, flatMap(SubjectTypeTests::labels))
    }

    private fun FirExpression.stableSubjectText(): String? =
        when (val expr = unwrapSmartCast()) {
            is FirPropertyAccessExpression -> {
                if (expr.explicitReceiver != null) {
                    null
                } else {
                    expr.resolvedCallableSymbol()?.takeIf { it.isStableValue() }?.name?.asString()
                }
            }

            is FirThisReceiverExpression -> {
                val raw = lightTree?.sourceTextOf(expr)?.trim() ?: "this"
                raw.trimStart('(').trimEnd(')').trim()
            }

            else -> null
        }

    // inspects local property and constructor parameter declarations read-only to verify immutability
    @OptIn(SymbolInternals::class, DirectDeclarationsAccess::class)
    private fun FirCallableSymbol<*>.isStableValue(): Boolean =
        when (this) {
            is FirValueParameterSymbol -> {
                val enclosing = enclosingClasses.lastOrNull()
                val matchingCtorProp = enclosing?.declarations
                    ?.filterIsInstance<FirProperty>()
                    ?.firstOrNull { it.fromPrimaryConstructor == true && it.name == name }
                matchingCtorProp?.isVar != true
            }

            is FirPropertySymbol -> {
                val firProp = fir
                firProp.isLocal && !firProp.isVar && firProp.delegate == null
            }

            else -> false
        }

    private fun FirTypeRef.isUnsupportedTypeCheck(): Boolean {
        val expanded = coneType.fullyExpandedType(session)
        if (expanded is ConeErrorType) return true
        if (expanded.isFunctionType(session)) return true
        val className = expanded.fqName ?: return true
        return className in MUTABLE_COLLECTION_TYPES
    }

    private fun FirExpression.unwrapSmartCast(): FirExpression =
        if (this is FirSmartCastExpression) originalExpression.unwrapSmartCast() else this

    private companion object {
        const val MINIMUM_TYPE_LABELS = 2
        const val NULL_LABEL = "null"

        val MUTABLE_COLLECTION_TYPES = setOf(
            "kotlin.collections.MutableCollection",
            "kotlin.collections.MutableIterable",
            "kotlin.collections.MutableIterator",
            "kotlin.collections.MutableList",
            "kotlin.collections.MutableListIterator",
            "kotlin.collections.MutableMap",
            "kotlin.collections.MutableMap.MutableEntry",
            "kotlin.collections.MutableSet",
        )
    }
}

private data class SubjectTypeTests(val subject: String, val labels: List<String>)
