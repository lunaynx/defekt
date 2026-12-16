package dev.defekt.rules.naming.util

import dev.defekt.api.LightTreeContext
import dev.defekt.fir.utils.isObject
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.SpecialNames

internal fun FirClass?.isExcludedClassOrObject(pattern: Regex): Boolean =
    this is FirRegularClass && name.asString().matches(pattern)

internal fun FirClass?.isExcludedClass(pattern: Regex): Boolean =
    this is FirRegularClass && !isObject && name.asString().matches(pattern)

internal fun FirDeclaration.rawIdentifierText(lightTree: LightTreeContext?): String? {
    val source = source ?: return null
    val tree = lightTree ?: return null
    val identifierNode = tree.firstChildOfType(source.lighterASTNode, KtTokens.IDENTIFIER) ?: return null
    return tree.textOf(identifierNode)
}

internal val FirProperty.isRealPropertyDeclaration: Boolean
    get() = source?.kind is KtRealSourceElementKind && source?.elementType == KtNodeTypes.PROPERTY

internal val FirProperty.isPropertyOrPrimaryConstructorProperty: Boolean
    get() = isRealPropertyDeclaration || source?.kind is KtFakeSourceElementKind.PropertyFromParameter

internal fun FirProperty.isSingleUnderscore(lightTree: LightTreeContext?): Boolean {
    val rawText = rawIdentifierText(lightTree)
    return if (rawText != null) {
        rawText == "_"
    } else {
        name == SpecialNames.UNDERSCORE_FOR_UNUSED_VAR || name.asString() == "_"
    }
}
