package dev.defekt.rules.complexity

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * This rule detects and reports duplicated String literals. Repeatedly typing out the same String literal across the
 * codebase makes it harder to change and maintain.
 *
 * Instead, prefer extracting the String literal into a property or constant.
 *
 * <noncompliant>
 * class Foo {
 *
 *     val s1 = "lorem"
 *     fun bar(s: String = "lorem") {
 *         s1.equals("lorem")
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Foo {
 *     val lorem = "lorem"
 *     val s1 = lorem
 *     fun bar(s: String = lorem) {
 *         s1.equals(lorem)
 *     }
 * }
 * </compliant>
 */
class StringLiteralDuplication(config: Config) :
    Rule(
        config,
        "Multiple occurrences of the same string literal within a single file detected. " +
            "Prefer extracting the string literal into a property or constant.",
    ) {

    @Configuration("The maximum allowed amount of duplications.")
    private val allowedDuplications: Int by config(defaultValue = 2)

    @Configuration("if values in Annotations should be ignored")
    private val ignoreAnnotation: Boolean by config(true)

    @Configuration("The maximum string length below which duplications are allowed")
    private val allowedWithLengthLessThan: Int by config(5)

    @Configuration("RegEx of Strings that should be ignored")
    private val ignoreStringsRegex: Regex by config("$^", String::toRegex)

    init {
        // fail fast on invalid regex configuration before FIR checker invocation wraps exceptions
        val _ = ignoreStringsRegex
    }

    override fun visitFile(file: FirFile) {
        val visitor = StringLiteralVisitor()
        file.accept(visitor)
        for ((name, _) in visitor.getLiteralsOverThreshold()) {
            val (main, references) = visitor.entitiesForLiteral(name)
            report(
                Finding(
                    main,
                    description,
                    references,
                ),
            )
        }
    }

    internal inner class StringLiteralVisitor : FirVisitorVoid() {

        private val literals = HashMap<String, Int>()
        private val literalReferences = HashMap<String, MutableList<FirExpression>>()
        private var annotationDepth: Int = 0

        fun getLiteralsOverThreshold(): Map<String, Int> = literals.filterValues { it > allowedDuplications }

        fun entitiesForLiteral(literal: String): Pair<Entity, List<Entity>> {
            val references = literalReferences[literal]
            if (!references.isNullOrEmpty()) {
                val mainEntity = references[0]
                val referenceEntities = references.subList(1, references.size)
                return Entity.from(mainEntity, fileContext) to referenceEntities.map { Entity.from(it, fileContext) }
            }
            error("No FirElements for literal '$literal' found!")
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitAnnotation(annotation: FirAnnotation) {
            annotationDepth++
            annotation.acceptChildren(this)
            annotationDepth--
        }

        override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
            annotationDepth++
            annotationCall.acceptChildren(this)
            annotationDepth--
        }

        override fun visitStringConcatenationCall(stringConcatenationCall: FirStringConcatenationCall) {
            if (stringConcatenationCall.source?.elementType != KtNodeTypes.STRING_TEMPLATE) {
                // `+` string concatenation lowers to FirStringConcatenationCall; visit operands individually
                stringConcatenationCall.acceptChildren(this)
                return
            }
            if (stringConcatenationCall.source?.kind == KtRealSourceElementKind) {
                val rawText = lightTree?.sourceTextOf(stringConcatenationCall)
                val plainContent = rawText?.stripStringQuotes()
                if (plainContent != null) {
                    recordIfEligible(plainContent, stringConcatenationCall)
                }
            }
            // skip direct literal template segments so multiline/interpolated parts are not counted individually
            for (arg in stringConcatenationCall.arguments) {
                if (!arg.isStringLiteral) {
                    arg.accept(this)
                }
            }
        }

        override fun visitLiteralExpression(literalExpression: FirLiteralExpression) {
            if (literalExpression.isStringLiteral && literalExpression.source?.kind == KtRealSourceElementKind) {
                val text = literalExpression.value as? String ?: return
                recordIfEligible(text, literalExpression)
            }
        }

        private fun recordIfEligible(text: String, expression: FirExpression) {
            when {
                ignoreAnnotation && annotationDepth > 0 -> Unit
                text.length < allowedWithLengthLessThan -> Unit
                text.matches(ignoreStringsRegex) -> Unit
                else -> add(text, expression)
            }
        }

        private fun add(text: String, expression: FirExpression) {
            val _ = literals.compute(text) { _, oldValue -> oldValue?.plus(1) ?: 1 }
            val _ = literalReferences.compute(text) { _, entries ->
                entries?.apply { val _ = add(expression) } ?: mutableListOf(expression)
            }
        }

        private fun String.stripStringQuotes(): String =
            when {
                startsWith("\"\"\"") && endsWith("\"\"\"") && length >= 6 -> substring(3, length - 3)
                startsWith("\"") && endsWith("\"") && length >= 2 -> substring(1, length - 1)
                else -> this
            }
    }
}
