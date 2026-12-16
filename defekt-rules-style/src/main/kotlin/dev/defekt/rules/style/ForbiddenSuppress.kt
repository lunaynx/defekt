package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.analysis.checkers.unwrapVarargValue
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.types.FirUserTypeRef

/**
 * Report suppressions of all forbidden rules.
 *
 * This rule allows to set a list of [rules] whose suppression is forbidden.
 * This can be used to discourage the abuse of the `Suppress` and `SuppressWarnings` annotations.
 *
 * This rule is special in that it itself cannot be suppressed. This ensures that all rules can be enforced strictly with this rule. This rule is not capable of reporting suppression of itself, as that's a language feature with precedence. However, attempting to suppress this rule by any means will have no effect besides producing a warning.
 *
 * <noncompliant>
 * package foo
 *
 * // When the rule "MaximumLineLength" is forbidden
 * @@Suppress("MaximumLineLength", "UNCHECKED_CAST")
 * class Bar
 * </noncompliant>
 *
 * <compliant>
 * package foo
 *
 * // When the rule "MaximumLineLength" is forbidden
 * @@Suppress("UNCHECKED_CAST")
 * class Bar
 * </compliant>
 */
class ForbiddenSuppress(config: Config) :
    Rule(config, "Suppressing a rule which is forbidden in current configuration.") {

    @Configuration("Rules whose suppression is forbidden.")
    private val rules: List<String> by config(emptyList())

    private val reportedOffsets: MutableSet<Int> = mutableSetOf()

    override fun preVisit(root: FirFile) {
        reportedOffsets.clear()
    }

    override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
        checkSuppress(annotationCall)
        super.visitAnnotationCall(annotationCall)
    }

    override fun visitAnnotation(annotation: FirAnnotation) {
        checkSuppress(annotation)
        super.visitAnnotation(annotation)
    }

    private fun checkSuppress(annotation: FirAnnotation) {
        if (rules.isEmpty()) return
        val source = annotation.source ?: return
        if (source.kind !is KtRealSourceElementKind) return

        val shortName = annotation.toAnnotationClassIdSafe(session)?.shortClassName?.asString()
            ?: (annotation.annotationTypeRef as? FirUserTypeRef)?.qualifier?.lastOrNull()?.name?.asString()
        if (shortName != KOTLIN_SUPPRESS && shortName != JAVA_SUPPRESS) return
        if (!reportedOffsets.add(source.startOffset)) return

        val nonCompliantRules = annotation.argumentMapping.mapping.values
            .flatMap { it.unwrapVarargValue() }
            .mapNotNull { expr ->
                val text = (expr as? FirLiteralExpression)?.value as? String ?: return@mapNotNull null
                if (text == "ForbiddenSuppress") {
                    null
                } else if (text in rules) {
                    text
                } else {
                    null
                }
            }
        if (nonCompliantRules.isNotEmpty()) {
            report(
                Finding(
                    Entity.from(annotation, fileContext),
                    message = "Cannot @Suppress ${nonCompliantRules.formatMessage()} " +
                        "due to the current configuration.",
                ),
            )
        }
    }

    private fun List<String>.formatMessage(): String =
        if (size > 1) {
            "rules "
        } else {
            "rule "
        } + joinToString(", ") { "\"$it\"" }

    private companion object {
        private const val KOTLIN_SUPPRESS = "Suppress"
        private const val JAVA_SUPPRESS = "SuppressWarnings"
    }
}
