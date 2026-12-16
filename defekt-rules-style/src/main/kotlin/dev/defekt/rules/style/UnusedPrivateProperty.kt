package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.DefektFileContext
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isExpect
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isValue
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirCallableReferenceAccess
import org.jetbrains.kotlin.fir.expressions.FirDesugaredAssignmentValueReferenceExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.references.FirErrorNamedReference
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.unwrapFakeOverrides
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.Name

/**
 * An unused private property can be removed to simplify the source file.
 *
 * This rule also detects unused constructor properties, which are the parameters declared with `val` or `var`.
 * Constructor parameters that are not properties are reported by `UnusedParameter`.
 *
 * <noncompliant>
 * class Foo {
 *     private val unused = "unused"
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Foo {
 *     private val used = "used"
 *
 *     fun greet() {
 *         println(used)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.23.0")
@Alias("unused")
class UnusedPrivateProperty(config: Config) :
    Rule(
        config,
        "Property is unused and should be removed.",
    ) {

    @Configuration("unused property names matching this regex are ignored")
    private val allowedNames: Regex by config(
        "ignored|expected|serialVersionUID",
        String::toRegex,
    )

    init {
        // compile regex eagerly so invalid patterns surface directly instead of being wrapped by compiler checkers
        val _ = allowedNames
    }

    override fun visit(root: FirFile) {
        val visitor = UnusedPrivatePropertyVisitor(allowedNames, fileContext)
        root.accept(visitor)
        visitor.getUnusedReports().forEach(::report)
    }
}

private class UnusedPrivatePropertyVisitor(
    private val allowedNames: Regex,
    private val fileContext: DefektFileContext,
) : FirVisitorVoid() {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()
    private val activePropertyInitializerOwners = mutableListOf<FirRegularClassSymbol>()

    private val topLevelProperties = linkedSetOf<FirProperty>()
    private val usedTopLevelProperties = hashSetOf<FirPropertySymbol>()

    private val classProperties = linkedSetOf<FirProperty>()
    private val usedClassProperties = hashSetOf<FirPropertySymbol>()

    private val memberPropertyOwner = mutableMapOf<FirPropertySymbol, FirRegularClassSymbol>()
    private val usedConstructorParameters = hashSetOf<FirPropertySymbol>()
    private val constructorPropertyByParam = mutableMapOf<FirValueParameterSymbol, FirPropertySymbol>()
    private val constructorPropertyOwner = mutableMapOf<FirPropertySymbol, FirRegularClassSymbol>()

    fun getUnusedReports(): List<Finding> {
        val propertiesReport = classProperties
            .filter { it.symbol !in usedClassProperties }
            .filter { !allowedNames.matches(it.name.asString()) }
            .map { property ->
                if (property.symbol in usedConstructorParameters) {
                    Finding(
                        entity = valOrVarEntity(property),
                        message = "Private property `${property.name.asString()}` is only used as constructor " +
                            "parameter.",
                    )
                } else {
                    Finding(
                        entity = Entity.atName(property, fileContext),
                        message = "Private property `${property.name.asString()}` is unused.",
                    )
                }
            }

        val topLevelPropertyReport = topLevelProperties
            .filter { it.symbol !in usedTopLevelProperties }
            .filter { !allowedNames.matches(it.name.asString()) }
            .map { property ->
                Finding(
                    entity = Entity.atName(property, fileContext),
                    message = "Private top level property `${property.name.asString()}` is unused.",
                )
            }

        return propertiesReport + topLevelPropertyReport
    }

    override fun visitElement(element: FirElement) {
        when (element) {
            is FirQualifiedAccessExpression -> handleReference(element)
            is FirDesugaredAssignmentValueReferenceExpression -> {
                (element.expressionRef.value as? FirQualifiedAccessExpression)?.let(::handleReference)
            }
            else -> Unit
        }
        element.acceptChildren(this)
    }

    // inspects top-level declarations directly on the source file AST
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitFile(file: FirFile) {
        for (declaration in file.declarations) {
            if (declaration is FirProperty &&
                declaration.source?.kind == KtRealSourceElementKind &&
                declaration.isPrivate
            ) {
                val _ = topLevelProperties.add(declaration)
            }
        }
        file.acceptChildren(this)
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        registerClassProperties(regularClass)
        regularClass.acceptChildren(this)
        val _ = enclosingClasses.removeLast()
    }

    // inspects declared members directly on the source class AST
    @OptIn(DirectDeclarationsAccess::class)
    private fun registerClassProperties(regularClass: FirRegularClass) {
        val properties = regularClass.declarations.filterIsInstance<FirProperty>()
        for (property in properties) {
            if (property.source?.kind == KtRealSourceElementKind) {
                memberPropertyOwner[property.symbol] = regularClass.symbol
                if (property.isPrivate) {
                    val _ = classProperties.add(property)
                }
            }
        }

        if (regularClass.isExpect || regularClass.isData || regularClass.isValue) return
        val primaryConstructor = regularClass.declarations
            .filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary }
            ?: return
        val ctorPropertiesByName = properties
            .filter { it.source?.kind == KtFakeSourceElementKind.PropertyFromParameter }
            .associateBy { it.name }

        for (param in primaryConstructor.valueParameters) {
            val property = ctorPropertiesByName[param.name] ?: continue
            if (property.isPrivate) {
                val _ = classProperties.add(property)
                constructorPropertyByParam[param.symbol] = property.symbol
                constructorPropertyOwner[property.symbol] = regularClass.symbol
            }
        }
    }

    override fun visitProperty(property: FirProperty) {
        if (property.source?.kind == KtFakeSourceElementKind.PropertyFromParameter) {
            // skip synthetic initializer referencing the matching primary constructor parameter
            property.annotations.forEach { it.accept(this) }
            property.returnTypeRef.accept(this)
            return
        }
        val ownerClass = memberPropertyOwner[property.symbol]
        val initializer = property.initializer
        if (ownerClass != null && initializer != null) {
            property.annotations.forEach { it.accept(this) }
            property.returnTypeRef.accept(this)
            property.receiverParameter?.accept(this)
            property.contextParameters.forEach { it.accept(this) }
            property.typeParameters.forEach { it.accept(this) }
            property.delegate?.accept(this)
            property.getter?.accept(this)
            property.setter?.accept(this)
            property.backingField?.annotations?.forEach { it.accept(this) }
            val _ = activePropertyInitializerOwners.add(ownerClass)
            initializer.accept(this)
            val _ = activePropertyInitializerOwners.removeAt(activePropertyInitializerOwners.lastIndex)
        } else {
            property.acceptChildren(this)
        }
    }

    private fun handleReference(expression: FirQualifiedAccessExpression) {
        when (val ref = expression.calleeReference) {
            is FirResolvedNamedReference -> {
                when (val symbol = ref.resolvedSymbol) {
                    is FirPropertySymbol -> markPropertyUsed(symbol.unwrapFakeOverrides(), expression)
                    is FirValueParameterSymbol -> {
                        constructorPropertyByParam[symbol]?.let { propSymbol ->
                            markPropertyUsed(propSymbol, expression)
                        }
                    }
                    else -> Unit
                }
            }

            is FirErrorNamedReference -> {
                markActualClassPropertyByName(ref.name, expression)
            }

            else -> Unit
        }
    }

    private fun markPropertyUsed(
        propertySymbol: FirPropertySymbol,
        expression: FirQualifiedAccessExpression,
    ) {
        val ownerClass = constructorPropertyOwner[propertySymbol]
        if (ownerClass != null) {
            val isExplicitPropertyAccess =
                expression is FirCallableReferenceAccess || expression.explicitReceiver != null
            if (!isExplicitPropertyAccess && ownerClass in activePropertyInitializerOwners) {
                val _ = usedConstructorParameters.add(propertySymbol)
            } else {
                val _ = usedClassProperties.add(propertySymbol)
            }
        } else {
            val _ = usedClassProperties.add(propertySymbol)
            val _ = usedTopLevelProperties.add(propertySymbol)
        }
    }

    // kmp actual classes alongside a same-named expect declaration in the same file can leave references unresolved;
    // inspects declared members directly on enclosing source classes
    @OptIn(DirectDeclarationsAccess::class)
    private fun markActualClassPropertyByName(
        name: Name,
        expression: FirQualifiedAccessExpression,
    ) {
        for (klass in enclosingClasses.asReversed()) {
            if (!klass.isActual) continue
            for (declaration in klass.declarations) {
                if (declaration is FirProperty && declaration.isPrivate && declaration.name == name) {
                    markPropertyUsed(declaration.symbol, expression)
                }
            }
        }
    }

    private fun valOrVarEntity(property: FirProperty): Entity {
        val source = property.source
        val tree = fileContext.lightTree
        if (source != null && tree != null) {
            val keywordNode = tree.firstChildOfType(source.lighterASTNode, VAL_OR_VAR_KEYWORDS)
            if (keywordNode != null) {
                return Entity.from(keywordNode, fileContext)
            }
        }
        return Entity.atName(property, fileContext)
    }

    private companion object {
        private val VAL_OR_VAR_KEYWORDS = TokenSet.create(KtTokens.VAL_KEYWORD, KtTokens.VAR_KEYWORD)
    }
}
