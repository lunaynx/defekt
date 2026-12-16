package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.delegateFieldsMap
import org.jetbrains.kotlin.fir.declarations.FirResolvePhase
import org.jetbrains.kotlin.fir.declarations.utils.isStatic
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.declarations.utils.visibility
import org.jetbrains.kotlin.fir.isDelegated
import org.jetbrains.kotlin.fir.resolve.defaultType
import org.jetbrains.kotlin.fir.resolve.lookupSuperTypes
import org.jetbrains.kotlin.fir.resolve.scope
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.scopes.CallableCopyTypeCalculator
import org.jetbrains.kotlin.fir.scopes.getFunctions
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeKotlinTypeProjectionIn
import org.jetbrains.kotlin.fir.types.ConeKotlinTypeProjectionOut
import org.jetbrains.kotlin.fir.types.ConeStarProjection
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.ConeTypeProjection
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.arrayElementType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isMarkedNullable
import org.jetbrains.kotlin.fir.types.isNullableAny
import org.jetbrains.kotlin.fir.types.isUnit
import org.jetbrains.kotlin.fir.types.lowerBoundIfFlexible
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.types.upperBoundIfFlexible
import org.jetbrains.kotlin.fir.unwrapFakeOverrides

/**
 * Reports classes that implement a Java interface by delegation when that interface has default
 * methods that the class does not forward.
 *
 * Kotlin does not generate delegating members for the default methods of a Java interface. The
 * class inherits the default implementation instead of forwarding the call, so whatever the
 * delegate does for those methods is ignored. Override them and forward to the delegate. See
 * [KT-15226](https://youtrack.jetbrains.com/issue/KT-15226) and
 * [KT-18324](https://youtrack.jetbrains.com/issue/KT-18324).
 *
 * Kotlin collection types such as `List` are excluded. Their mapped `java.util` defaults are not
 * forwarded either, but those defaults read members that delegation does forward, so a delegate
 * that does not override them itself still supplies the result.
 *
 * <noncompliant>
 * // `JavaInterface` is written in Java and declares a default method `optional()`.
 * class Wrapper(private val delegate: JavaInterface) : JavaInterface by delegate
 * </noncompliant>
 *
 * <compliant>
 * // `JavaInterface` is written in Java and declares a default method `optional()`.
 * class Wrapper(private val delegate: JavaInterface) : JavaInterface by delegate {
 *     override fun optional() {
 *         delegate.optional()
 *     }
 * }
 * </compliant>
 */
