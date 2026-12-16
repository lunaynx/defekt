package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isLocal
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.abbreviatedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.StandardClassIds

/*
 * Based on code from Kotlin compiler:
 * https://github.com/JetBrains/kotlin/blob/v1.3.50/idea/src/org/jetbrains/kotlin/idea/inspections/RedundantExplicitTypeInspection.kt
 */

/**
 * Local properties do not need their type to be explicitly provided when the inferred type matches the explicit type.
 *
 * <noncompliant>
 * fun function() {
 *     val x: String = "string"
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun function() {
 *     val x = "string"
 * }
 * </compliant>
 */
class RedundantExplicitType(config: Config) :
    Rule(
        config,
        "Type does not need to be stated explicitly and can be removed.",
    ) {

    override fun visitProperty(property: FirProperty) {
        if (property.isLocal && isRedundantExplicitType(property)) {
            report(Finding(Entity.atName(property, fileContext), description))
        }
        visitElement(property)
    }

    private fun isRedundantExplicitType(property: FirProperty): Boolean {
        val tree = lightTree ?: return false
        val typeRefSource = property.returnTypeRef.source ?: return false
        if (typeRefSource.kind != KtRealSourceElementKind) return false
        val coneType = property.returnTypeRef.coneTypeOrNull ?: return false
        if (coneType.abbreviatedType != null) return false

        val initSource = property.initializer?.source ?: return false
        if (initSource.kind != KtRealSourceElementKind) return false
        val initNode = initSource.lighterASTNode
        val typeText = tree.textOf(typeRefSource.lighterASTNode)

        return when (initNode.tokenType) {
            KtNodeTypes.BOOLEAN_CONSTANT,
            KtNodeTypes.CHARACTER_CONSTANT,
            KtNodeTypes.INTEGER_CONSTANT,
            KtNodeTypes.FLOAT_CONSTANT,
            -> tree.constantTypeMatches(initNode, coneType)

            KtNodeTypes.STRING_TEMPLATE -> coneType.classId == StandardClassIds.String

            KtNodeTypes.REFERENCE_EXPRESSION -> typeText == tree.textOf(initNode)

            KtNodeTypes.CALL_EXPRESSION -> {
                val callee = tree.firstChildOfType(initNode, KtNodeTypes.REFERENCE_EXPRESSION)
                callee != null && typeText == tree.textOf(callee)
            }

            else -> false
        }
    }

    private fun LightTreeContext.constantTypeMatches(node: LighterASTNode, type: ConeKotlinType): Boolean =
        when (node.tokenType) {
            KtNodeTypes.BOOLEAN_CONSTANT -> type.classId == StandardClassIds.Boolean

            KtNodeTypes.CHARACTER_CONSTANT -> type.classId == StandardClassIds.Char

            KtNodeTypes.INTEGER_CONSTANT -> {
                if (textOf(node).endsWith("L")) {
                    type.classId == StandardClassIds.Long
                } else {
                    type.classId == StandardClassIds.Int
                }
            }

            KtNodeTypes.FLOAT_CONSTANT -> {
                val text = textOf(node)
                if (text.endsWith("f") || text.endsWith("F")) {
                    type.classId == StandardClassIds.Float
                } else {
                    type.classId == StandardClassIds.Double
                }
            }

            else -> false
        }
}
