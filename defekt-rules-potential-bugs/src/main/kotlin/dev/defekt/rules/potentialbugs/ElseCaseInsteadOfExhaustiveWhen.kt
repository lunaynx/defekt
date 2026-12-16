package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isWhenExpression
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.declarations.utils.isExpect
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule reports `when` expressions that contain an `else` case even though they have an exhaustive set of cases.
 *
 * This occurs when the subject of the `when` expression is either an enum class, sealed class or of type boolean.
 * Using `else` cases for these expressions can lead to unintended behavior when adding new enum types, sealed subtypes
 * or changing the nullability of a boolean, since this will be implicitly handled by the `else` case.
 *
 * <noncompliant>
 * enum class Color {
 *     RED,
 *     GREEN,
 *     BLUE
 * }
 *
 * when(c) {
 *     Color.RED -> {}
 *     Color.GREEN -> {}
 *     else -> {}
 * }
 * </noncompliant>
 *
 * <compliant>
 * enum class Color {
 *     RED,
 *     GREEN,
 *     BLUE
 * }
 *
 * when(c) {
 *     Color.RED -> {}
 *     Color.GREEN -> {}
 *     Color.BLUE -> {}
 * }
 * </compliant>
 */
class ElseCaseInsteadOfExhaustiveWhen(config: Config) :
    Rule(
        config,
        "A `when` expression that has an exhaustive set of cases should not contain an `else` case."
    ) {

    @Configuration(
        "List of fully qualified types which should be ignored for when expressions with a subject. " +
            "Example `kotlinx.serialization.json.JsonObject`"
    )
    private val ignoredSubjectTypes: List<String> by config(emptyList())

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)

        if (!whenExpression.isWhenExpression) return
        if (whenExpression.source?.kind != KtRealSourceElementKind) return

        val subjectType = whenExpression.subjectVariable?.returnTypeRef?.coneTypeOrNull ?: return
        val hasElseBranch = whenExpression.branches.any { branch ->
            branch.condition is FirElseIfTrueCondition && branch.source?.kind == KtRealSourceElementKind
        }
        if (!hasElseBranch) return

        val expandedType = subjectType.fullyExpandedType(session)
        val subjectClassId = expandedType.classId
        if (subjectClassId != null && subjectClassId.asFqNameString() in ignoredSubjectTypes) {
            return
        }

        val subjectSymbol = subjectClassId?.let {
            session.symbolProvider.getClassLikeSymbolByClassId(it) as? FirRegularClassSymbol
        }
        val isEnumSubject = subjectSymbol?.classKind == ClassKind.ENUM_CLASS
        val isSealedSubject = isNonExpectedSealedClass(subjectSymbol)
        val isBooleanSubject = subjectClassId == StandardClassIds.Boolean

        if (isEnumSubject || isSealedSubject || isBooleanSubject) {
            val subjectTypeName = when {
                isEnumSubject -> "enum class"
                isSealedSubject -> "sealed class"
                else -> "boolean"
            }
            report(
                whenExpression,
                "When expression with $subjectTypeName subject should not contain an `else` case."
            )
        }
    }

    /**
     * `when` expressions on `expect` sealed classes in the common code of multiplatform projects still require an
     * `else` branch because subclasses of `actual` platform implementations are unknown in common code.
     */
    private fun isNonExpectedSealedClass(symbol: FirRegularClassSymbol?): Boolean =
        symbol?.modality == Modality.SEALED && !symbol.isExpect
}