class IgnoredJavaDefaultMethod(config: Config) :
    Rule(
        config,
        "Delegated Java interface has default methods that are not forwarded.",
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        checkClass(regularClass)
        super.visitRegularClass(regularClass)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        checkClass(anonymousObject)
        super.visitAnonymousObject(anonymousObject)
    }

    private fun checkClass(klass: FirClass) {
        val delegateFields = klass.delegateFieldsMap
        if (delegateFields.isNullOrEmpty()) return

        val javaInterfaces = delegateFields.keys.sorted().mapNotNull { superTypeIndex ->
            val superTypeRef = klass.superTypeRefs.getOrNull(superTypeIndex) ?: return@mapNotNull null
            val type = superTypeRef.coneTypeOrNull ?: return@mapNotNull null
            val symbol = type.toRegularClassSymbol(session) ?: return@mapNotNull null
            if (symbol.classKind != ClassKind.INTERFACE) return@mapNotNull null
            if (!hasJavaDeclaredAncestor(symbol)) return@mapNotNull null
            superTypeRef to symbol
        }
        if (javaInterfaces.isEmpty()) return

        val scopeSession = fileContext.checkerContext.scopeSession
        val classScope = klass.symbol.defaultType().scope(
            useSiteSession = session,
            scopeSession = scopeSession,
            callableCopyTypeCalculator = CallableCopyTypeCalculator.DoNothing,
            requiredMembersPhase = FirResolvePhase.STATUS,
        ) ?: return

        // methods the class ends up with that still come straight from java, keyed by original declaration
        val ignoredOriginals = classScope.getCallableNames()
            .flatMap { classScope.getFunctions(it) }
            .filter { isIgnoredJavaDefault(it) }
            .map { it.unwrapFakeOverrides() }
            .toSet()
        if (ignoredOriginals.isEmpty()) return

        javaInterfaces.forEach { (superTypeRef, interfaceSymbol) ->
            reportIgnoredDefaultMethods(superTypeRef, interfaceSymbol, ignoredOriginals)
        }
    }

    private fun reportIgnoredDefaultMethods(
        superTypeRef: FirTypeRef,
        interfaceSymbol: FirRegularClassSymbol,
        ignoredOriginals: Set<FirCallableSymbol<*>>,
    ) {
        val scopeSession = fileContext.checkerContext.scopeSession
        val interfaceScope = interfaceSymbol.defaultType().scope(
            useSiteSession = session,
            scopeSession = scopeSession,
            callableCopyTypeCalculator = CallableCopyTypeCalculator.DoNothing,
            requiredMembersPhase = FirResolvePhase.STATUS,
        ) ?: return

        // deduplicate on original declaration so colliding overloads are both preserved
        val symbols = interfaceScope.getCallableNames()
            .flatMap { interfaceScope.getFunctions(it) }
            .filter { isIgnoredJavaDefault(it) }
            .filter { it.unwrapFakeOverrides() in ignoredOriginals }
            .distinctBy { it.unwrapFakeOverrides() }

        if (symbols.isEmpty()) return

        // overloads with identical short signatures fall back to rendering the full declaration
        val short = symbols.map { signatureOf(it) }
        val colliding = short.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val ignored = symbols.mapIndexed { index, symbol ->
            if (short[index] in colliding) declarationOf(symbol) else short[index]
        }.sorted()

        val single = ignored.size == 1
        report(
            Finding(
                entity = delegatedEntryEntity(superTypeRef),
                message = "Delegating to `${interfaceSymbol.name.asString()}` ignores what the delegate " +
                    "does for the default ${if (single) "method" else "methods"} " +
                    "${ignored.joinToString { "`$it`" }}. " +
                    "Override ${if (single) "it" else "them"} to delegate explicitly.",
            )
        )
    }

    private fun delegatedEntryEntity(superTypeRef: FirTypeRef): Entity {
        val source = superTypeRef.source
        val tree = lightTree
        if (source != null && tree != null) {
            var current = tree.parent(source.lighterASTNode)
            while (current != null) {
                if (current.tokenType == KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY) {
                    return Entity.from(current, fileContext)
                }
                current = tree.parent(current)
            }
        }
        return Entity.from(superTypeRef, fileContext)
    }

    private fun signatureOf(symbol: FirNamedFunctionSymbol): String =
        symbol.valueParameterSymbols.joinToString(
            prefix = "${symbol.name.asString()}(",
            postfix = ")",
        ) { parameter ->
            val rawType = parameter.resolvedReturnType
            val displayType = if (parameter.isVararg) rawType.arrayElementType() ?: rawType else rawType
            val rendered = shortTypeName(displayType)
            if (parameter.isVararg) "vararg $rendered" else rendered
        }

    private fun declarationOf(symbol: FirNamedFunctionSymbol): String = buildString {
        append("fun ")
        if (symbol.typeParameterSymbols.isNotEmpty()) {
            val typeParams = symbol.typeParameterSymbols.joinToString(", ") { typeParam ->
                val nonDefaultBound = typeParam.resolvedBounds
                    .map { it.coneType }
                    .firstOrNull { !it.upperBoundIfFlexible().isNullableAny }
                if (nonDefaultBound != null) {
                    "${typeParam.name.asString()} : ${qualifiedTypeName(nonDefaultBound)}"
                } else {
                    typeParam.name.asString()
                }
            }
            append('<')
            append(typeParams)
            append("> ")
        }
        append(symbol.name.asString())
        append('(')
        append(
            symbol.valueParameterSymbols.joinToString(", ") { parameter ->
                val rawType = parameter.resolvedReturnType
                val displayType = if (parameter.isVararg) rawType.arrayElementType() ?: rawType else rawType
                val prefix = if (parameter.isVararg) "vararg " else ""
                "$prefix${parameter.name.asString()}: ${qualifiedTypeName(displayType)}"
            }
        )
        append(')')
        val returnType = symbol.resolvedReturnType
        if (!returnType.lowerBoundIfFlexible().isUnit) {
            append(": ")
            append(qualifiedTypeName(returnType))
        }
    }

    private fun shortTypeName(type: ConeKotlinType): String {
        val bounded = type.lowerBoundIfFlexible()
        return when (bounded) {
            is ConeTypeParameterType -> bounded.lookupTag.name.asString()
            is ConeClassLikeType -> {
                val name = bounded.lookupTag.classId.shortClassName.asString()
                if (bounded.typeArguments.isEmpty()) {
                    name
                } else {
                    bounded.typeArguments.joinToString(prefix = "$name<", postfix = ">") { projection ->
                        projection.type?.let(::shortTypeName) ?: "*"
                    }
                }
            }
            else -> bounded.toString()
        }
    }

    private fun qualifiedTypeName(type: ConeKotlinType): String {
        val bounded = type.upperBoundIfFlexible()
        val nullSuffix = if (bounded.isMarkedNullable) "?" else ""
        return when (bounded) {
            is ConeTypeParameterType -> "${bounded.lookupTag.name.asString()}$nullSuffix"
            is ConeClassLikeType -> {
                val fqName = bounded.lookupTag.classId.asFqNameString()
                val args = if (bounded.typeArguments.isEmpty()) {
                    ""
                } else {
                    bounded.typeArguments.joinToString(prefix = "<", postfix = ">") { renderQualifiedProjection(it) }
                }
                "$fqName$args$nullSuffix"
            }
            else -> bounded.toString()
        }
    }

    private fun renderQualifiedProjection(projection: ConeTypeProjection): String =
        when (projection) {
            ConeStarProjection -> "*"
            is ConeKotlinTypeProjectionIn -> "in ${qualifiedTypeName(projection.type)}"
            is ConeKotlinTypeProjectionOut -> "out ${qualifiedTypeName(projection.type)}"
            is ConeKotlinType -> qualifiedTypeName(projection)
            else -> "*"
        }

    // kotlin maps collection types onto java.util without a java declaration in the hierarchy
    private fun hasJavaDeclaredAncestor(symbol: FirRegularClassSymbol): Boolean {
        if (symbol.classKind == ClassKind.INTERFACE && symbol.isDeclaredInJava()) return true
        val superTypes = lookupSuperTypes(
            symbol = symbol,
            lookupInterfaces = true,
            deep = true,
            useSiteSession = session,
        )
        return superTypes.any { superType ->
            val superSymbol = superType.toRegularClassSymbol(session)
            superSymbol != null && superSymbol.classKind == ClassKind.INTERFACE && superSymbol.isDeclaredInJava()
        }
    }

    private fun isIgnoredJavaDefault(symbol: FirNamedFunctionSymbol): Boolean =
        symbol.unwrapFakeOverrides().isDeclaredInJava() &&
            !symbol.isDelegated &&
            !symbol.isStatic &&
            symbol.modality != Modality.ABSTRACT &&
            symbol.visibility == Visibilities.Public

    private fun FirRegularClassSymbol.isDeclaredInJava(): Boolean =
        origin is FirDeclarationOrigin.Java

    private fun FirNamedFunctionSymbol.isDeclaredInJava(): Boolean =
        origin is FirDeclarationOrigin.Java || origin == FirDeclarationOrigin.Enhancement
}
