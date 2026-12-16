package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.FqName

/**
 * Using `var` when declaring a mutable collection or value holder leads to double mutability.
 * Consider instead declaring your variable with `val` or switching your declaration to use an
 * immutable type.
 *
 * By default, the rule triggers on standard mutable collections, however it can be configured
 * to trigger on other types of mutable value types, such as `MutableState` from Jetpack
 * Compose.
 *
 * <noncompliant>
 * var myList = mutableListOf(1,2,3)
 * var mySet = mutableSetOf(1,2,3)
 * var myMap = mutableMapOf("answer" to 42)
 * </noncompliant>
 *
 * <compliant>
 * // Use val
 * val myList = mutableListOf(1,2,3)
 * val mySet = mutableSetOf(1,2,3)
 * val myMap = mutableMapOf("answer" to 42)
 *
 * // Use immutable types
 * var myList = listOf(1,2,3)
 * var mySet = setOf(1,2,3)
 * var myMap = mapOf("answer" to 42)
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
@Alias("DoubleMutability")
class DoubleMutabilityForCollection(config: Config) :
    Rule(
        config,
        "Using var with mutable collections or values leads to double mutability. " +
            "Consider using val or immutable collection or value types.",
    ) {

    @Configuration("Define a list of mutable types to trigger on when defined with `var`.")
    private val mutableTypes: Set<FqName> by config(defaultMutableTypes) { types ->
        types.map { FqName(it) }.toSet()
    }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isVar) return
        val source = property.source ?: return
        if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.PROPERTY) return
        val type = property.returnTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId?.asSingleFqName() ?: return
        if (type in mutableTypes) {
            val message = "Variable ${property.name.asString()} is declared as `var` with a mutable type $type. " +
                "Consider using `val` or an immutable collection or value type"
            val varKeyword = lightTree?.firstChildOfType(source.lighterASTNode, KtTokens.VAR_KEYWORD)
            if (varKeyword != null) {
                report(varKeyword, message)
            } else {
                report(property, message)
            }
        }
    }

    companion object {
        val defaultMutableTypes = listOf(
            "kotlin.collections.MutableList",
            "kotlin.collections.MutableMap",
            "kotlin.collections.MutableSet",
            "java.util.ArrayList",
            "java.util.LinkedHashSet",
            "java.util.HashSet",
            "java.util.LinkedHashMap",
            "java.util.HashMap",
        )
    }
}
