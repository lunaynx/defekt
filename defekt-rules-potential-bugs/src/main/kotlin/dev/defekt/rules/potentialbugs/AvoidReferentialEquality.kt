package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isReferentialEquality
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Kotlin supports two types of equality: structural equality and referential equality. While there are
 * use cases for both, checking for referential equality for some types (such as `String` or `List`) is
 * likely not intentional and may cause unexpected results.
 *
 * <noncompliant>
 *     val areEqual = "aString" === otherString
 *     val areNotEqual = "aString" !== otherString
 * </noncompliant>
 *
 * <compliant>
 *     val areEqual = "aString" == otherString
 *     val areNotEqual = "aString" != otherString
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class AvoidReferentialEquality(config: Config) :
    Rule(
        config,
        "Avoid using referential equality and prefer to use referential equality checks instead."
    ) {

    @Configuration(
        "Specifies those types for which referential equality checks are considered a rule violation. " +
            "Each simple glob pattern is matched against the fully qualified type name. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns)."
    )
    private val forbiddenTypePatterns: List<Regex> by config(
        listOf(
            "kotlin.String"
        )
    ) { it.map(String::pathGlobToRegex) }

    override fun visitEqualityOperatorCall(equalityOperatorCall: FirEqualityOperatorCall) {
        super.visitEqualityOperatorCall(equalityOperatorCall)
        if (!equalityOperatorCall.isReferentialEquality) return
        if (equalityOperatorCall.source?.kind != KtRealSourceElementKind) return

        val fullyQualifiedType = equalityOperatorCall.arguments.firstOrNull()?.resolvedType?.fqName ?: return
        if (forbiddenTypePatterns.any { it.matches(fullyQualifiedType) }) {
            report(
                equalityOperatorCall,
                "Checking referential equality may lead to unwanted results."
            )
        }
    }
}
